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

rootProject.name = "hxpad"
include(":core")    // the HX Stomp's USB protocol and preset format: plain Kotlin, no Android
include(":desk")    // a command-line tool that runs :core against a unit from a computer (libusb)
