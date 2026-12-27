package br.app.hxpad.core

import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * This file, written whole, takes the place of [old], which may be there. Not `File.renameTo`: on Windows it refuses to replace a file.
 * Windows also refuses for a moment while another program (an antivirus) reads it, so it is tried for a second; then it throws, and [old] stays.
 */
fun File.takePlaceOf(old: File, tries: Int = 20, move: (File, File) -> Unit = { from, to -> Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING) }) {
    var tried = 0
    while (true) try { move(this, old); return } catch (e: AccessDeniedException) { if (++tried >= tries) throw IOException(e); Thread.sleep(50) }
}
