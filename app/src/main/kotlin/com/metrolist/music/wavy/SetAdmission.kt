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

    /**
     * What the set was built on. Tier 3 is the strict build, tier 2 lets a playlist that names the mood stand in for
     * measured audio, and tier 0 means no honest set reached three songs: the note then says which gate was short
     * and how many songs each gate had, so the screen can ask for the one change that would fill it.
     */
    data class Result(val cues: List<Cue>, val tier: Int, val note: String, val stage: Int = 0)

    /** Three songs is the point below which a set is not a set. */
    const val MIN_SET = 3
    /** A mix or a set is never shorter than this: below it the answer is a sentence, not five songs (Ayush, 16 Dec). */
    const val FLOOR = 30
    /** What a set should reach when the supply allows it. */
    const val TARGET = 40
    /** Moods whose energy can be read from the audio itself: a loud, driving track is a party track. */
    private val energetic = setOf("party", "dance", "gym / workout")
    private val south = setOf("tamil", "telugu", "kannada", "malayalam")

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
        "aarti / bhakti", "aarti", "bhakti", "devotional", "bhajan" -> "aarti"
        "desi hip-hop" -> "hip-hop"
        "shaadi", "sangeet" -> "wedding"
        "club night", "house party" -> "party"
        else -> k
    }

    fun sameCredit(a: String, b: String): Boolean {
        val name = RecCheck.norm(a)
        return name.isNotBlank() && (" " + RecCheck.norm(b) + " ").contains(" $name ")
    }

    /** The kinds chosen for one language, keyed "lang|kind" and grouped by language. */
    private fun wanted(kinds: Set<String>): Map<String, List<String>> = kinds.mapNotNull { raw ->
        raw.split('|', limit = 2).takeIf { it.size == 2 }?.let { LangGuard.canonical(it[0]) to key(it[1]) }
    }.groupBy({ it.first }, { it.second })

    private fun stylesFor(wanted: Map<String, List<String>>, lang: String): List<String> =
        wanted[lang].orEmpty() + wanted["any"].orEmpty() +
            (if (lang in south) wanted["south"].orEmpty() else emptyList())

    /**
     * The structural gates, with no mood judgement: right language, right guest artist, not already played. The set
     * planner measures audio for exactly these, instead of spending its budget on songs that could never be used.
     */
    fun survivors(input: List<Track>, answer: SetFilter.Answer, played: Set<String>): List<Track> =
        input.filter { track ->
            track.id !in played && LangGuard.eligible(track, answer.languages) &&
                (answer.artists.isEmpty() || answer.artists.any { sameCredit(it, track.artist) }) &&
                LangGuard.verifiedLanguage(track) != null
        }

    /** True when a build with these answers needs measured audio before any song can be admitted. */
    fun needsAudio(answer: SetFilter.Answer, kinds: Set<String>): Boolean {
        val moment = key(answer.occasion)
        return moment.isNotBlank() || key(answer.night).isNotBlank() || kinds.isNotEmpty()
    }

    private data class Candidate(
        val track: Track, val energy: Double?, val weight: Int, val order: Int, val language: String,
        val styles: List<String>, val listed: Set<String>, val momentListed: Boolean,
        val highBar: Double, val lowBar: Double,
        val highMoment: Boolean, val semanticMoment: Boolean, val lowNight: Boolean, val midNight: Boolean,
    )

    private fun admitted(c: Candidate, tier: Int): Boolean {
        if (c.highMoment && c.lowNight) return false
        // A stage of the night is a claim about the audio itself, so it is only ever read from measured audio.
        if ((c.midNight || c.lowNight) && (c.energy == null || !inNight(c))) return false
        val byAudio = c.energy != null && c.energy >= c.highBar
        val energeticListed = c.listed.any { it in energetic } || (c.highMoment && c.momentListed)
        // Kinds are a union, the way the chips read: a song that matches any chosen kind belongs in the set, and a song
        // that matches more of them ranks higher. Requiring every chosen kind at once is what emptied the set when
        // Punjabi was asked for Party and Wedding together (Ayush, 16 Dec).
        if (c.styles.isNotEmpty() && c.styles.none { s ->
                if (s in energetic) byAudio || (tier <= 2 && energeticListed) else s in c.listed
            }) return false
        // The occasion is a single choice, so it is required: a wedding set is made of wedding songs.
        if (c.semanticMoment && !c.momentListed) return false
        if (c.semanticMoment && tier == 3 && c.energy == null) return false
        // An energetic occasion still has to sound energetic, from measured audio or a playlist that says so.
        if (c.highMoment && !byAudio && !(tier <= 2 && energeticListed)) return false
        return true
    }

    /** 1.0 for a playlist that names the mood and audio that agrees, down to 0 with no evidence at all. */
    private fun moodOf(c: Candidate): Double = when {
        c.weight > 0 && c.energy != null -> 1.0
        c.weight > 0 -> 0.7
        c.energy != null -> 0.5
        else -> 0.0
    }

    private fun moodLabel(c: Candidate): String = when {
        c.weight > 0 && c.energy != null -> "playlist and audio match"
        c.weight > 0 -> "playlist match"
        c.energy != null -> "audio match"
        else -> ""
    }

    private fun inNight(c: Candidate): Boolean = when {
        c.midNight -> c.energy != null && c.energy in 0.24..0.72
        c.lowNight -> c.energy != null && c.energy <= minOf(0.60, c.lowBar)
        else -> true
    }

    fun select(
        input: List<Track>, answer: SetFilter.Answer, kinds: Set<String>, played: Set<String>,
        profiles: Map<String, Profile>, membership: Map<Pair<String, String>, Set<String>>,
        signals: (Track) -> SetScore.Signals = { SetScore.neutral(it) },
        floor: Int = MIN_SET,
        artistPicked: Set<String> = emptySet(),
    ): Result {
        val moment = key(answer.occasion)
        val night = key(answer.night)
        val highMoment = moment in setOf("party", "birthday")
        // An occasion that names a genre can only be proven by a playlist that names it: a wedding, an aarti. The two
        // that are about energy (party, birthday) are proven by the audio, because YouTube Music publishes no birthday
        // list for these languages at all (measured, 16 Dec).
        val semanticMoment = moment.isNotBlank() && moment !in energetic && moment != "birthday"
        val lowNight = night == "winding down"
        val midNight = night == "warming up"

        fun listed(track: Track, lang: String, kind: String) = track.id in membership[lang to kind].orEmpty()

        fun prepare(useKinds: Set<String>): List<Candidate> {
            val wanted = wanted(useKinds)
            val drafts = input.mapIndexedNotNull { i, track ->
                if (track.id in played || !LangGuard.eligible(track, answer.languages)) return@mapIndexedNotNull null
                // A song fetched from a picked artist's own page counts as theirs: a producer's page lists the
                // singers he produced, and he picked the producer on purpose.
                if (answer.artists.isNotEmpty() && track.id !in artistPicked &&
                    answer.artists.none { sameCredit(it, track.artist) }) return@mapIndexedNotNull null
                val lang = LangGuard.verifiedLanguage(track) ?: return@mapIndexedNotNull null
                val styles = stylesFor(wanted, lang).distinct()
                val names = styles.filter { listed(track, lang, it) }.toSet() +
                    listOfNotNull(moment.takeIf { it.isNotBlank() && listed(track, lang, it) })
                val weight = (if (moment.isNotBlank() && moment in names) 2 else 0) +
                    (if (moment == "birthday" && listed(track, lang, "party")) 1 else 0) +
                    (if (styles.any { it in names }) 1 else 0)
                Candidate(track, profiles[track.id]?.energy, weight, i, lang, styles, names,
                    moment.isNotBlank() && listed(track, lang, moment), 1.0, 0.0,
                    highMoment, semanticMoment, lowNight, midNight)
            }
            // Each language keeps its own energy scale: a quiet-language pool is not compared with a loud one.
            val bands = drafts.filter { it.energy != null }.groupBy { it.language }
                .mapValues { (_, g) -> g.mapNotNull { it.energy }.sorted() }
            return drafts.map { c ->
                val band = bands[c.language].orEmpty()
                val upper = band.getOrNull((band.size / 2).coerceAtMost((band.size - MIN_SET).coerceAtLeast(0)))
                val lower = band.getOrNull(band.size / 2)
                c.copy(highBar = maxOf(0.43, upper ?: 1.0), lowBar = minOf(0.60, lower ?: 0.0))
            }
        }

        fun build(candidates: List<Candidate>, tier: Int, repeatDays: Double): List<Cue> {
            val ordered = candidates.sortedWith(compareByDescending<Candidate> { it.weight }
                .thenByDescending { c -> if (c.highMoment || c.styles.any { it in energetic }) c.energy ?: -1.0 else 0.0 }
                .thenBy { c -> if (c.lowNight || c.midNight) c.energy ?: 1.0 else 0.0 }
                .thenBy { it.order })
            // What this phone knows decides the order: fame, mood evidence, taste, freshness and the hour, scored.
            val scored = ordered.filter { admitted(it, tier) }
                .map { c -> c to signals(c.track).copy(mood = moodOf(c)) }
                .filterNot { SetScore.blocked(it.second, repeatDays) }
                .sortedByDescending { SetScore.score(it.second) }
            // Diversity: never the same song twice, and no artist more than the cap for a set this size.
            val seen = played.toMutableSet()
            val songKeys = hashSetOf<String>()
            val artists = hashMapOf<String, Int>()
            val cap = SetScore.artistCap(scored.size)
            val kept = scored.filter { (c, _) ->
                val lead = QueueSeed.artistKey(c.track.artist)
                val song = QueueSeed.songKey(c.track)
                if (c.track.id in seen || song in songKeys || (artists[lead] ?: 0) >= cap) false
                else {
                    seen.add(c.track.id); songKeys.add(song); artists[lead] = (artists[lead] ?: 0) + 1
                    true
                }
            }.toMutableList()
            // Freshness quota: every fifth slot goes to the best song he has never heard, so the set is not the same
            // twenty songs forever. Deterministic: the best unheard song, in score order.
            var i = SetScore.FRESH_EVERY - 1
            while (i < kept.size) {
                if (kept[i].second.daysSince != null) {
                    val k = (i until kept.size).firstOrNull { kept[it].second.daysSince == null }
                    if (k != null) { val tmp = kept[i]; kept[i] = kept[k]; kept[k] = tmp }
                }
                i += SetScore.FRESH_EVERY
            }
            return kept.map { (c, s) ->
                Cue(c.track, c.energy?.let { e -> (1 + e * 9).roundToInt().coerceIn(1, 10) } ?: 6,
                    SetScore.why(s, moodLabel(c)))
            }
        }

        // The ladder. A short answer is never the honest one, so the pool widens in the order that costs the least:
        // first the audio requirement (a playlist that names the mood is real evidence), then the seven-day repeat
        // window (a song he heard on Monday can come back), and last the kind itself, which widens to the language.
        // Every stage still takes the widest honest evidence it can, so a playlist song is never dropped because a
        // narrower build happened to reach the floor on its own.
        val steps = listOf(
            Step(repeatDays = SetScore.REPEAT_DAYS, kinds = kinds, note = ""),
            Step(repeatDays = 1.0, kinds = kinds,
                note = "Widened the repeat window: songs you heard earlier this week are back in."),
            Step(repeatDays = 0.0, kinds = kinds,
                note = "Widened the repeat window: nothing is held back for having been played before."),
            Step(repeatDays = 0.0, kinds = emptySet(),
                note = "Widened to the whole language: the kind playlists were too thin to fill a set."),
        )
        var best = emptyList<Cue>()
        var bestCandidates = prepare(kinds)
        for ((index, step) in steps.withIndex()) {
            val candidates = if (step.kinds === kinds) bestCandidates else prepare(step.kinds).also { bestCandidates = it }
            val strict = build(candidates, 3, step.repeatDays)
            val wide = build(candidates, 2, step.repeatDays)
            val played2 = wide.size > strict.size
            val cues = if (played2) wide else strict
            val note = if (played2) {
                (listOf("Some songs are matched by a playlist, not by measured audio.") + step.note)
                    .filter { it.isNotBlank() }.joinToString(" ")
            } else step.note
            if (cues.size > best.size) best = cues
            if (cues.size >= floor) return Result(cues, if (played2) 2 else 3, note, index)
        }
        // Nothing reached the floor. Say what is short rather than hand over a stub.
        val strict = build(bestCandidates, 3, SetScore.REPEAT_DAYS).size
        return Result(emptyList(), 0, shortfall(bestCandidates, moment, kinds, membership, strict, best.size, floor), steps.size)
    }

    private data class Step(val repeatDays: Double, val kinds: Set<String>, val note: String)

    /**
     * The sentence for a set that cannot be built. It goes on screen, in front of the person who asked, so it names
     * what is missing, what Wavy does have, and the one change that would fill the set.
     */
    private fun shortfall(
        candidates: List<Candidate>, moment: String, kinds: Set<String>,
        membership: Map<Pair<String, String>, Set<String>>, strict: Int, relaxed: Int, floor: Int,
    ): String {
        if (candidates.isEmpty()) return "Wavy has no proven songs in this language yet, so this set cannot be built."
        val lang = candidates.map { it.language }.distinct().joinToString(" and ") { label(it) }
        val asked = (candidates.flatMap { it.styles } + listOfNotNull(moment.takeIf { it.isNotBlank() })).distinct()
        val counts = asked.map { kind -> kind to candidates.count { c -> c.listed.contains(kind) } }
        val missing = counts.filter { it.second == 0 }.map { it.first }
        val best = counts.maxByOrNull { it.second }
        val opening = if (missing.isNotEmpty())
            "No " + lang + " song on a " + missing.joinToString(" or ") { label(it).lowercase() } + " playlist is in Wavy's proven list yet."
        else "Only " + candidates.size + " " + lang + " songs fit this."
        val middle = " Wavy knows " + candidates.size + " proven " + lang + " songs" +
            (if (best != null && best.second > 0) ", and " + best.second + " of them are on a " + label(best.first).lowercase() + " playlist" else "") + "."
        val close = " A set needs at least " + floor + " songs. Try " + (if (missing.isNotEmpty())
            "leaving " + label(missing.first()) + " out, or adding another language."
        else "another mood, or adding another language.")
        return opening + middle + close
    }

    private fun label(kind: String): String = when (kind) {
        "hip-hop" -> "Hip-Hop"
        "gym / workout" -> "Gym / Workout"
        "international" -> "English"
        else -> kind.replaceFirstChar { it.uppercase() }
    }
}
