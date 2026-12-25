package com.jarvis.agent.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.jarvis.agent.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val changelog: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val currentVersion: String) : UpdateStatus
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateStatus
    data class Downloading(val release: ReleaseInfo, val progress: Float, val downloadedBytes: Long) : UpdateStatus
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateStatus
    data class Error(val message: String, val showOpenReleases: Boolean = false) : UpdateStatus
}

/**
 * In-app OTA updater querying GitHub Releases for DENJI-FR/JarvisAgent,
 * comparing semantic version tags against BuildConfig.VERSION_NAME, downloading the
 * standalone APK with live progress, and launching Android's package installer via FileProvider.
 */
class AppUpdater private constructor(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val _silentCheckOnLaunch = MutableStateFlow(prefs.getBoolean(KEY_SILENT_CHECK, true))
    val silentCheckOnLaunch: StateFlow<Boolean> = _silentCheckOnLaunch.asStateFlow()

    fun setSilentCheckOnLaunch(enabled: Boolean) {
        _silentCheckOnLaunch.value = enabled
        prefs.edit().putBoolean(KEY_SILENT_CHECK, enabled).apply()
    }

    suspend fun checkForUpdates(silent: Boolean = false) {
        if (_status.value is UpdateStatus.Checking || _status.value is UpdateStatus.Downloading) return
        if (!silent) {
            _status.value = UpdateStatus.Checking
        }

        val outcome = withContext(Dispatchers.IO) {
            fetchLatestRelease()
        }

        when (outcome) {
            is FetchResult.Success -> {
                val release = outcome.release
                if (isNewerVersion(release.tagName, BuildConfig.VERSION_NAME)) {
                    _status.value = UpdateStatus.UpdateAvailable(release)
                } else if (!silent) {
                    _status.value = UpdateStatus.UpToDate(BuildConfig.VERSION_NAME)
                }
            }

            is FetchResult.Unavailable -> {
                if (!silent) {
                    _status.value = UpdateStatus.Error(outcome.message, showOpenReleases = true)
                }
            }

            is FetchResult.Failure -> {
                if (!silent) {
                    _status.value = UpdateStatus.Error(outcome.message, showOpenReleases = false)
                }
            }
        }
    }

    suspend fun downloadAndInstall(release: ReleaseInfo) {
        if (_status.value is UpdateStatus.Downloading) return
        _status.value = UpdateStatus.Downloading(release, progress = 0f, downloadedBytes = 0L)

        val result = withContext(Dispatchers.IO) {
            try {
                val updatesDir = File(context.cacheDir, UPDATES_DIR).apply {
                    if (exists()) {
                        listFiles()?.forEach { it.delete() }
                    } else {
                        mkdirs()
                    }
                }
                val safeName = release.apkName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val targetFile = File(updatesDir, safeName)

                val request = Request.Builder()
                    .url(release.apkDownloadUrl)
                    .header("Accept", "application/octet-stream")
                    .header("User-Agent", "JarvisAgent/${BuildConfig.VERSION_NAME}")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Download failed (HTTP ${response.code}).")
                    }
                    val body = response.body ?: throw IOException("Empty APK response.")
                    val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes

                    body.byteStream().use { input ->
                        targetFile.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastEmitMs = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 120L || (total > 0L && downloaded >= total)) {
                                    lastEmitMs = now
                                    val progress = if (total > 0L) {
                                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    _status.value = UpdateStatus.Downloading(release, progress, downloaded)
                                }
                            }
                        }
                    }
                }
                Result.success(targetFile)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

        result.onSuccess { apkFile ->
            _status.value = UpdateStatus.ReadyToInstall(release, apkFile)
            launchInstaller(apkFile)
        }.onFailure { err ->
            _status.value = UpdateStatus.Error(
                message = err.message ?: "Failed to download update APK.",
                showOpenReleases = true
            )
        }
    }

    fun launchInstaller(apkFile: File) {
        if (!apkFile.isFile) {
            _status.value = UpdateStatus.Error("Downloaded APK is missing. Please retry.", showOpenReleases = true)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(permIntent)
            } catch (_: Exception) {
                _status.value = UpdateStatus.Error(
                    "Allow 'Install unknown apps' for JarvisAgent in Settings, then tap Install.",
                    showOpenReleases = false
                )
            }
            return
        }

        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            _status.value = UpdateStatus.Error(
                message = "Unable to launch package installer: ${e.message ?: "unknown error"}",
                showOpenReleases = true
            )
        }
    }

    fun openReleasesPage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // No browser available.
        }
    }

    private fun fetchLatestRelease(): FetchResult {
        return try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "JarvisAgent/${BuildConfig.VERSION_NAME}")
                .build()

            httpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    401, 403, 404 -> {
                        return FetchResult.Unavailable(
                            "Couldn't read releases (HTTP ${response.code}). If the repo is private, open GitHub Releases directly."
                        )
                    }
                }
                if (!response.isSuccessful) {
                    return FetchResult.Failure("GitHub API returned HTTP ${response.code}.")
                }
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) {
                    return FetchResult.Failure("Empty response from GitHub Releases API.")
                }

                val root = json.parseToJsonElement(raw).jsonObject
                val tag = root["tag_name"]?.jsonPrimitive?.content.orEmpty()
                val title = root["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { tag }
                val body = root["body"]?.jsonPrimitive?.content.orEmpty().trim()
                val htmlUrl = root["html_url"]?.jsonPrimitive?.content.orEmpty().ifBlank { RELEASES_PAGE_URL }

                val assets = root["assets"]?.jsonArray
                val apkAsset = assets
                    ?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                    ?.firstOrNull { asset ->
                        asset["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
                    }

                if (apkAsset == null) {
                    return FetchResult.Unavailable("Latest release ($tag) has no standalone .apk asset attached.")
                }

                val apkName = apkAsset["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { "JarvisAgent-$tag.apk" }
                val apkUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
                val apkSize = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L

                if (apkUrl.isBlank()) {
                    return FetchResult.Failure("Release APK download URL is missing.")
                }

                FetchResult.Success(
                    ReleaseInfo(
                        tagName = tag,
                        title = title,
                        changelog = body.ifBlank { "No changelog notes provided." },
                        apkName = apkName,
                        apkDownloadUrl = apkUrl,
                        apkSizeBytes = apkSize,
                        htmlUrl = htmlUrl
                    )
                )
            }
        } catch (e: Exception) {
            FetchResult.Failure("Update check failed: ${e.message ?: "network error"}")
        }
    }

    private sealed interface FetchResult {
        data class Success(val release: ReleaseInfo) : FetchResult
        data class Unavailable(val message: String) : FetchResult
        data class Failure(val message: String) : FetchResult
    }

    companion object {
        const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/DENJI-FR/JarvisAgent/releases/latest"
        const val RELEASES_PAGE_URL = "https://github.com/DENJI-FR/JarvisAgent/releases"
        private const val PREFS_NAME = "jarvis_updater_prefs"
        private const val KEY_SILENT_CHECK = "silent_check_on_launch"
        private const val UPDATES_DIR = "updates"

        fun isNewerVersion(remoteTag: String, localVersion: String): Boolean {
            val remote = parseSegments(remoteTag)
            val local = parseSegments(localVersion)
            val maxLen = maxOf(remote.size, local.size)
            for (i in 0 until maxLen) {
                val r = remote.getOrElse(i) { 0 }
                val l = local.getOrElse(i) { 0 }
                if (r != l) return r > l
            }
            return false
        }

        private fun parseSegments(version: String): List<Int> {
            return version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .split('.')
                .mapNotNull { it.toIntOrNull() }
        }

        @Volatile
        private var instance: AppUpdater? = null

        fun getInstance(context: Context): AppUpdater {
            return instance ?: synchronized(this) {
                instance ?: AppUpdater(context.applicationContext).also { instance = it }
            }
        }
    }
}
