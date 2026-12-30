import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kover)       // which lines the tests run: tools/coverage.sh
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

// TONE3000's publishable key (the OAuth client_id): in local.properties or the environment, never in the repository.
// A build without it has no TONE3000 button.
val localProps = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val tone3000ClientId: String = localProps.getProperty("tone3000.clientId") ?: System.getenv("HXPAD_TONE3000_CLIENT_ID") ?: ""

// Where the app's own errors go (ErrorReports; the relay is tools/error-relay): in local.properties or the environment.
// A build without it reports nothing.
val errorRelay: String = localProps.getProperty("errors.relay") ?: System.getenv("HXPAD_ERROR_RELAY") ?: ""

// The relay Claude comes in by (relay/). -PrelayUrl=<address> builds for another one, to try it: https, or
// http://127.0.0.1:<port> reached by `adb reverse`, which alone lets this build speak without TLS.
val relayUrl: String = providers.gradleProperty("relayUrl").getOrElse("https://ai.hxpad.app.br").trimEnd('/')

// Claude's commands of a day on a phone or tablet: the relay's own number, so that the screen never says another
val dailyCalls: Int = Regex("""DAILY_CALLS = (\d+);""").find(rootProject.file("relay/src/app-relay.ts").readText())!!.groupValues[1].toInt()

android {
    namespace = "br.app.hxpad"
    compileSdk = 37

    defaultConfig {
        applicationId = "br.app.hxpad"
        minSdk = 28
        targetSdk = 37
        versionCode = commits
        versionName = "0.1.$commits ($commit)"
        buildConfigField("String", "TONE3000_CLIENT_ID", "\"$tone3000ClientId\"")
        manifestPlaceholders["errorRelay"] = errorRelay
        buildConfigField("int", "RELAY_DAILY_CALLS", "$dailyCalls")
        buildConfigField("String", "RELAY_URL", "\"$relayUrl\"")
        manifestPlaceholders["cleartext"] = relayUrl.startsWith("http://127.0.0.1:")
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

    // the screens and the session, which the computer's version (:desktop) compiles too
    sourceSets["main"].kotlin.srcDir(rootProject.file("shared/src/main/kotlin"))
    // what serving the unit is made of on any system, the computer's too (:bridge)
    sourceSets["main"].kotlin.srcDir(rootProject.file("bridge/src/common/kotlin"))
    sourceSets["test"].kotlin.srcDir(rootProject.file("shared/src/test/kotlin"))
    sourceSets["test"].kotlin.srcDir(rootProject.file("core/src/standIns/kotlin"))

    // pictures of the screens with no device (Robolectric + Roborazzi, src/test/.../Pictures.kt):
    // ./gradlew :app:testDebugUnitTest writes them to app/build/outputs/pictures, or to the folder given as -PpicturesDir=<folder>
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.maxHeapSize = "2g"
            test.setForkEvery(12)              // what a class leaves in memory (each view model holds its catalogs) ends with its process
            test.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)      // the classes share nothing; more than 3 is too much memory (2 GB each)
            test.systemProperty("roborazzi.test.record", "true")
            test.systemProperty("pictures.dir", project.findProperty("picturesDir")?.toString() ?: layout.buildDirectory.dir("outputs/pictures").get().asFile.path)
            test.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }
        }
    }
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
    // the previews (Previews.kt): the annotation in every build, what draws them in Android Studio only in debug
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // a bridge's QR code, read by the device's camera and on it (QrScan.kt)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.zxing)
    implementation(libs.okhttp)            // the WebSocket to the relay an assistant comes in by (Relay.kt)
    testImplementation(libs.junit)
    implementation(testFixtures(project(":core")))          // the fake unit: the tests' unit, and the one of "Try without a unit" (Demo.kt)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
