import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Secrets come from the repo-root .env file (never committed).
val env = Properties().apply {
    val file = rootProject.file(".env")
    if (file.exists()) file.reader().use { load(it) }
}

fun envString(key: String, default: String = ""): String =
    "\"" + (env.getProperty(key)?.trim()?.ifEmpty { null } ?: default).replace("\"", "\\\"") + "\""

android {
    namespace = "dev.droidagent.core"
    compileSdk = 36

    defaultConfig {
        minSdk = 31
        buildConfigField("String", "GEMINI_API_KEY", envString("GEMINI_API_KEY"))
        buildConfigField("String", "GEMINI_LIVE_MODEL", envString("GEMINI_LIVE_MODEL", "gemini-3.8-live"))
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
