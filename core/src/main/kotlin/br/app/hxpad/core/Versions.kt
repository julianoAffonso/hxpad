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
