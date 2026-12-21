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
}

application {
    mainClass.set("br.app.hxpad.desk.MainKt")
    applicationDefaultJvmArgs = listOf("-Djna.library.path=/opt/homebrew/lib")
}
