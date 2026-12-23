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
    implementation(libs.jna)
    // the simulated unit of `--fake`, which shows the pairing and the app working with no unit on USB
    implementation(testFixtures(project(":core")))
    testImplementation(libs.junit)
}

application {
    mainClass.set("br.app.hxpad.bridge.MainKt")
}
