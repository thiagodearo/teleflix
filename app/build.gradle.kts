import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val buildTelegramApiId: Int = localProperties.getProperty("TELEFLIX_TELEGRAM_API_ID")?.trim()?.toIntOrNull() ?: 0
val buildTelegramApiHash: String = localProperties.getProperty("TELEFLIX_TELEGRAM_API_HASH")?.trim().orEmpty()
val buildTmdbApiKey: String = localProperties.getProperty("TELEFLIX_TMDB_API_KEY")?.trim().orEmpty()
val buildGithubToken: String = localProperties.getProperty("DEARO_GITHUB_TOKEN")?.trim().orEmpty()
val buildGithubRepo: String = localProperties.getProperty("DEARO_GITHUB_REPO")?.trim()?.ifBlank { null } ?: "thiagodearo/teleflix"
val buildCommitSha: String = System.getenv("GITHUB_SHA")?.trim()?.take(7)?.takeIf { it.isNotBlank() }
    ?: localProperties.getProperty("DEARO_GIT_COMMIT_SHA")?.trim()?.take(7)?.takeIf { it.isNotBlank() }
    ?: "local"
val dearoKeystorePassword: String = System.getenv("DEARO_KEYSTORE_PASSWORD")?.trim()
    ?: localProperties.getProperty("DEARO_KEYSTORE_PASSWORD")?.trim().orEmpty()
val dearoKeystoreFile = file("dearo-signing.jks")
val hasDearoKeystore = dearoKeystoreFile.exists() && dearoKeystorePassword.isNotBlank()

fun String.toBuildConfigString(): String = "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.teleflix.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.teleflix.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "2.3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("int", "DEFAULT_TELEGRAM_API_ID", buildTelegramApiId.toString())
        buildConfigField("String", "DEFAULT_TELEGRAM_API_HASH", buildTelegramApiHash.toBuildConfigString())
        buildConfigField("String", "DEFAULT_TMDB_API_KEY", buildTmdbApiKey.toBuildConfigString())
        buildConfigField("String", "DEFAULT_GITHUB_TOKEN", buildGithubToken.toBuildConfigString())
        buildConfigField("String", "GITHUB_REPO", buildGithubRepo.toBuildConfigString())
        buildConfigField("String", "GIT_COMMIT_SHA", buildCommitSha.toBuildConfigString())

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
    }

    signingConfigs {
        if (hasDearoKeystore) {
            create("dearo") {
                storeFile = dearoKeystoreFile
                storePassword = dearoKeystorePassword
                keyAlias = "dearo"
                keyPassword = dearoKeystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasDearoKeystore) {
                signingConfig = signingConfigs.getByName("dearo")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            isMinifyEnabled = false
            if (hasDearoKeystore) {
                signingConfig = signingConfigs.getByName("dearo")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
            )
        }
    }
}

dependencies {
    implementation(project(":core:domain"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    // Telegram TDLib Kotlin Coroutines wrapper (prebuilt Android native binaries)
    implementation(libs.tdl.coroutines)

    // Media3 / ExoPlayer
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)

    // Local HTTP proxy server for TV Casting (DLNA / Chromecast / Fire Stick browser) & external players
    implementation(libs.nanohttpd)

    // Networking & TMDB
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)

    // Images (Coil 3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Google Cast
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)

    testImplementation(libs.junit)
}
