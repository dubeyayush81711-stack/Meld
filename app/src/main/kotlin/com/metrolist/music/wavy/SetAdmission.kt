package com.wavy.music.wavy

import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object SetAdmission {
    data class Profile(val bpm: Double?, val rms: Double, val pulse: Double) {
        // A relative audio-energy estimate, not a genre, emotion or platform danceability score.
        val energy get() = 0.55 * (rms / 0.27).coerceIn(0.0, 1.0) +
            0.30 * (pulse / 0.49).coerceIn(0.0, 1.0) +
            0.15 * (bpm?.let { ((it - 70) / 100).coerceIn(0.0, 1.0) } ?: 0.0)
    }
    data class Cue(val track: Track, val energy: Int, val reason: String)
    const val MIN_SET = 3

    fun profile(pcm: FloatArray, sampleRate: Int): Profile? {
        if (sampleRate <= 0 || pcm.size.toLong() < sampleRate * 5L) return null
        val rms = sqrt(pcm.sumOf { it.toDouble() * it } / pcm.size)
        if (!rms.isFinite() || rms < 0.005) return null
        val onset = DjAnalysis.onsetEnvelope(pcm, sampleRate)
        val tempo = DjAnalysis.estimateTempo(onset, 512_000.0 / sampleRate)
        // Relative onset strength adds rhythmic information without assuming louder means more danceable.
        val average = onset.average().takeIf { it.isFinite() } ?: 0.0
        val pulse = (average / rms * 24.0).coerceIn(0.0, 1.0)
        return Profile(tempo?.bpm, rms, pulse)
    }

    fun key(value: String) = when (val k = value.trim().lowercase()) {
        "desi hip-hop" -> "hip-hop"
        "shaadi", "sangeet" -> "wedding"
        "club night", "house party" -> "party"
        else -> k
    }

    fun sameCredit(a: String, b: String): Boolean {
        val name = RecCheck.norm(a)
        return name.isNotBlank() && (" " + RecCheck.norm(b) + " ").contains(" $name ")
    }

    fun select(
        input: List<Track>, answer: SetFilter.Answer, kinds: Set<String>, played: Set<String>,
        profiles: Map<String, Profile>, membership: Map<Pair<String, String>, Set<String>>,
    ): List<Cue> {
        data class Candidate(val track: Track, val energy: Double?, val playlistWeight: Int, val popularityOrder: Int, val language: String, val highStyle: Boolean)
        val moment = key(answer.occasion)
        val night = key(answer.night)
        val wanted = kinds.mapNotNull { raw ->
            raw.split('|', limit = 2).takeIf { it.size == 2 }?.let { LangGuard.canonical(it[0]) to key(it[1]) }
        }.groupBy({ it.first }, { it.second })
        val candidates = input.mapIndexedNotNull { i, track ->
            if (track.id in played || !LangGuard.eligible(track, answer.languages)) return@mapIndexedNotNull null
            if (answer.artists.isNotEmpty() && answer.artists.none { sameCredit(it, track.artist) }) return@mapIndexedNotNull null
            val lang = LangGuard.verifiedLanguage(track) ?: return@mapIndexedNotNull null
            val styles = wanted[lang].orEmpty() + wanted["any"].orEmpty() +
                (if (lang in setOf("tamil", "telugu", "kannada", "malayalam")) wanted["south"].orEmpty() else emptyList())
            fun listed(kind: String) = track.id in membership[lang to kind].orEmpty()
            val energy = profiles[track.id]?.energy
            val needsMood = moment.isNotBlank() || night.isNotBlank() || styles.isNotEmpty()
            if (needsMood && energy == null) return@mapIndexedNotNull null
            // Audio can select energetic music; it cannot establish semantic styles such as Wedding, Sufi or Retro.
            if (styles.isNotEmpty() && styles.none { listed(it) || it in setOf("party", "dance", "gym / workout") }) return@mapIndexedNotNull null
            if (moment == "wedding" && !listed("wedding")) return@mapIndexedNotNull null
            if (moment !in setOf("", "party", "wedding", "birthday")) return@mapIndexedNotNull null
            val weight = (if (moment.isNotBlank() && listed(moment)) 2 else 0) +
                (if (moment == "birthday" && listed("party")) 1 else 0) + (if (styles.any(::listed)) 1 else 0)
            Candidate(track, energy, weight, i, lang, styles.any { it in setOf("party", "dance", "gym / workout") })
        }
        val highMoment = moment in setOf("party", "birthday") || night in setOf("only bangers", "peak")
        val low = night == "winding down"
        val mid = night == "warming up"
        fun high(c: Candidate) = highMoment || c.highStyle
        if (highMoment && low) return emptyList()
        val energyByLanguage = candidates.groupBy { it.language }.mapValues { (_, group) -> group.mapNotNull { it.energy }.sorted() }
        val eligible = candidates.filter { c ->
            val energy = c.energy
            val band = energyByLanguage[c.language].orEmpty()
            val upper = band.getOrNull((band.size / 2).coerceAtMost((band.size - MIN_SET).coerceAtLeast(0)))
            val lower = band.getOrNull(band.size / 2)
            when {
                high(c) && low -> false
                mid && (energy == null || energy !in 0.24..0.72) -> false
                high(c) -> energy != null && energy >= maxOf(0.43, upper ?: 1.0)
                low -> energy != null && energy <= minOf(0.60, lower ?: 0.0)
                else -> true
            }
        }.sortedWith(compareByDescending<Candidate> { it.playlistWeight }
            .thenBy { when { high(it) -> -(it.energy ?: 0.0); low || mid -> it.energy ?: 0.0; else -> 0.0 } }
            .thenBy { it.popularityOrder })
        val seen = played.toMutableSet()
        val songKeys = hashSetOf<String>()
        val artists = hashMapOf<String, Int>()
        return eligible.mapNotNull {
            val t = it.track
            val lead = QueueSeed.artistKey(t.artist)
            val song = QueueSeed.songKey(t)
            if (t.id in seen || song in songKeys || (artists[lead] ?: 0) >= 4) return@mapNotNull null
            seen.add(t.id); songKeys.add(song); artists[lead] = (artists[lead] ?: 0) + 1
            val reason = if (it.playlistWeight > 0) "Chart or curated hit · playlist and audio match" else
                if (it.energy != null) "Chart or curated hit · audio match" else "Chart or curated hit"
            Cue(t, it.energy?.let { e -> (1 + e * 9).roundToInt().coerceIn(1, 10) } ?: 6, reason)
        }.takeIf { it.size >= MIN_SET }.orEmpty()
    }
}
