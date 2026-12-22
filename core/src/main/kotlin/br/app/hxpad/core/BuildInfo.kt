package br.app.hxpad.core

/**
 * What a customised firmware says it has (HXtra's build info, editor command 0x50): the features built in, by name, how many
 * NAM A2 Lite slots it carries (0 without the block) and the value of each of its own settings when asked. The reply's result
 * is {0: version, 1: [feature], 2: slots, 3: {setting: value}}; its names carry their NUL, as Line 6's strings do.
 */
data class BuildInfo(val version: Int, val features: List<String>, val namSlots: Int, val settings: Map<String, Long>) {
    fun has(feature: String) = feature in features

    companion object {
        /** Null for a result that is not that map (another firmware's use of the number). */
        fun parse(result: Mp?): BuildInfo? {
            val m = result?.map ?: return null
            val version = m[0]?.long ?: return null
            val features = m[1]?.list?.map { name(it) ?: return null } ?: return null
            val settings = m[3]?.map?.entries.orEmpty().mapNotNull { (k, v) -> (name(k) ?: return@mapNotNull null) to (v.long ?: return@mapNotNull null) }.toMap()
            return BuildInfo(version.toInt(), features, m[2]?.long?.toInt() ?: 0, settings)
        }

        private fun name(v: Mp) = (v as? Mp.Str)?.text?.trimEnd('\u0000')
    }
}
