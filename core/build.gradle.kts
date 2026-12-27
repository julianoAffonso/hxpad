import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    // src/testFixtures: the fake unit (FakeUnit.kt), which the app's tests use too
    `java-test-fixtures`
    alias(libs.plugins.kover)       // which lines the tests run: tools/coverage.sh
}

// Java 17 bytecode, so the Android app takes it as it is
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// src/standIns: the unit's updater and firmware files, made up, for the tests here and those of the app's two versions
sourceSets.test { kotlin.srcDir("src/standIns/kotlin") }

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }      // GitHub's log says why, not only where
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)      // the classes share nothing: each has a unit of its own
    // presets read from a unit, for round-trip tests; never in git (they are the owner's)
    systemProperty("hxpad.presets", System.getProperty("user.home") + "/Documents/hx-stomp-backup-2026-12-20")
    // RamRunRealFilesTest runs when these say where real firmware is; a change of them is a reason to run the tests again
    listOf("HXTRA_DIR", "HXF_STOCK", "HXF_INSTALLED", "HXF_IMAGES", "HXTRA_PYTHON", "RAMRUN_OUT").forEach { inputs.property(it, System.getenv(it) ?: "") }
}

// the fake unit is a tool of the tests, not code they are to cover
kover { currentProject { sources { excludedSourceSets.add("testFixtures") } } }
