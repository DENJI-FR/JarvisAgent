package com.jarvis.agent.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CachedNotification(
    val id: String,
    val key: String,
    val packageName: String,
    val appLabel: String,
    val sender: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
    val canReply: Boolean,
    val isActive: Boolean,
    val replyIntent: PendingIntent?,
    val remoteInput: RemoteInput?,
    val extras: Bundle?
)

/**
 * Optional NotificationListenerService maintaining an in-memory ring buffer of the latest 15
 * notifications for hands-free reading and RemoteInput smart replies. Nothing is persisted to disk.
 */
class JarvisNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        try {
            val active = activeNotifications ?: emptyArray()
            active.sortedBy { it.postTime }.forEach { sbn ->
                captureNotification(sbn)
            }
        } catch (_: Exception) {
            // Safe if system refuses initial dump.
        }
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        captureNotification(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        markRemoved(sbn.key)
    }

    private fun captureNotification(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val notification = sbn.notification ?: return
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = notification.extras ?: return
        val (sender, title, text) = extractMessageFields(extras)
        if (title.isBlank() && text.isBlank() && sender.isBlank()) return

        val replyAction = findReplyAction(notification)
        val appLabel = resolveAppLabel(sbn.packageName)

        val item = CachedNotification(
            id = "${sbn.key}_${sbn.postTime}",
            key = sbn.key,
            packageName = sbn.packageName,
            appLabel = appLabel,
            sender = sender.ifBlank { title.ifBlank { appLabel } },
            title = title,
            text = text.take(MAX_TEXT_LENGTH),
            timestampMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            canReply = replyAction != null,
            isActive = true,
            replyIntent = replyAction?.first,
            remoteInput = replyAction?.second,
            extras = Bundle(extras)
        )

        synchronized(bufferLock) {
            // Deduplicate identical consecutive updates for the same key.
            ringBuffer.removeAll { it.key == sbn.key }
            ringBuffer.addFirst(item)
            while (ringBuffer.size > MAX_BUFFER_SIZE) {
                ringBuffer.removeLast()
            }
            _snapshot.value = ringBuffer.toList()
        }
    }

    private fun markRemoved(key: String) {
        synchronized(bufferLock) {
            var changed = false
            val updated = ringBuffer.map { entry ->
                if (entry.key == key && entry.isActive) {
                    changed = true
                    entry.copy(isActive = false, replyIntent = null, remoteInput = null, canReply = false)
                } else {
                    entry
                }
            }
            if (changed) {
                ringBuffer.clear()
                ringBuffer.addAll(updated)
                _snapshot.value = ringBuffer.toList()
            }
        }
    }

    private fun extractMessageFields(extras: Bundle): Triple<String, String, String> {
        var sender = ""
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        var text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()

        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        if (conversationTitle.isNotBlank()) {
            sender = conversationTitle
        }

        try {
            val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
            val latest = messages?.lastOrNull() as? Bundle
            if (latest != null) {
                val msgText = latest.getCharSequence("text")?.toString()?.trim().orEmpty()
                val msgSender = latest.getCharSequence("sender")?.toString()?.trim().orEmpty()
                if (msgText.isNotBlank()) text = msgText
                if (msgSender.isNotBlank() && sender.isBlank()) sender = msgSender
            }
        } catch (_: Exception) {
            // Fall back to standard EXTRA_TITLE / EXTRA_TEXT.
        }

        return Triple(sender.ifBlank { title }, title, text)
    }

    private fun findReplyAction(notification: Notification): Pair<PendingIntent, RemoteInput>? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val textInput = inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.firstOrNull()
            if (textInput != null && action.actionIntent != null) {
                return action.actionIntent to textInput
            }
        }
        return null
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    data class ReplyResult(val success: Boolean, val message: String, val targetSender: String = "")

    companion object {
        private const val MAX_BUFFER_SIZE = 15
        private const val MAX_TEXT_LENGTH = 360

        private val bufferLock = Any()
        private val ringBuffer = ArrayDeque<CachedNotification>(MAX_BUFFER_SIZE)

        private val _snapshot = MutableStateFlow<List<CachedNotification>>(emptyList())
        val snapshot: StateFlow<List<CachedNotification>> = _snapshot.asStateFlow()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, JarvisNotificationListener::class.java)
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            return flat.split(':')
                .mapNotNull(ComponentName::unflattenFromString)
                .any { it == expected }
        }

        fun getRecent(appOrSender: String? = null): List<CachedNotification> {
            val query = appOrSender?.trim()?.lowercase().orEmpty()
            val all = synchronized(bufferLock) { ringBuffer.toList() }
            if (query.isEmpty()) return all
            return all.filter { item ->
                item.appLabel.lowercase().contains(query) ||
                    item.packageName.lowercase().contains(query) ||
                    item.sender.lowercase().contains(query) ||
                    item.title.lowercase().contains(query)
            }
        }

        fun sendReply(context: Context, senderQuery: String, replyText: String): ReplyResult {
            val cleanSender = senderQuery.trim().lowercase()
            val cleanReply = replyText.trim()
            if (cleanSender.isEmpty() || cleanReply.isEmpty()) {
                return ReplyResult(false, "Both sender and reply text are required.")
            }

            val candidates = synchronized(bufferLock) { ringBuffer.toList() }
            val match = candidates.firstOrNull { item ->
                item.canReply && item.isActive && (
                    item.sender.lowercase().contains(cleanSender) ||
                        item.title.lowercase().contains(cleanSender) ||
                        item.appLabel.lowercase().contains(cleanSender)
                    )
            } ?: return ReplyResult(
                false,
                "No active replyable notification found matching \"$senderQuery\"."
            )

            val pendingIntent = match.replyIntent
            val remoteInput = match.remoteInput
            if (pendingIntent == null || remoteInput == null) {
                return ReplyResult(false, "Notification from ${match.sender} does not support direct reply.")
            }

            return try {
                val fillInIntent = Intent()
                val resultsBundle = Bundle().apply {
                    putCharSequence(remoteInput.resultKey, cleanReply)
                }
                RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillInIntent, resultsBundle)
                pendingIntent.send(context, 0, fillInIntent)
                ReplyResult(true, "Reply sent to ${match.sender} via ${match.appLabel}.", match.sender)
            } catch (e: PendingIntent.CanceledException) {
                ReplyResult(false, "The notification reply session for ${match.sender} expired.")
            } catch (e: Exception) {
                ReplyResult(false, "Failed to send reply: ${e.message ?: "unknown error"}")
            }
        }
    }
}
