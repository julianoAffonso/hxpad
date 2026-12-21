plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":core"))
    implementation(libs.jna)
}

application {
    mainClass.set("br.app.hxpad.desk.MainKt")
    applicationDefaultJvmArgs = listOf("-Djna.library.path=/opt/homebrew/lib")
}
