import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Java 17 bytecode, so the Android app takes it as it is
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    // presets read from a unit, for round-trip tests; never in git (they are the owner's)
    systemProperty("hxpad.presets", System.getProperty("user.home") + "/Documents/hx-stomp-backup-2026-12-20")
    // RamRunRealFilesTest runs when these say where real firmware is; a change of them is a reason to run the tests again
    listOf("HXTRA_DIR", "HXF_STOCK", "HXF_INSTALLED", "HXF_IMAGES", "HXTRA_PYTHON", "RAMRUN_OUT").forEach { inputs.property(it, System.getenv(it) ?: "") }
}
