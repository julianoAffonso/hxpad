package br.app.hxpad.core

/** What's new in a version, in the app's two languages. */
class VersionNotes(val versionCode: Long, val versionName: String, val en: List<String>, val pt: List<String>)

/** What's published in the latest GitHub release (the Release workflow saves it with the APK, as hxpad-version.json). */
class PublishedVersion(val versionCode: Long, val versionName: String, val notes: List<VersionNotes>) {
    /** What someone on `installed` hasn't seen yet: every version skipped, newest first. */
    fun notesSince(installed: Long): List<VersionNotes> = notes.filter { it.versionCode > installed }

    companion object {
        /** Reads the published file; a file that is not one (a web page in its place, a download cut short) is refused. */
        fun parse(text: String): PublishedVersion {
            val o = Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("the published version is not an object")
            fun code(m: Map<*, *>) = (m["versionCode"] as? Double)?.toLong() ?: throw IllegalArgumentException("no versionCode")
            fun lines(v: Any?) = (v as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val notes = (o["notes"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
                .map { n -> VersionNotes(code(n), n["versionName"] as? String ?: "", lines(n["en"]), lines(n["pt"])) }
            return PublishedVersion(code(o), o["versionName"] as? String ?: throw IllegalArgumentException("no versionName"), notes)
        }
    }
}

/**
 * The Bridge's versions ("0.1.343"): published on their own, so not the app's. A version that is not such a name (a build made
 * at home says "development") is never older than another.
 */
object BridgeVersion {
    /** the file beside the packages in the release "bridge", in the shape of the app's own */
    const val URL = "https://github.com/julianoAffonso/hxpad/releases/download/bridge/bridge-version.json"

    private fun numbers(v: String) = v.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size > 1 }

    /** Whether `published` is newer than `running`; empty is a bridge from before they told their version, older than any that is. */
    fun newer(published: String, running: String): Boolean {
        val p = numbers(published) ?: return false
        if (running.isEmpty()) return true
        val r = numbers(running) ?: return false
        for (i in 0 until maxOf(p.size, r.size)) (p.getOrElse(i) { 0 }).compareTo(r.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
        return false
    }
}

/** How a downloaded APK goes in. */
enum class InstallPlan {
    /** Android must first allow "install apps from this source" for the app. */
    NEEDS_SOURCE_PERMISSION,
    /** Android 12+: an installer session that doesn't ask for a tap when the system lets an update through. */
    SESSION,
    /** Older Android (or a session that couldn't start): the system installer screen, which always asks. */
    SCREEN;

    companion object {
        /** First Android version where an installer session can skip the confirmation tap (S, API 31). */
        const val SESSION_SDK = 31

        /** After a session failed, trying again goes straight to the system screen, which always works. */
        fun choose(sdk: Int, canInstall: Boolean, sessionFailed: Boolean = false): InstallPlan = when {
            !canInstall -> NEEDS_SOURCE_PERMISSION
            sdk >= SESSION_SDK && !sessionFailed -> SESSION
            else -> SCREEN
        }
    }
}
