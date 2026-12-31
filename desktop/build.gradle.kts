import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.desktop)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

/** The app's texts (res/values*) as an R.string of numbers and a table per language, for a computer, where Android's aapt is not. */
abstract class Texts : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val res: DirectoryProperty
    /** the texts a computer says in another way, in the same folders */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val own: DirectoryProperty
    @get:OutputDirectory abstract val code: DirectoryProperty
    @get:OutputDirectory abstract val tables: DirectoryProperty

    private fun read(folder: String, from: DirectoryProperty = res): Map<String, String> {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(from.get().file("$folder/strings.xml").asFile)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { nodes.item(it).attributes.getNamedItem("name").nodeValue to plain(nodes.item(it).textContent) }
    }

    /** what aapt makes of a text: white space folded unless quoted, and its escapes */
    private fun plain(raw: String): String {
        val out = StringBuilder(); var quoted = false; var i = 0; var space = false
        while (i < raw.length) {
            val c = raw[i++]
            if (c == '"') { quoted = !quoted; continue }
            if (!quoted && c.isWhitespace()) { space = true; continue }
            if (space) { if (out.isNotEmpty()) out.append(' '); space = false }
            if (c != '\\' || i == raw.length) { out.append(c); continue }
            when (val e = raw[i++]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'u' -> { out.append(raw.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                else -> out.append(e)
            }
        }
        return out.toString()
    }

    @TaskAction fun write() {
        val base = read("values")
        val names = base.keys.sorted()
        val pictures = res.get().asFile.listFiles()!!.filter { it.name.startsWith("drawable") }.flatMap { it.listFiles()!!.toList() }.map { it.nameWithoutExtension }.distinct().sorted()
        code.get().file("R.kt").asFile.writeText(buildString {
            append("package br.app.hxpad\n\nobject R {\n    object string {\n")
            names.forEachIndexed { n, name -> append("        const val $name = $n\n") }
            append("    }\n    object drawable {\n")
            pictures.forEachIndexed { n, name -> append("        const val $name = $n\n") }
            append("    }\n}\n")
        })
        val ownBase = read("values", own); val ownPortuguese = read("values-pt-rBR", own)
        check(ownBase.keys == ownPortuguese.keys && base.keys.containsAll(ownBase.keys)) { "desktop/src/main/texts: a name that is not in every language, or not the app's" }
        mapOf("en" to base + ownBase, "pt" to base + read("values-pt-rBR") + ownPortuguese).forEach { (language, table) ->
            Properties().apply { names.forEachIndexed { n, name -> setProperty("$n", table.getValue(name)) } }
                .let { p -> tables.get().file("texts-$language.properties").asFile.outputStream().use { p.store(it, null) } }
        }
    }
}

val texts = tasks.register<Texts>("texts") {
    res.set(rootProject.layout.projectDirectory.dir("app/src/main/res"))
    own.set(layout.projectDirectory.dir("src/main/texts"))
    code.set(layout.buildDirectory.dir("texts/kotlin"))
    tables.set(layout.buildDirectory.dir("texts/resources"))
}

// what runs the model that takes one instrument out of a song (SeparateNet.kt): its library carries every system, and the Macs'
// debugging files; only what this system runs goes in the program
val engine: Configuration by configurations.creating { isTransitive = false }
val engineHere by tasks.registering(Jar::class) {
    val os = System.getProperty("os.name").lowercase().let { if ("mac" in it) "osx" else if ("win" in it) "win" else "linux" }
    val arch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "aarch64" else "x64" }
    archiveFileName.set("onnxruntime-$os-$arch.jar"); destinationDirectory.set(layout.buildDirectory.dir("engine"))
    isPreserveFileTimestamps = false; isReproducibleFileOrder = true
    from({ engine.map { zipTree(it) } }) {
        exclude("**/*.dSYM/**", "META-INF/MANIFEST.MF")
        exclude { val path = it.relativePath.pathString; path.startsWith("ai/onnxruntime/native/") && !it.isDirectory && !path.startsWith("ai/onnxruntime/native/$os-$arch/") }
        includeEmptyDirs = false
    }
    // of Microsoft's Visual C++ files the one the library needs and Java does not bring
    if (os == "win") from(File(System.getenv("SystemRoot") ?: "C:/Windows", "System32/msvcp140_1.dll")) { into("ai/onnxruntime/native/win-x64") }
}

sourceSets.main {
    kotlin.srcDir(rootProject.file("shared/src/main/kotlin"))      // the screens and the session, the Android app's too
    kotlin.srcDir(texts.flatMap { it.code })
    resources.srcDir(rootProject.file("app/src/main/assets"))
    resources.srcDir(rootProject.file("app/src/main/res/drawable-nodpi"))
    resources.srcDir(rootProject.file("app/src/main/res/drawable"))      // the launcher's drawing, which the program's icons are drawn from
    resources.srcDir(texts.flatMap { it.tables })
}

sourceSets.test {
    kotlin.srcDir(rootProject.file("shared/src/test/kotlin"))      // the app's own tests of the session: what was once wrong stays right here too
    kotlin.srcDir(rootProject.file("core/src/standIns/kotlin"))      // the unit's updater and the firmware files of the tests, in no program
}

dependencies {
    implementation(project(":core"))
    implementation(project(":bridge"))      // the unit over a computer's USB, and the Bridge itself: the remote control
    implementation(testFixtures(project(":core")))
    implementation(libs.ui.desktop)
    implementation(libs.foundation.desktop)
    implementation(libs.material3.desktop)
    implementation(libs.lifecycle.viewmodel.desktop)
    implementation(libs.lifecycle.runtime.desktop)
    implementation(libs.coroutines.swing)      // the window's own thread, as Dispatchers.Main
    implementation(libs.json)
    implementation(libs.jna)
    engine(libs.onnxruntime)
    implementation(files(engineHere))
    testImplementation(libs.junit)
    testImplementation(libs.ui.test.desktop)
}

// who the app is to TONE3000 and where its errors go, as the Android app takes them: never in the source
val local = Properties().apply { rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load) }
// a build without it reports nothing (ErrorReports)
val errorRelay: String = local.getProperty("errors.relay") ?: System.getenv("HXPAD_ERROR_RELAY") ?: ""
val tone3000: String = local.getProperty("tone3000.clientId")
    ?: System.getenv("HXPAD_TONE3000_CLIENT_ID") ?: ""
val commits = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }.standardOutput.asText.get().trim()

// what goes in the package beside the program: the licences, where no system has one libusb as it came from its project, and the
// Claude Desktop extension the program hands over (ClaudeInstall.kt)
//   -Phxpad.mcpb=/path/to/hxpad.mcpb          (node mcp/mcpb.mjs; without it the program offers no installation)
//   -Phxpad.libusb=/path/to/libusb-1.0.dylib   -Phxpad.libusb.notes=/path/to/notes.txt      (as the Bridge's package takes them)
val beside by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("beside"))
    into("common/licenses") { from(rootProject.file("LICENSE"), rootProject.file("NOTICE"), rootProject.file("bridge/package/licenses")) }
    (findProperty("hxpad.libusb") as String?)?.let { path -> into("common") { from(file(path)) { rename { if (it.endsWith(".dll")) "libusb-1.0.dll" else "libusb-1.0.dylib" } } } }
    (findProperty("hxpad.mcpb") as String?)?.let { path -> into("common") { from(file(path).also { check(it.isFile) { "hxpad.mcpb: no file at $it" } }) { rename { "hxpad.mcpb" } } } }
    (findProperty("hxpad.libusb.notes") as String?)?.let { path -> into("common/licenses") { from(file(path)) { rename { "libusb-VERSION.txt" } } } }
}

compose.desktop {
    application {
        mainClass = "br.app.hxpad.desktop.MainKt"
        // the Java that goes in the package, as the Bridge's
        javaHome = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(libs.versions.java.get())) }.get().metadata.installationPath.asFile.path
        jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dhxpad.version=0.1.$commits", "-Dhxpad.tone3000=$tone3000", "-Dhxpad.errorRelay=$errorRelay")
        nativeDistributions {
            packageName = "HXpad"
            appResourcesRootDir.set(layout.dir(beside.map { it.destinationDir }))
            packageVersion = "1.0.$commits"      // macOS refuses a first number of 0
            modules("java.base", "java.desktop", "java.logging", "java.management", "java.net.http", "jdk.management", "jdk.crypto.ec", "jdk.unsupported")
            macOS { bundleID = "br.app.hxpad.desktop"; iconFile.set(layout.projectDirectory.file("package/icons/hxpad.icns"))
                layout.projectDirectory.file("package/entitlements.plist").let { entitlementsFile.set(it); runtimeEntitlementsFile.set(it) }
                // the links TONE3000's page and a bridge's QR code answer with
                infoPlist { extraKeysRawXml = "<key>CFBundleURLTypes</key><array><dict><key>CFBundleURLName</key><string>br.app.hxpad</string><key>CFBundleURLSchemes</key><array><string>hxpad</string></array></dict></array>" +
                    "<key>NSMicrophoneUsageDescription</key><string>To measure a preset's sound, and record you playing, from the HX Stomp's USB audio, when you agree. Para medir o som de um preset e gravar você tocando, pelo áudio USB do HX Stomp, quando você concorda.</string>" +
                    "<key>CFBundleLocalizations</key><array><string>en</string><string>pt-BR</string></array><key>NSBonjourServices</key><array><string>_hxpad._tcp</string></array>" +
                    "<key>NSLocalNetworkUsageDescription</key><string>To edit an HX Stomp that is on another device of your network. Para editar um HX Stomp que está em outro aparelho da sua rede.</string>" }
            }
            linux { iconFile.set(layout.projectDirectory.file("package/icons/hxpad.png")) }
            windows { iconFile.set(layout.projectDirectory.file("package/icons/hxpad.ico")) }
        }
    }
}

// on a Mac, the program's own UUID: without it macOS takes HXpad for HXpad Bridge and keeps it off the local network (mac_identity.py)
tasks.matching { it.name == "createDistributable" }.configureEach {
    val step = layout.projectDirectory.file("package/mac_identity.py").asFile; val made = layout.buildDirectory.dir("compose/binaries/main/app/HXpad.app").get().asFile
    val mac = "mac" in System.getProperty("os.name").lowercase()
    inputs.file(step)
    doLast { if (mac) { val p = ProcessBuilder("python3", "-I", step.path, made.path).redirectErrorStream(true).start(); val said = p.inputStream.bufferedReader().readText(); check(p.waitFor() == 0) { "mac_identity.py failed: $said" } } }
}

// the packages' icons, made again from the launcher's drawing after it changes (they are kept in the repository)
tasks.register<JavaExec>("icons") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("br.app.hxpad.desktop.LogoKt")
    args(layout.projectDirectory.dir("package/icons").asFile.path)
}

// by hand, with an HX Stomp plugged in: whether Java's sound reaches its USB 5/6 (ReampOnUnit.kt)
tasks.register<JavaExec>("reampCheck") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("br.app.hxpad.desktop.ReampOnUnitKt")
    if (project.hasProperty("play")) args("play")
}

// by hand: "Match volumes" proved against an HX Stomp, or the made-up one (EqualizeOnUnit.kt); without HXPAD_UNIT_PROOF it does nothing
tasks.register<JavaExec>("equalizeProof") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("br.app.hxpad.EqualizeOnUnitKt")
}

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }      // GitHub's log says why, not only where
    maxHeapSize = "2g"
    setForkEvery(12)
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)
    systemProperty("hxpad.nousb", "1")
    systemProperty("hxpad.home", temporaryDir.resolve("home").path)       // each test process then takes a folder of its own in it (testApp)
    // as the app's tests, which read the English words; the help's pictures (HelpScreens.kt) are also drawn with -PpicturesLanguage=pt
    systemProperty("hxpad.language", project.findProperty("picturesLanguage")?.toString() ?: "en")
    systemProperty("pictures.dir", project.findProperty("picturesDir")?.toString() ?: layout.buildDirectory.dir("outputs/pictures").get().asFile.path)
    project.findProperty("separatorModel")?.let { systemProperty("separator.model", it.toString()) }
}
