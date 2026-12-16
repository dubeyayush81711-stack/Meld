// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The order a set is played in, so it flows instead of reading as a scored list.
 *
 * Three rules, applied in this order (Ayush, 16 Dec: "jis order me flow bane"):
 * 1. Neighbours stay in one tempo class, and the classes climb, so the set builds instead of jumping.
 * 2. A singer's songs run together, up to three in a row, and then the set moves to another singer: grouped enough
 *    to hear who it is, spaced enough that one voice does not own the whole set.
 * 3. Inside a class the biggest songs come first, so the hits are not buried at the end.
 *
 * Energy is the measured audio band the cue already carries (1-10), never a guess from a tag.
 */
internal object Flow {
    const val RUN = 3

    fun band(energy: Int): Int = when { energy <= 3 -> 0; energy <= 6 -> 1; else -> 2 }

    fun order(cues: List<SetAdmission.Cue>, fame: (Track) -> Double = { 0.0 }): List<SetAdmission.Cue> {
        if (cues.size < 3) return cues
        val out = ArrayList<SetAdmission.Cue>(cues.size)
        for (energyBand in 0..2) {
            val inBand = cues.withIndex().filter { band(it.value.energy) == energyBand }
            if (inBand.isEmpty()) continue
            // artist -> their songs in this class, biggest first
            val queues = LinkedHashMap<String, ArrayDeque<SetAdmission.Cue>>()
            inBand.sortedWith(compareByDescending<IndexedValue<SetAdmission.Cue>> { fame(it.value.track) }.thenBy { it.index })
                .forEach { (_, cue) ->
                    queues.getOrPut(QueueSeed.artistKey(cue.track.artist)) { ArrayDeque() }.addLast(cue)
                }
            // Whichever singer still has the most songs left goes next, except that the singer who just played a run
            // of three waits: that keeps one voice from owning the middle of the set when he has most of the songs.
            var last = ""
            var run = 0
            while (queues.values.any { it.isNotEmpty() }) {
                val pool = queues.entries.filter { it.value.isNotEmpty() }
                val allowed = pool.filter { run < RUN || it.key != last }.ifEmpty { pool }
                val pick = allowed.maxWithOrNull(compareBy({ it.value.size }, { -queues.keys.indexOf(it.key) }))!!
                out += pick.value.removeFirst()
                run = if (pick.key == last) run + 1 else 1
                last = pick.key
            }
        }
        return out
    }
}
