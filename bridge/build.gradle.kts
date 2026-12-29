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

// what serving the unit is made of on any system, the Android app's too (app/build.gradle.kts compiles the same folder)
sourceSets.main { kotlin.srcDir("src/common/kotlin") }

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

// the installer of the site goes in the program, which updates itself with it (Updates.kt)
tasks.processResources { from(rootProject.file("docs/bridge.sh")) }

// ---- the package: a program that needs no Java on the computer it runs on -------------------------------------------------
//
// jpackage makes the program with its own trimmed Java runtime, for the system it runs on (it cannot build for another:
// .github/workflows/bridge-packages.yml builds each on its own system). From a checkout:
//
//   ./gradlew :bridge:jpackageBridge                              an app image for this system (build/jpackage/out)
//   ./gradlew :bridge:jpackageBridge -Phxpad.type=deb             a .deb (Linux); msi on Windows, dmg on macOS
//   -Phxpad.libusb=/path/to/libusb-1.0.dylib                      the copy of libusb to put in the package (macOS, Windows)
//
// Linux packages do not carry libusb: they depend on the system's (libusb-1.0-0).

val commits = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }.standardOutput.asText.get().trim().toInt()
val packageVersion = "0.1.$commits"        // as the app's versionName
val installerVersion = "1.0.$commits"      // what jpackage is told: macOS refuses a first number of 0; the files' names say $packageVersion

tasks.jar { manifest { attributes("Implementation-Title" to "HXpad Bridge", "Implementation-Version" to packageVersion) } }

val osName = System.getProperty("os.name").lowercase()
val isMac = "mac" in osName
val isWindows = "win" in osName

val packageInput = layout.buildDirectory.dir("jpackage/input")
val packageOut = layout.buildDirectory.dir("jpackage/out")

val prepareInput by tasks.registering(Sync::class) {
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    into(packageInput)
    // the licenses are part of the program: LGPL's text and where libusb's source is, GPL's, NOTICE
    from(rootProject.file("LICENSE")) { into("licenses") }
    from(rootProject.file("NOTICE")) { into("licenses") }
    from("package/licenses") { into("licenses") }
    if (!isMac && !isWindows) {
        from("package/linux") { into("linux") }
        from("package/icons/hxpad-bridge.png") { into("linux") }
    }
    // the copy of libusb that goes in the package (macOS, Windows): one file, as it came from its project
    (findProperty("hxpad.libusb") as String?)?.let { path ->
        from(file(path)) { rename { if (isWindows) "libusb-1.0.dll" else "libusb-1.0.dylib" } }
        (findProperty("hxpad.libusb.notes") as String?)?.let { from(file(it)) { into("licenses"); rename { "libusb-VERSION.txt" } } }
    }
}

val jpackageBridge by tasks.registering(Exec::class) {
    dependsOn(prepareInput)
    val type = (findProperty("hxpad.type") as String?) ?: "app-image"
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get())) }
    val appName = if (isMac) "HXpad Bridge" else "hxpad-bridge"
    inputs.dir(packageInput)
    inputs.property("type", type)        // the same program as another kind of package is made again
    outputs.dir(packageOut)
    inputs.dir("package/icons")
    if (isMac) inputs.dir("package/macos/resources")
    if (isWindows) inputs.file("package/windows/cli.properties")
    doFirst {
        val out = packageOut.get().asFile
        out.deleteRecursively(); out.mkdirs()
        val jpackage = launcher.get().metadata.installationPath.file("bin/jpackage" + if (isWindows) ".exe" else "").asFile.path
        val args = mutableListOf(jpackage, "--type", type, "--name", appName, "--app-version", installerVersion,
            "--input", packageInput.get().asFile.path, "--main-jar", tasks.jar.get().archiveFileName.get(), "--main-class", "br.app.hxpad.bridge.MainKt",
            "--dest", out.path, "--vendor", "HXpad", "--description", "The HX Stomp on this computer's USB, served to the HXpad app over the network",
            "--icon", file("package/icons/hxpad-bridge." + if (isMac) "icns" else if (isWindows) "ico" else "png").path,
            "--add-modules", "java.base,java.desktop,java.logging,jdk.crypto.ec,jdk.unsupported",
            "--jlink-options", "--strip-debug --no-header-files --no-man-pages --compress zip-9")
        if (type != "app-image") args += listOf("--license-file", rootProject.file("LICENSE").path)
        // a small, quiet JVM, fit for a Raspberry Pi Zero 2 W's 512 MB: one collector thread, a small heap, a small code cache.
        // $APPDIR is the folder of the program's jars, where a copy of libusb in the package is
        for (o in listOf("-Xms16m", "-Xmx96m", "-Xss512k", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=24m",
            "-XX:MaxMetaspaceSize=64m", "-XX:-UsePerfData", "--enable-native-access=ALL-UNNAMED", "-Dhxpad.libdir=\$APPDIR")) args += listOf("--java-options", o)
        // a Mac's program lives in the menu bar: jpackage's Info.plist with LSUIElement (package/macos/resources)
        if (isMac) args += listOf("--mac-package-identifier", "br.app.hxpad.bridge", "--resource-dir", file("package/macos/resources").path)
        // on Windows the program has no console; a second launcher has one, for the terminal way (--terminal, code, --version)
        if (isWindows) args += listOf("--add-launcher", "hxpad-bridge-cli=" + file("package/windows/cli.properties").path)
        if (type == "msi") args += listOf("--win-menu", "--win-shortcut")
        if (type == "deb") args += listOf("--resource-dir", file("package/linux").path, "--linux-package-deps", "libusb-1.0-0, avahi-utils", "--linux-app-category", "sound")
        commandLine(args)
    }
}

// the guard test reads this module's own sources
tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }      // GitHub's log says why, not only where
    systemProperty("hxpad.bridge.src", listOf(file("src/main"), file("src/common")).joinToString(File.pathSeparator))
}
