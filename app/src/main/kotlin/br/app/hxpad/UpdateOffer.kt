package br.app.hxpad

import br.app.hxpad.core.VersionNotes
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.IOException

/** The update window's states. */
sealed interface UpdateOffer {
    class Available(val versionName: String, val notes: List<VersionNotes> = emptyList()) : UpdateOffer
    /** its progress is told apart from the rest of the screen, which is not made again for every hundredth of it */
    class Downloading(percent: Int = 0) : UpdateOffer { val percent = MutableStateFlow(percent) }
    class Ready(val apk: File) : UpdateOffer         // downloaded: Android's "Install" is still needed
    class Installing(val apk: File) : UpdateOffer    // handed to Android, which has not answered yet
    object Failed : UpdateOffer
    /** the installed app was not signed by who signs the published one: Android never puts one over the other */
    object OtherSigner : UpdateOffer
    /** asked for by hand, and the installed version is the published one */
    object UpToDate : UpdateOffer
}

/** The published app and the installed one are signed by different keys (a build made at home, say). */
class OtherSignerException : IOException("the installed app is signed with another key")
