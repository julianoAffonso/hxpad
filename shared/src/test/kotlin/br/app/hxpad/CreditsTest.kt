package br.app.hxpad

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app is made of is credited wherever it is said: in About, in the help and in the READMEs, in both languages. */
class CreditsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
    private fun text(path: String) = File(root, path).readText()

    /** the name each library goes by; one that is not here is not credited yet */
    private fun named(module: String) = when {
        module.startsWith("androidx.camera") -> "CameraX"
        module.startsWith("androidx.compose") -> "Jetpack Compose"
        module.startsWith("androidx.") || module.startsWith("org.jetbrains.androidx") -> "AndroidX"
        module.startsWith("org.jetbrains.compose") -> "Compose Multiplatform"
        module.startsWith("org.jetbrains.kotlinx") -> "Kotlin"
        module.startsWith("com.google.zxing") -> "ZXing"
        module.startsWith("com.squareup.okhttp3") -> "OkHttp"
        module.startsWith("net.java.dev.jna") -> "JNA"
        module.startsWith("org.json") -> "JSON-java"
        module.startsWith("com.microsoft.onnxruntime") -> "ONNX Runtime"
        else -> null
    }
    private val modules = Regex("(?m)^([a-z0-9-]+) = \\{ module = \"([^\"]+)\"").findAll(text("gradle/libs.versions.toml")).associate { it.groupValues[1].replace('-', '.') to it.groupValues[2] }
    private fun shipped(build: String) = Regex("(?m)^ {4}(?:implementation|api|runtimeOnly)\\((?:platform\\()?libs\\.([a-zA-Z0-9.]+)\\)").findAll(text(build)).map { modules.getValue(it.groupValues[1]) }.toList()
    private fun about(file: String) = Regex("name=\"about_credits_text\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).find(text(file))!!.groupValues[1]

    private fun credited(builds: List<String>, more: List<String>, places: Map<String, String>) {
        val used = builds.flatMap(::shipped)
        assertTrue("the libraries were not found", used.size > 3)
        assertEquals("libraries with no credit: add them to About, the help, the READMEs and THIRD-PARTY.txt, and here", emptyList<String>(), used.filter { named(it) == null })
        for (name in used.mapNotNull(::named).toSet() + more + listOf("Kotlin", "Kazuki Terada", "Neural Amp Modeler", "Steven Atkinson", "HXtra", "Denny Wiseman", "hx-stomp-nam-lite", "Derek Bui", "HX Effects NAM Lite", "scottlynn73", "TONE3000", "HelixHelp", "Jason Shimmy"))
            for ((place, said) in places) assertTrue("$name is not credited in $place", name in said)
    }
    private val pages = listOf("README.md", "README.pt-BR.md", "docs/help/index.html", "docs/ajuda/index.html").associateWith(::text)

    @Test fun `the Android app's`() = credited(listOf("app/build.gradle.kts", "core/build.gradle.kts"), emptyList(),
        pages + listOf("values", "values-pt-rBR").map { "app/src/main/res/$it/strings.xml" }.associateWith(::about))

    @Test fun `the computer version's`() = credited(listOf("desktop/build.gradle.kts", "bridge/build.gradle.kts", "core/build.gradle.kts"), listOf("Demucs", "ONNX Runtime", "Skiko", "Skia", "libusb", "OpenJDK", "MCP TypeScript SDK", "Zod"),
        pages + listOf("values", "values-pt-rBR").map { "desktop/src/main/texts/$it/strings.xml" }.associateWith(::about))

    @Test fun `the assistant's package's`() {
        val its = Regex("\"dependencies\": \\{([^}]*)}").find(text("mcp/package.json"))!!.groupValues[1]
        assertEquals("credit a new one too", setOf("@modelcontextprotocol/sdk", "zod"), Regex("\"([^\"]+)\":").findAll(its).map { it.groupValues[1] }.toSet())
    }
}
