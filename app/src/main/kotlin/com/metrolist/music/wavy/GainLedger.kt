package com.wavy.music.wavy

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Every stage that can raise the level writes its current setting here, and the PCM peak line reads it.
 *
 * His phone logged `pcm peak=32767/32767` for sixteen seconds running (16 Dec), which is a clipped output, not a loud
 * one. The line could not say which stage did it, so this ledger does: the peak line now carries the spatial gain, the
 * loudness amount, the bass amount, the equalizer preamp and the player's own volume, and whether nothing at all was
 * boosting. A product near 1.0 with a full-scale peak means the stream itself is mastered that loud; anything above it
 * names the stage that pushed the peak there.
 */
object GainLedger {
    private val values = ConcurrentHashMap<String, Float>()

    fun set(stage: String, gain: Float) { values[stage] = gain }

    fun clear(stage: String) { values.remove(stage) }

    /** Stages that multiply the level. The rest are amounts a processor is told to apply, not multipliers. */
    private val MULTIPLIERS = setOf("player", "spatial", "eq")

    /** One line, stable order, two decimals: "bassAmt=0.00 loudAmt=0.00 player=1.00 spatial=1.00 total=1.00". */
    fun line(): String {
        if (values.isEmpty()) return "none"
        val total = values.entries.filter { it.key in MULTIPLIERS }.fold(1f) { a, e -> a * e.value }
        val stages = values.entries.sortedBy { it.key }
            .joinToString(" ") { it.key + "=" + String.format(Locale.US, "%.2f", it.value) }
        return stages + " total=" + String.format(Locale.US, "%.2f", total)
    }
}
