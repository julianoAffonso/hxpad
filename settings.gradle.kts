pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

// Android SDK: without local.properties (kept out of git) or ANDROID_HOME, Gradle fails with "SDK location not found".
run {
    val local = file("local.properties")
    val sdk = File(System.getProperty("user.home"), "Library/Android/sdk")
    if (!local.exists() && System.getenv("ANDROID_HOME").isNullOrEmpty() && System.getenv("ANDROID_SDK_ROOT").isNullOrEmpty() && sdk.isDirectory) {
        local.writeText("sdk.dir=${sdk.path}\n")
    }
}

rootProject.name = "hxpad"
include(":core")    // the HX Stomp's USB protocol and preset format: plain Kotlin, no Android
include(":bridge")  // the Bridge as a program for people: the unit on a computer's USB, served to the app over the network
include(":desk")    // a command-line tool that runs :core against a unit from a computer (libusb)
include(":app")     // the Android app: the unit over the phone's or tablet's USB port
include(":desktop") // HXpad on a computer: the app's own screens, the unit over the computer's USB
