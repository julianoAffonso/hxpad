plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.compose.desktop) apply false
}

// the tests run on the Java the programs carry, whatever Java Gradle itself is on: a line that fell in a download was an error in
// 27 and the end of the file in 21, and only one of the two was tried (29/12/2026)
val programsJava = libs.versions.java.get()
subprojects {
    plugins.withType<JavaBasePlugin> {
        val toolchains = extensions.getByType<JavaToolchainService>()
        tasks.withType<Test>().configureEach { javaLauncher.set(toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(programsJava)) }) }
    }
}
