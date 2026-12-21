plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(21) }

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    // presets read from a unit, for round-trip tests; never in git (they are the owner's)
    systemProperty("hxpad.presets", System.getProperty("user.home") + "/Documents/hx-stomp-backup-2026-12-20")
}
