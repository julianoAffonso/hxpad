import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(project(":bridge"))      // the Bridge and the libusb link, shared with the Bridge's own program
    implementation(libs.jna)
    testImplementation(libs.junit)
    testImplementation(testFixtures(project(":core")))      // the fake unit: the walk is walked on it before it meets a real one
}

// the app's catalog of models, for the walk's test: the split's kinds start with the values it gives
tasks.test { systemProperty("hxpad.catalog", rootProject.file("app/src/main/assets/catalog.json").path) }

application {
    mainClass.set("br.app.hxpad.desk.MainKt")
    // libusb is found by the :bridge module's locator (Homebrew's, the system's, -Dhxpad.libusb=FILE or HXPAD_LIBUSB), not by a path here
}
