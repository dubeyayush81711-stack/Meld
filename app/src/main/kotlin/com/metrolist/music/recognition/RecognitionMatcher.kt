package com.wavy.music.recognition

/**
 * Token-aware matching between a recognised track and a catalogue search result.
 *
 * Rules follow the matching used upstream (the fork this app is built on), including the
 * collaboration-artist, title-annotation and "Artist - Topic" handling that upstream only has
 * in an unmerged pull request, which our fork never received.
 *
 * Kept free of Android and network imports so the rules can be unit tested on the JVM.
 */

internal data class RecognitionTarget(
    val title: String,
    val artist: String,
)

internal data class RecognitionCandidate(
    val id: String,
    val title: String,
    val artists: List<String>,
)

internal object RecognitionMatcher {
    /**
     * Highest scoring candidate, or null when nothing matches. Candidates that score 0 are
     * never returned: no match is better than a different song.
     */
    fun bestMatch(
        target: RecognitionTarget,
        candidates: List<RecognitionCandidate>,
    ): RecognitionCandidate? =
        candidates
            .mapNotNull { candidate ->
                val score = score(target, candidate)
                if (score > 0) candidate to score else null
            }.maxByOrNull { it.second }
            ?.first

    /**
     * 0 when the candidate is not the same recording. Otherwise a title score (60..100) plus an
     * artist score (70..100); higher is a better match.
     */
    fun score(
        target: RecognitionTarget,
        candidate: RecognitionCandidate,
    ): Int {
        val targetTitle = target.title.normalizedAlnum()
        val targetTitleClean = target.title.stripTitleAnnotations().normalizedAlnum()
        val targetMainArtists = target.artist.splitArtists()
        val targetFeaturedArtists = target.title.extractFeaturedArtists()
        val targetArtists = (targetMainArtists + targetFeaturedArtists).distinct()
        val targetMainArtistNormalized = target.artist.normalizedAlnum()
        if (targetTitle.isEmpty() || targetMainArtists.isEmpty()) return 0

        val candidateTitleRaw = candidate.title
        val splitVideoTitle = candidateTitleRaw.splitVideoTitle()
        val videoArtistPart = splitVideoTitle?.first?.splitArtists().orEmpty()
        val hasConfirmedVideoArtistPrefix =
            videoArtistPart.isNotEmpty() && targetMainArtists.all { it in videoArtistPart }

        val targetVersion = target.title.extractVersionMarker()
        val candidateVersionSource =
            if (hasConfirmedVideoArtistPrefix && splitVideoTitle?.second != null) {
                splitVideoTitle.second
            } else {
                candidateTitleRaw
            }
        val candidateVersion = candidateVersionSource.extractVersionMarker()
        if (targetVersion != null && candidateVersion != null && targetVersion != candidateVersion) return 0

        val candidateTitle = candidateTitleRaw.normalizedAlnum()
        val candidateTitleClean = candidateTitleRaw.stripTitleAnnotations().normalizedAlnum()

        // Also support "Artist - Title" video titles, which is how catalogue videos are named.
        val videoTitlePart = splitVideoTitle?.second?.normalizedAlnum().orEmpty()
        val videoTitlePartClean = splitVideoTitle?.second?.stripTitleAnnotations()?.normalizedAlnum().orEmpty()

        val titleScore =
            when {
                candidateTitle == targetTitle -> 100
                candidateTitleClean.isNotEmpty() && candidateTitleClean == targetTitleClean -> 80
                hasConfirmedVideoArtistPrefix && videoTitlePart.isNotEmpty() && videoTitlePart == targetTitle -> 70
                hasConfirmedVideoArtistPrefix && videoTitlePartClean.isNotEmpty() && videoTitlePartClean == targetTitleClean -> 60
                else -> 0
            }
        if (titleScore == 0) return 0

        val candidateTitleFeaturedArtists = candidateTitleRaw.extractFeaturedArtists()
        val candidatePerArtistNormalized =
            candidate.artists.map { it.removeSuffixIgnoreCase(" - Topic").normalizedAlnum() }.filter { it.isNotEmpty() }
        val candidateMetadataArtists =
            candidate.artists.flatMap { it.removeSuffixIgnoreCase(" - Topic").splitArtists() }.distinct()
        val candidateArtists = (candidateMetadataArtists + candidateTitleFeaturedArtists).distinct()
        val candidateArtistsJoined = candidateMetadataArtists.joinToString("")
        val targetArtistsJoined = targetArtists.joinToString("")

        val artistScore =
            when {
                candidateArtistsJoined.isNotEmpty() && candidateArtistsJoined == targetArtistsJoined -> 100
                targetMainArtistNormalized in candidatePerArtistNormalized &&
                    targetFeaturedArtists.all { it in candidateArtists } -> 100
                targetArtists.all { it in candidateArtists } -> 85
                hasConfirmedVideoArtistPrefix &&
                    targetArtists.all { it in videoArtistPart || it in candidateTitleFeaturedArtists } -> 70
                else -> 0
            }
        if (artistScore == 0) return 0

        return titleScore + artistScore
    }
}

private val ARTIST_SEPARATOR_REGEX =
    Regex(
        """\s*(?:,|&|/|\+|;|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\bx\b|\band\b)\s*""",
        RegexOption.IGNORE_CASE,
    )

private val TITLE_ANNOTATION_REGEX =
    Regex(
        """\s*[\(\[]\s*(?:(?![^)\]]*\b(?:live|remix|acoustic|instrumental|karaoke|cover|demo|sped\s+up|slowed)\b)(?:(?:official|lyrics?|lyric\s+video|audio|video|music\s+video|remaster(?:ed)?)\b|prod\b\.?)|(?:featuring\b|(?:feat|ft)\b\.?))(?:[^)\]]*?)[\)\]]""",
        RegexOption.IGNORE_CASE,
    )

private val VERSION_MARKER_REGEX = Regex("""\b(clean|explicit)\b""", RegexOption.IGNORE_CASE)

private val FEATURED_ARTIST_REGEX =
    Regex(
        """[\(\[]\s*(?:feat\.?|ft\.?|featuring)\s+([^)\]]+)[\)\]]""",
        RegexOption.IGNORE_CASE,
    )

private val VIDEO_TITLE_SEPARATOR_REGEX = Regex("""\s+[-–—]\s+""")

private fun String.extractVersionMarker(): String? =
    VERSION_MARKER_REGEX.find(this)?.groupValues?.get(1)?.lowercase()

private fun String.extractFeaturedArtists(): List<String> =
    FEATURED_ARTIST_REGEX
        .findAll(this)
        .flatMap { it.groupValues[1].splitArtists() }
        .toList()

private fun String.normalizedAlnum(): String = lowercase().filter { it.isLetterOrDigit() }

private fun String.splitArtists(): List<String> {
    val parts =
        split(ARTIST_SEPARATOR_REGEX)
            .map { it.normalizedAlnum() }
            .filter { it.isNotEmpty() }
    return parts.ifEmpty {
        listOf(normalizedAlnum()).filter { it.isNotEmpty() }
    }
}

private fun String.stripTitleAnnotations(): String = replace(TITLE_ANNOTATION_REGEX, "").trim()

private fun String.splitVideoTitle(): Pair<String, String>? {
    val parts = split(VIDEO_TITLE_SEPARATOR_REGEX, limit = 2)
    return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
        parts[0] to parts[1]
    } else {
        null
    }
}

private fun String.removeSuffixIgnoreCase(suffix: String): String =
    if (endsWith(suffix, ignoreCase = true)) dropLast(suffix.length).trimEnd() else this
