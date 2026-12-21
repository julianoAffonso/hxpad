import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The version comes from git: versionCode is the commit count (it only grows, so each APK installs over the one before) and
// versionName 0.1.<commits> (commit); "+" marks a build with uncommitted changes.
fun git(vararg args: String) = providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim()
val commits = git("rev-list", "--count", "HEAD").toInt()
val commit = git("rev-parse", "--short", "HEAD") + if (git("status", "--porcelain").isNotEmpty()) "+" else ""

// The signing key of published versions stays outside the repository. Without it the release build is not signed.
val releaseKey = Properties()
val releaseKeyFile = file(System.getProperty("user.home") + "/.android/hxpad-release.properties")
if (releaseKeyFile.exists()) releaseKeyFile.inputStream().use { releaseKey.load(it) }

android {
    namespace = "br.app.hxpad"
    compileSdk = 37

    defaultConfig {
        applicationId = "br.app.hxpad"
        minSdk = 28
        targetSdk = 37
        versionCode = commits
        versionName = "0.1.$commits ($commit)"
    }

    signingConfigs {
        if (releaseKey.isNotEmpty()) create("release") {
            storeFile = file(releaseKey.getProperty("storeFile"))
            storePassword = releaseKey.getProperty("storePassword")
            keyAlias = releaseKey.getProperty("keyAlias")
            keyPassword = releaseKey.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
}
