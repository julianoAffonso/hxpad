package br.app.hxpad.desktop

import br.app.hxpad.ClaudeSetup
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.Linux
import br.app.hxpad.platform.openPage
import br.app.hxpad.platform.warn
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Install in Claude": the extension that came in the package (mcp/mcpb.mjs) is handed to the system's program for .mcpb,
 * Claude Desktop, which shows its own installation screen. Nothing of Claude's is read or written here.
 */
internal class ClaudeInstall(
    private val app: Application,
    private val extension: File? = System.getProperty("compose.application.resources.dir")?.let { File(it, "hxpad.mcpb") },
    /** false: nothing took the file */
    private val opens: (File) -> Boolean = ::openWithSystem,
    private val page: (String) -> Unit = { app.openPage(it) },
) : ClaudeSetup {
    override val came get() = extension?.isFile == true

    override fun install(): Boolean {
        val source = extension?.takeIf { it.isFile } ?: return false
        // from a place that stays and can be written to: the program's own folder is replaced by an update, and may be read-only
        val kept = File(File(app.noBackupFilesDir, "claude").apply { mkdirs() }, "hxpad.mcpb")
        return runCatching { source.copyTo(kept, overwrite = true); opens(kept) }.onFailure { warn("the Claude extension did not open", it) }.getOrDefault(false)
    }

    override fun download() = page(DOWNLOAD)

    companion object { const val DOWNLOAD = "https://claude.com/download" }
}

private fun openWithSystem(file: File): Boolean {
    val os = System.getProperty("os.name").lowercase()
    // a Mac's "open" ends in an error when no application takes the file
    if ("mac" in os) return run("/usr/bin/open", file.path) != null
    if (!Linux.here) { java.awt.Desktop.getDesktop().open(file); return true }
    // a .mcpb is a zip: with no Claude registered for it an archive program would open it, which helps nobody
    val type = run("xdg-mime", "query", "filetype", file.path)?.trim()?.ifEmpty { null } ?: return false
    if (run("xdg-mime", "query", "default", type)?.contains("claude", ignoreCase = true) != true) return false
    return run("xdg-open", file.path) != null
}

/** What a tool of the system says; null when it is not there or ends in an error. */
private fun run(vararg command: String): String? = runCatching {
    val builder = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD)
    System.getProperty("jpackage.app-path")?.let { br.app.hxpad.bridge.Updates.clean(builder.environment(), File(it)) }      // what opens is no Java of ours
    val p = builder.start()
    if (!p.waitFor(20, TimeUnit.SECONDS)) return null
    p.inputStream.bufferedReader().readText().takeIf { p.exitValue() == 0 }
}.getOrNull()
