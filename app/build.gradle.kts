import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

val rawGeminiApiKey: String = localProperties
    .getProperty("GEMINI_API_KEY")
    ?.trim()
    ?.removeSurrounding("\"")
    ?.takeIf { it.isNotEmpty() }
    ?: "YOUR_GEMINI_API_KEY_HERE"

val escapedGeminiApiKey: String = rawGeminiApiKey
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val rawPicovoiceKey: String = localProperties
    .getProperty("PICOVOICE_ACCESS_KEY")
    ?.trim()
    ?.removeSurrounding("\"")
    ?.takeIf { it.isNotEmpty() }
    ?: "YOUR_PICOVOICE_ACCESS_KEY_HERE"

val escapedPicovoiceKey: String = rawPicovoiceKey
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val rawGlyphKey: String = localProperties
    .getProperty("NOTHING_GLYPH_KEY")
    ?.trim()
    ?.removeSurrounding("\"")
    ?.takeIf { it.isNotEmpty() }
    ?: "test"

val escapedGlyphKey: String = rawGlyphKey
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.jarvis.agent"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jarvis.agent"
        minSdk = 26
        targetSdk = 35
        versionCode = 204
        versionName = "2.20"

        buildConfigField("String", "GEMINI_API_KEY", "\"$escapedGeminiApiKey\"")
        buildConfigField("String", "PICOVOICE_ACCESS_KEY", "\"$escapedPicovoiceKey\"")
        buildConfigField("String", "NOTHING_GLYPH_KEY", "\"$escapedGlyphKey\"")
        manifestPlaceholders["NOTHING_GLYPH_KEY"] = rawGlyphKey
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.porcupine.android)
    implementation(files("libs/glyph-matrix-sdk-2.0.aar"))
}
