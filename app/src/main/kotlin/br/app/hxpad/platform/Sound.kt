/** A sound file that is no .wav: the assistant, which reads one, is the computer's version's alone (desktop/…/platform/Sound.kt). */
package br.app.hxpad.platform

import br.app.hxpad.core.Cut

val OPENED_BY_SYSTEM: Set<String> = emptySet()

fun Context.decodeSound(@Suppress("UNUSED_PARAMETER") uri: Uri, @Suppress("UNUSED_PARAMETER") cut: Cut): Unit = throw Cut.Unreadable("only WAV is read here")
