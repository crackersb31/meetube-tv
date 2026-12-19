// MeeTune TV: YouTube Music for MeeTube TV, an app of its own that is downloaded only if the viewer wants it (the logo's
// menu, under Legacy mode). The addon has no entry on the home screen and no sign-in: MeeTube TV opens it and hands it the
// account in use (com.nuvio.tv.MainActivity). The standalone build (io.yash.meetune.tv) is the same app for music alone. Its screens and player are the music section of Nuvio One, itself made
// from BitChord (both GPL-3.0: README.md), under their own package names, so what changes there can be taken over. YouTube
// itself is asked by Legacy mode's engine (../../legacy: ./gradlew publish).
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// (its own version, as it changes less often than the app: x.y.z is versionCode x * 10000 + y * 100 + z)
val meetune = "1.0.0"

val keys = Properties().apply {
    val file = rootProject.file("../keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.nuvio.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.yash.meetube.tv.meetune"
        minSdk = 24
        targetSdk = 36
        versionName = meetune
        versionCode = meetune.split(".").map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }
        // Services that ask for a key of the app's own: off without one
        for (key in listOf("GOOGLE_DRIVE_CLIENT_ID", "GOOGLE_DRIVE_CLIENT_SECRET", "LASTFM_API_KEY", "LASTFM_SECRET",
                "SPOTIFY_CLIENT_ID", "SPOTIFY_LINK_BASE_URL")) {
            buildConfigField("String", key, "\"\"")
        }
        // (the engine's script runner is built for ARM alone)
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    // addon: opened by MeeTube TV with its account (the logo's menu downloads it). standalone: the same music on its own,
    // for whoever wants music alone: a home screen entry and its own sign-in (a TV code), beside MeeTube TV or without it
    flavorDimensions += "kind"
    productFlavors {
        create("addon") {
            dimension = "kind"
            buildConfigField("boolean", "STANDALONE", "false")
        }
        create("standalone") {
            dimension = "kind"
            applicationId = "io.yash.meetune.tv"
            buildConfigField("boolean", "STANDALONE", "true")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        create("release") {
            if (keys.containsKey("storeFile")) {
                storeFile = file(keys.getProperty("storeFile"))
                storePassword = keys.getProperty("storePassword")
                keyAlias = keys.getProperty("keyAlias")
                keyPassword = keys.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (keys.containsKey("storeFile")) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "../app/proguard-legacy.pro", "proguard-rules.pro")
        }
    }

    packaging {
        // (compressed: an APK to download)
        jniLibs { useLegacyPackaging = true }
        resources { excludes += listOf("META-INF/*.version", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES") }
    }

    lint { checkReleaseBuilds = false }
}

configurations.all {
    exclude(group = "org.conscrypt")
}

val media3 = "1.8.1"
val ktor = "3.1.1"
dependencies {
    implementation("io.yash.meetube.legacy:youtubeapi:1")
    implementation("io.yash.meetube.legacy:sharedutils:1")
    implementation("io.yash.meetube.legacy:mediaserviceinterfaces:1")
    implementation("io.reactivex.rxjava2:rxjava:2.2.21")

    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.3.0")
    implementation(platform("androidx.compose:compose-bom:2026.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.1.0-rc01")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    implementation("io.ktor:ktor-client-okhttp:$ktor")
    implementation("io.ktor:ktor-client-content-negotiation:$ktor")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktor")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    // (the pages a phone opens: Party, setup and sharing)
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
