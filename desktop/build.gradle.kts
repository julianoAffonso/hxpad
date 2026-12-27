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
    @get:OutputDirectory abstract val code: DirectoryProperty
    @get:OutputDirectory abstract val tables: DirectoryProperty

    private fun read(folder: String): Map<String, String> {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(res.get().file("$folder/strings.xml").asFile)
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
        mapOf("en" to base, "pt" to base + read("values-pt-rBR")).forEach { (language, table) ->
            Properties().apply { names.forEachIndexed { n, name -> setProperty("$n", table.getValue(name)) } }
                .let { p -> tables.get().file("texts-$language.properties").asFile.outputStream().use { p.store(it, null) } }
        }
    }
}

val texts = tasks.register<Texts>("texts") {
    res.set(rootProject.layout.projectDirectory.dir("app/src/main/res"))
    code.set(layout.buildDirectory.dir("texts/kotlin"))
    tables.set(layout.buildDirectory.dir("texts/resources"))
}

sourceSets.main {
    // the app's own files, but those that are Android's alone: each has its counterpart here (or, so far, a line in NotYet.kt)
    kotlin.srcDir(rootProject.file("app/src/main/kotlin"))
    val androids = listOf("AndroidCable", "AndroidFiles", "AndroidLink", "AutoBlocker", "BridgeFinder", "ErrorReports", "Install", "MainActivity", "Meter", "MidiLearn", "Online", "Previews",
        "QrScan", "RamTrial", "UnitUsb", "UnitWork", "Update").map { "/app/src/main/kotlin/br/app/hxpad/$it.kt" }
    kotlin.exclude { f -> androids.any { f.file.invariantSeparatorsPath.endsWith(it) } }
    kotlin.srcDir(texts.flatMap { it.code })
    resources.srcDir(rootProject.file("app/src/main/assets"))
    resources.srcDir(rootProject.file("app/src/main/res/drawable-nodpi"))
    resources.srcDir(texts.flatMap { it.tables })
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
    testImplementation(libs.junit)
}

val commits = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }.standardOutput.asText.get().trim()

compose.desktop {
    application {
        mainClass = "br.app.hxpad.desktop.MainKt"
        // the Java that goes in the package, as the Bridge's: 21, which still comes with what jlink cuts it from
        javaHome = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }.get().metadata.installationPath.asFile.path
        jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dhxpad.version=0.1.$commits")
        nativeDistributions {
            packageName = "HXpad"
            packageVersion = "1.0.$commits"      // macOS refuses a first number of 0
            modules("java.base", "java.desktop", "java.logging", "java.net.http", "jdk.crypto.ec", "jdk.unsupported")
            macOS { bundleID = "br.app.hxpad.desktop"; iconFile.set(rootProject.file("bridge/package/icons/hxpad-bridge.icns")) }
        }
    }
}

tasks.test {
    systemProperty("hxpad.nousb", "1")
    systemProperty("hxpad.home", temporaryDir.resolve("home").path)
    systemProperty("hxpad.language", "pt")
    systemProperty("pictures.dir", project.findProperty("picturesDir")?.toString() ?: layout.buildDirectory.dir("outputs/pictures").get().asFile.path)
}
