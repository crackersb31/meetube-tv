// MeeTube TV for Android TV and Google TV
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "9.4.1"
        // MeeTune's (../meetune); :app has no Kotlin
        id("org.jetbrains.kotlin.plugin.compose") version "2.3.0"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.3.0"
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // Legacy mode's screens (../legacy: ./gradlew publish), and two libraries of theirs that are only there
        maven("../legacy/build/repo") { content { includeGroup("io.yash.meetube.legacy") } }
        maven("https://jitpack.io") { content { includeGroupByRegex("com\\.github\\..*") } }
    }
}

rootProject.name = "meetube"
include(":app", ":meetune")
