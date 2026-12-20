// MeeTube TV for Android TV and Google TV: the web app (apps/meetube,
// copied into app/src/main/assets: see README.md) in a full-screen web view.
// The id, name and version come from apps/meetube/appinfo.json; version
// x.y.z is versionCode x * 10000 + y * 100 + z.
import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    id("com.android.application")
}

val info = JsonSlurper().parse(rootProject.file("../apps/meetube/appinfo.json")) as Map<*, *>
val appVersion = info["version"] as String

fun versionCodeOf(version: String): Int {
    val parts = version.split(".").map { it.toIntOrNull() ?: -1 }
    require(parts.size == 3 && parts.all { it in 0..99 }) { "appinfo.json's version must be x.y.z, each below 100: $version" }
    // (MeeTube TV's own scheme, as 1.1.7 = 10107: the in-app updater compares it)
    return parts[0] * 10000 + parts[1] * 100 + parts[2]
}

/** A Java string literal for BuildConfig ("null": none) */
fun quoted(s: String?): String = if (s == null) "null" else "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// The release key MeeTube TV has always been signed with: an update installs over the app
val keys = Properties().apply {
    val file = rootProject.file("../keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
// -PsideBySide: a test build that installs beside the released app instead of over it
val shieldHdr = project.hasProperty("shieldHdr")
val sideBySide = project.hasProperty("sideBySide")
val ffvp9Abis = listOf("arm64-v8a", "armeabi-v7a").filter {
    file("src/main/cpp/prebuilt/$it/lib/libavcodec.a").exists()
}
val ffvp9Ready = shieldHdr && ffvp9Abis.isNotEmpty()

android {
    namespace = "io.yash.meetube.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = info["id"] as String + if (shieldHdr) ".shieldhdr" else if (sideBySide) ".v2" else ""
        // Android TV 5.1 and newer (Shield HDR native ffvp9 targets Android 8.0 / API 26+)
        minSdk = if (shieldHdr) 26 else 22
        targetSdk = 36
        versionName = appVersion
        versionCode = versionCodeOf(appVersion)
        // What other apps can start of legacy mode is off until it is on (Mode)
        manifestPlaceholders["legacyEnabled"] = "false"
        manifestPlaceholders["label"] = info["title"] as String + if (shieldHdr) " Shield HDR" else if (sideBySide) " 2" else ""
        // A part only one app's build has (MainActivity.Extra: its class's name; null: none)
        buildConfigField("String", "EXTRA", quoted("io.yash.meetube.tv.NativeVideo"))
        // As the LG TV's browser names itself (the web app there: its
        // appinfo's userAgent, filled in by webOS): YouTube serves its TV
        // app's page and client by it, and the web app asks for both as
        // on the TV
        buildConfigField("String", "USER_AGENT", quoted("LG Browser/8.00.00 (webOS.TV-2017), _TV_O18/06.00.25 (LG, OLED55C7V-Z, wired)"))
        // Search's microphone: the device's language
        buildConfigField("String", "SPEECH_LANGUAGE", quoted(""))
        buildConfigField("String", "SPEECH_PROMPT", quoted("Say what you are looking for"))
        if (ffvp9Ready) {
            ndk {
                abiFilters += ffvp9Abis
            }
        }
    }

    if (ffvp9Ready) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    // Two builds of every version, the same id and key, so either installs over the other (issue #38): standard, the
    // app alone, and with_legacy, Legacy mode (../legacy, the 1.x app) inside too, with its ARM libraries
    flavorDimensions += "build"
    productFlavors {
        create("standard") {
            dimension = "build"
            buildConfigField("boolean", "LEGACY", "false")
        }
        create("withLegacy") {
            dimension = "build"
            buildConfigField("boolean", "LEGACY", "true")
        }
    }

    compileOptions {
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
            // (shrunk to what the app uses of its libraries. R8's own rules keep what the web view calls by name; the
            // video layer itself is made by name: proguard-native.pro)
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-native.pro", "proguard-legacy.pro")
        }
    }

    packaging {
        resources {
            // (Kotlin's descriptions of itself, which Media3's AndroidX parts bring: the shell has no Kotlin)
            excludes += listOf("kotlin/**", "META-INF/*.version")
        }
        jniLibs {
            // (legacy mode is for ARM alone: its script engine is built for nothing else. An Intel device still takes the
            // APK, by the one small library left for it)
            excludes += listOf("lib/x86*/libcronet*", "lib/armeabi/**", "lib/mips*/**")
        }
    }
}

// (legacy mode has its own copies of these two)
configurations.all {
    exclude(group = "androidx.leanback", module = "leanback")
    exclude(group = "androidx.fragment", module = "fragment")
    // (its TLS library for Android 4: OkHttp would load it in normal mode's start too)
    exclude(group = "org.conscrypt")
}

// Android's own video player under the web view (app/src/main/java/io/yash/meetube/tv: NativeVideo and the classes
// beside it; src/youtube/android its side in the page)
// (1.8.1: the last Media3 for Android 5.1, this app's oldest; from 1.9 on it asks for 6.0)
val media3 = "1.8.1"
// (OkHttp for the layer's requests: a host's addresses tried at almost the same time, fast fallback, from 5.0 on;
// 5.4.0 the last built for compileSdk 36, this project's: 5.5 asks for 37)
val okhttp = "5.4.0"
dependencies {
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("com.squareup.okhttp3:okhttp:$okhttp")
    // (the library's classes are marked with these annotations: the compiler reads them, the APK has them by the
    // library)
    compileOnly("androidx.annotation:annotation:1.6.0")
    // Legacy mode (the with_legacy build's App, Mode), with all its libraries; OkHttp's parts in one version
    "withLegacyImplementation"("io.yash.meetube.legacy:app:1")
    implementation("androidx.startup:startup-runtime:1.2.0")
    compileOnly("androidx.multidex:multidex:2.0.1")
    compileOnly("androidx.work:work-runtime:2.9.1")
    implementation(platform("com.squareup.okhttp3:okhttp-bom:$okhttp"))
}
