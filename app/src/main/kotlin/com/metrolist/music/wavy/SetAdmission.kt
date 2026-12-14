package com.wavy.music.wavy

/** Mood evidence is separate from popularity. No model score, search term or artist-wide mood counts. */
internal object SetAdmission {
    data class Mood(val kinds: Set<String>, val energy: Int)
    data class Cue(val track: Track, val energy: Int, val reason: String)
    private data class Editorial(val title: String, val artist: String, val mood: Mood)

    private fun entry(title: String, artist: String, energy: Int, vararg kinds: String) =
        Editorial(RecCheck.norm(title), artist, Mood(kinds.toSet(), energy))

    // Track-specific editorial tags; the artist is checked so another recording with the same title can't inherit them.
    // Energy is an editorial bucket (1..10), not a waveform/BPM measurement.
    private val editorial = listOf(
        entry("Tum Hi Ho", "Arijit Singh", 3, "romantic"),
        entry("Agar Tum Saath Ho", "Arijit Singh", 3, "romantic", "sad"),
        entry("Channa Mereya", "Arijit Singh", 4, "sad"),
        entry("Kesariya", "Arijit Singh", 5, "romantic"),
        entry("Tera Ban Jaunga", "Akhil Sachdeva", 4, "romantic"),
        entry("Bekhayali", "Sachet Tandon", 5, "sad"),
        entry("Pehli Nazar Mein", "Atif Aslam", 5, "romantic"),
        entry("Tamma Tamma", "Bappi Lahiri", 8, "dance", "party"),
        entry("Kala Chashma", "Badshah", 9, "dance", "party", "wedding"),
        entry("Shararat", "Madhubanti Bagchi", 8, "dance", "party"),
        entry("Mehndi Laga Ke Rakhna", "Udit Narayan", 7, "dance", "wedding"),
        entry("Gidha", "R Nait", 8, "dance", "party"),
        entry("Brown Munde", "AP Dhillon", 7, "hip-hop", "party"),
        entry("We Rollin", "Shubh", 7, "hip-hop", "party"),
        entry("Proper Patola", "Diljit Dosanjh", 8, "dance", "party"),
        entry("Nach Nagin Jaisan", "Raushan Rohi", 9, "dance", "party"),
        entry("Lollypop Lageli", "Pawan Singh", 8, "dance", "party"),
        entry("Nach Bindani Dj Pe", "Renuka Panwar", 9, "dance", "party", "wedding"),
        entry("Levitating", "Dua Lipa", 8, "pop", "dance", "party"),
        entry("Blinding Lights", "The Weeknd", 9, "pop", "dance", "party"),
        entry("Shape of You", "Ed Sheeran", 7, "pop", "dance", "party"),
        entry("Perfect", "Ed Sheeran", 3, "romantic", "wedding", "pop"),
        entry("A P T", "Bruno Mars", 9, "pop", "dance", "party"),
        entry("Dance The Night", "Dua Lipa", 9, "pop", "dance", "party"),
        entry("Happy", "Pharrell Williams", 8, "pop", "dance", "party"),
        entry("Made You Look", "Meghan Trainor", 7, "pop", "dance", "party"),
    ).groupBy { it.title }

    private fun key(value: String) = value.trim().lowercase().let { if (it == "desi hip-hop") "hip-hop" else it }

    private fun sameCredit(a: String, b: String): Boolean {
        val name = RecCheck.norm(a)
        return name.isNotBlank() && (" " + RecCheck.norm(b) + " ").contains(" $name ")
    }

    fun mood(track: Track): Mood? = editorial[RecCheck.norm(track.title)]
        ?.firstOrNull { sameCredit(it.artist, track.artist) }?.mood

    fun matchesKind(track: Track, kind: String): Boolean = mood(track)?.kinds?.contains(key(kind)) == true

    /** The input is only the already-ranked popularity-proven language pools. Do not re-rank by mood. */
    fun select(input: List<Track>, answer: SetFilter.Answer, kinds: Set<String>, played: Set<String>): List<Cue> {
        val occasion = when (key(answer.occasion)) {
            "" -> emptySet()
            "shaadi", "sangeet" -> setOf("wedding")
            "club night" -> setOf("party", "dance")
            "house party" -> setOf("party")
            "birthday" -> setOf("birthday")
            else -> return emptyList()
        }
        val wanted = kinds.mapNotNull { raw ->
            val part = raw.split('|', limit = 2)
            if (part.size != 2) null else LangGuard.canonical(part[0]) to key(part[1])
        }.groupBy({ it.first }, { it.second })
        val seenIds = played.toMutableSet()
        val seenSongs = hashSetOf<String>()
        val perArtist = hashMapOf<String, Int>()
        return input.mapNotNull { t ->
            if (!LangGuard.eligible(t, answer.languages)) return@mapNotNull null
            if (answer.artists.isNotEmpty() && answer.artists.none { sameCredit(it, t.artist) }) return@mapNotNull null
            val lang = LangGuard.verifiedLanguage(t) ?: return@mapNotNull null
            val kind = wanted[lang].orEmpty() + wanted["any"].orEmpty() +
                (if (lang in setOf("tamil", "telugu", "kannada", "malayalam")) wanted["south"].orEmpty() else emptyList())
            val match = mood(t)
            if ((kind.isNotEmpty() || occasion.isNotEmpty() || answer.night.isNotBlank()) && match == null) return@mapNotNull null
            if (kind.isNotEmpty() && kind.none { it in match?.kinds.orEmpty() }) return@mapNotNull null
            if (occasion.isNotEmpty() && occasion.none { it in match?.kinds.orEmpty() }) return@mapNotNull null
            if (!nightMatches(answer.night, match?.energy)) return@mapNotNull null
            val artist = QueueSeed.artistKey(t.artist)
            val song = QueueSeed.songKey(t)
            if (t.id in seenIds || song in seenSongs || (perArtist[artist] ?: 0) >= 4) return@mapNotNull null
            seenIds.add(t.id); seenSongs.add(song); perArtist[artist] = (perArtist[artist] ?: 0) + 1
            Cue(t, match?.energy ?: 6, if (match != null) "Chart or curated hit · ${match.kinds.joinToString()}" else "Chart or curated hit")
        }
    }

    fun nightMatches(night: String, energy: Int?): Boolean = when (key(night)) {
        "" -> true
        "only bangers", "peak" -> energy != null && energy >= 7
        "warming up" -> energy != null && energy in 4..7
        "winding down" -> energy != null && energy <= 5
        else -> false
    }
}
