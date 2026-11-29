package app.profe.core

/** Models the user can choose in Settings, with published per-million-token prices (USD) used for the cost tracker. */
object Models {
    const val OPUS = "claude-opus-5-5"
    const val SONNET = "claude-sonnet-5-5"
    const val HAIKU = "claude-haiku-5-5"
    const val DEFAULT = OPUS

    data class Info(
        val id: String,
        val label: String,
        val blurb: String,
        val inputPerM: Double,
        val outputPerM: Double,
        val cacheReadPerM: Double,
        /** Haiku has no server-side refusal fallback. */
        val supportsServerFallback: Boolean,
    ) {
        val cacheWritePerM: Double get() = inputPerM * 1.25
    }

    val all = listOf(
        Info(OPUS, "Claude Opus 5.5", "Best tutor, richest feedback", 4.0, 20.0, 0.20, true),
        Info(SONNET, "Claude Sonnet 5.5", "Great tutor, about half the cost", 2.0, 10.0, 0.10, true),
        Info(HAIKU, "Claude Haiku 5.5", "Fast and very cheap, simpler feedback", 0.10, 0.50, 0.01, false),
    )

    fun info(id: String): Info = all.firstOrNull { it.id == id } ?: all.first()

    fun costUsd(model: String, u: TokenUsage): Double {
        val p = info(model)
        return (u.input * p.inputPerM + u.output * p.outputPerM +
            u.cacheRead * p.cacheReadPerM + u.cacheWrite * p.cacheWritePerM) / 1_000_000.0
    }
}
