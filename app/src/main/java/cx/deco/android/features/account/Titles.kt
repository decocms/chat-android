package cx.deco.android.features.account

import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Titles a person earns from what they and their Claudes did: each axis has
 * tiers at thresholds, and the headline title is the tier name plus the noun of
 * the strongest axis ("Grandmaster Tokensmith"). A port of decocms/chat
 * `shared/titles.ts`; keep the numbers and words in step with it.
 */
object Titles {
    enum class Axis(val mark: String) { Tokens("✻"), Deploys("🚀"), Messages("💬"), Limits("⚡") }

    /** The order decides ties: an equal tier goes to the earlier axis. */
    val AXES = listOf(Axis.Tokens, Axis.Deploys, Axis.Messages, Axis.Limits)

    /** Minimum value for each tier, tier 0 included. Same length for every axis. */
    val THRESHOLDS: Map<Axis, List<Double>> = mapOf(
        Axis.Tokens to listOf(0.0, 1e6, 1e7, 5e7, 2e8, 1e9, 5e9, 2e10),
        Axis.Messages to listOf(0.0, 25.0, 100.0, 500.0, 2_000.0, 8_000.0, 25_000.0, 100_000.0),
        Axis.Deploys to listOf(0.0, 1.0, 5.0, 20.0, 75.0, 250.0, 750.0, 2_500.0),
        Axis.Limits to listOf(0.0, 1.0, 3.0, 10.0, 25.0, 60.0, 150.0, 400.0),
    )

    private val TIERS = mapOf(
        false to listOf("Neophyte", "Apprentice", "Journeyman", "Expert", "Adept", "Master", "Grandmaster", "Legendary"),
        true to listOf("Neófito", "Aprendiz", "Oficial", "Perito", "Adepto", "Mestre", "Grão-mestre", "Lendário"),
    )
    private val NOUNS = mapOf(
        false to mapOf(Axis.Tokens to "Tokensmith", Axis.Deploys to "Shipwright", Axis.Messages to "Orator", Axis.Limits to "Limit Breaker"),
        true to mapOf(Axis.Tokens to "Forjador de tokens", Axis.Deploys to "Lançador", Axis.Messages to "Orador", Axis.Limits to "Quebra-limites"),
    )

    data class Rank(
        val axis: Axis,
        val value: Double,
        val tier: Int,
        val tierName: String,
        val noun: String,
        /** The next tier's threshold, or null at the top. */
        val next: Double?,
        /** 0..1 of the way from this tier's threshold to the next (1 at the top). */
        val progress: Double,
    )

    data class Title(val title: String, val best: Rank, val ranks: List<Rank>)

    fun rank(axis: Axis, value: Double, pt: Boolean): Rank {
        val t = THRESHOLDS.getValue(axis)
        val v = if (value.isFinite()) max(0.0, value) else 0.0
        var tier = 0
        while (tier + 1 < t.size && v >= t[tier + 1]) tier++
        val next = if (tier + 1 < t.size) t[tier + 1] else null
        val progress = if (next == null) 1.0 else (v - t[tier]) / (next - t[tier])
        return Rank(axis, v, tier, TIERS.getValue(pt)[tier], NOUNS.getValue(pt).getValue(axis), next, progress)
    }

    fun titleFor(tokens: Double, messages: Double, deploys: Double, limits: Double, pt: Boolean): Title {
        val values = mapOf(Axis.Tokens to tokens, Axis.Messages to messages, Axis.Deploys to deploys, Axis.Limits to limits)
        val ranks = AXES.map { rank(it, values.getValue(it), pt) }
        val best = ranks.reduce { b, r -> if (r.tier > b.tier) r else b }
        val title = if (pt) "${best.noun} ${best.tierName}" else "${best.tierName} ${best.noun}"
        return Title(title, best, ranks)
    }

    /** 1234567 → "1.2M": the big numbers on a profile. */
    fun compact(n: Double): String {
        val units = listOf(1e12 to "T", 1e9 to "B", 1e6 to "M", 1e3 to "k")
        for ((d, u) in units) {
            if (n >= d) {
                val x = n / d
                val text = if (x >= 100) String.format(Locale.ROOT, "%.0f", x) else String.format(Locale.ROOT, "%.1f", x).removeSuffix(".0")
                return text + u
            }
        }
        return n.roundToLong().toString()
    }
}
