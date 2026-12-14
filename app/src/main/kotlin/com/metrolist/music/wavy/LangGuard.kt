// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/** Track language hints are for display; eligibility requires positive evidence from the title. */
object LangGuard {
    private val scripts = listOf(
        "tamil" to Regex("[\\u0B80-\\u0BFF]"), "telugu" to Regex("[\\u0C00-\\u0C7F]"), "kannada" to Regex("[\\u0C80-\\u0CFF]"),
        "malayalam" to Regex("[\\u0D00-\\u0D7F]"), "punjabi" to Regex("[\\u0A00-\\u0A7F]"), "bengali" to Regex("[\\u0980-\\u09FF]"), "gujarati" to Regex("[\\u0A80-\\u0AFF]"))
    private fun rx(s: String) = Regex("(?i)(?<![a-z])(" + s + ")(?![a-z])")
    private val words = listOf(
        "telugu" to rx("telugu|naa|nuvve|nuvvu|nenu|pellam|ninne|ammayi|abbayi|chinnadi|vennela|premante|sid sriram|devi sri prasad|thaman s?|adithya rk|anurag kulkarni|ram miriyala|mangli|sai abhyankkar"),
        "tamil" to rx("tamil|kadhal|kaadhal|vaathi|thalaiva|thalapathy|anirudh(?: ravichander)?|yuvan shankar raja|harris jayaraj|g\\.? ?v\\.? prakash|dhee|sean roldan|santhosh narayanan"),
        "kannada" to rx("kannada|sanjith hegde|vijay prakash"),
        "malayalam" to rx("malayalam|vineeth sreenivasan|sushin shyam"),
        "punjabi" to rx("punjabi|jatt|jatti|bhangra|karan aujla|ap dhillon|diljit dosanjh|sidhu moose ?wala|shubh|avvy sra|jasmine sandlas|gurnam bhullar|ammy virk|sharry mann|babbu maan|jazzy b|gippy grewal|b praak|harrdy sandhu|navaan sandhu|sunanda sharma|ninja|tegi pannu|satinder sartaaj|sartaaj|goldie sohel|mxrci"),
        "haryanvi" to rx("haryanvi|harjeet deewana|khushi baliyan|ashu twinkle|gulshan music|dhanda nyoliwala|bintu pabra|manish sonipat aala|mitta ror|swara verma|vikram sarkar|vijay varma|sumit goswami|gulzaar chhaniwala|sandeep surila|amit saini rohtakiya|khasa aala chahar|ndee kundu|raj mawar|aman jaji|manisha sharma|renuka panwar|masoom sharma|sapna choudhary|ajay hooda|diler kharkiya|ruchika jangid|pranjal dahiya"),
        "bhojpuri" to rx("bhojpuri|pawan singh|khesari lal|neelkamal singh|dinesh lal yadav|golu gold|shilpi raj|samar singh|ritesh pandey|pramod premi|raushan rohi|khushi kakkar|ankush raja|srishti bharti|priyanshu singh"),
        // Rajasthani shares Devanagari with Hindi, so only its own singers and its own words can tell it apart. Without
        // this, a Rajasthani song is either unreadable (kept everywhere) or read as Hindi (Ayush, 14 Dec: Rajasthani is
        // one of the languages that came up short)
        "rajasthani" to rx("rajasthani|marwadi|mame khan|kutle khan|kalbeliya|ghoomar|padharo mhare|kesariya balam|nimbuda|chirmi|mangniyar|manganiyar|dhola maru|terah taali|gorbandh|chokhi dhani|langa"),
        "marathi" to rx("marathi|ajay-atul|ajay atul"))
    private val english = rx("ed sheeran|taylor swift|the weeknd|dua lipa|sabrina carpenter|ariana grande|billie eilish|bruno mars|lady gaga|miley cyrus|harry styles|justin bieber|selena gomez|post malone|olivia rodrigo|coldplay|imagine dragons|benson boone|tate mcrae|gracie abrams|chappell roan")
    private val hindi = rx("arijit singh|shreya ghoshal|jubin nautiyal|vishal mishra|sachet tandon|sachin.jigar|pritam|amit trivedi|atif aslam|sonu nigam|udit narayan|kumar sanu|alka yagnik")
    fun canonical(l: String) = when (val k = l.trim().lowercase()) { "english", "international" -> "international"; else -> k }
    private val chartLang = java.util.concurrent.ConcurrentHashMap<String, String>()
    /**
     * A chart says which list a song came from, but the Hindi chart also carries Punjabi and English hits (seen in the real data:
     * Avvy Sra and Karan Aujla in "Hindi"). When the text clearly names another language, that language wins, so a Hindi-only listener does not get them.
     */
    fun rememberChart(lang: String, tracks: List<Track>) {
        val cl = canonical(lang)
        tracks.forEach { t ->
            val det = textLang(t)
            chartLang[t.id] = when {
                cl == "hindi" && det in setOf("punjabi", "haryanvi", "bhojpuri", "international") -> det!!
                cl in setOf("punjabi", "haryanvi", "bhojpuri") && det == "international" -> det
                else -> cl
            }
        }
    }
    private val south = setOf("tamil", "telugu", "kannada", "malayalam")
    private val explicitRegional = setOf("hindi", "punjabi", "bhojpuri", "haryanvi", "rajasthani", "marathi", "tamil", "telugu", "kannada", "malayalam", "bengali", "gujarati", "korean", "japanese", "spanish")
    private val devanagari = setOf("hindi", "bhojpuri", "haryanvi", "rajasthani", "marathi")
    private val devTitle = Regex("[\\p{InDevanagari}&&\\p{L}]")
    private val latin = Regex("[A-Za-z\\u00C0-\\u024F\\u1E00-\\u1EFF]")
    private val korean = Regex("[\\p{InHangulSyllables}&&\\p{L}]")
    private val japanese = Regex("[\\p{InHiragana}\\p{InKatakana}]")
    private val otherLetter = Regex("[\\p{L}&&[^A-Za-z\\u00C0-\\u024F\\u1E00-\\u1EFF]]")
    private val languageTag = Regex("(?i)[(\\[]\\s*(" + (explicitRegional + setOf("english", "international")).joinToString("|") + ")(?:\\s+(?:version|song|audio))?\\s*[)\\]]")
    private val titleMetadata = Regex("\\([^)]*\\)|\\[[^]]*\\]|(?i)\\s+[|–-]\\s+(?:official|lyric|video|audio).*$")
    private val devHints = mapOf(
        "bhojpuri" to Regex("भोजपुरी|लागेलु|लागेलू|बाड़[ूऽे]|हमार|तोहार|हमके|रउआ|होई"),
        "rajasthani" to Regex("राजस्थानी|मारवाड़ी|म्हार[ोीे]|पधारो|घूमर|खम्मा"),
        "haryanvi" to Regex("हरियाणवी|हरयाणवी|घणा|छोरी|छोरा|सै(?:$|\\s)"),
        "marathi" to Regex("मराठी|लावणी|माझ[ेीा]|तुझ[ेीा]|[ळ]"),
    )

    fun selected(): List<String> = LangPick.saved().toList()
    fun reset() = Unit

    fun lang(t: Track): String? = verifiedLanguage(t) ?: chartLang[t.id] ?: textLang(t)

    /** A search query, chart label or singer name alone never makes a regional track eligible. */
    fun verifiedLanguage(t: Track): String? {
        val title = t.title.replace(titleMetadata, " ").trim()
        val tag = languageTag.find(t.title)?.groupValues?.get(1)?.let(::canonical)
        val detected = buildSet {
            scripts.forEach { (lang, script) -> if (title.any { it.isLetter() && script.matches(it.toString()) }) add(lang) }
            if (korean.containsMatchIn(title)) add("korean")
            if (japanese.containsMatchIn(title)) add("japanese")
        }
        if (detected.size > 1 || (detected.isNotEmpty() && devTitle.containsMatchIn(title))) return null
        if ((detected.isNotEmpty() || devTitle.containsMatchIn(title)) && latin.containsMatchIn(title)) return null
        val native = detected.singleOrNull()
        if (native != null) return native.takeIf { tag == null || tag == it }
        if (devTitle.containsMatchIn(title)) {
            if (tag != null && tag !in devanagari) return null
            val hints = devHints.filterValues { it.containsMatchIn(title) }.keys
            if (hints.size > 1) return null
            val hint = hints.singleOrNull()
            if (tag != null) return tag.takeIf { hint == null || hint == it }
            // Devanagari is shared. Require a regional title marker, or a native title plus a known artist.
            if (hint != null) return hint
            return textLang(t)?.takeIf { it in devanagari }
        }
        // Latin-only titles do not qualify for regional pools, even if an artist or chart suggests a match.
        if (!latin.containsMatchIn(title) || otherLetter.containsMatchIn(title)) return null
        if (tag == "spanish") return tag
        if (tag == "international" || (tag == null && english.containsMatchIn(t.artist))) return "international"
        return null
    }

    fun allowsLanguage(found: String?, selection: Collection<String>): Boolean {
        if (found == null) return false
        // Selection values are canonical at the storage boundary; explicit picks override the mixed option.
        val chosen = selection.map(::canonical).filterNot { it == "any" || it.isBlank() }.toSet()
        if (chosen.isEmpty()) return selection.any { canonical(it) == "any" } && found !in setOf("international", "spanish")
        return found in chosen || ("south" in chosen && found in south)
    }

    fun eligible(t: Track, selection: Collection<String>): Boolean = quality(t) && allowsLanguage(verifiedLanguage(t), selection)

    /** The language guessed from the title and artist alone. */
    fun textLang(t: Track): String? {
        val txt = t.title + " " + t.artist
        // Explicit language labels outrank a shared playback singer or composer.
        listOf("tamil", "telugu", "kannada", "malayalam", "bhojpuri", "haryanvi", "punjabi").firstOrNull {
            Regex("(?i)(?<![a-z])" + it + "(?![a-z])").containsMatchIn(t.title)
        }?.let { return it }
        scripts.firstOrNull { it.second.containsMatchIn(txt) }?.let { return it.first }
        words.firstOrNull { it.second.containsMatchIn(txt) }?.let { return it.first }
        if (english.containsMatchIn(t.artist)) return "international"
        if (hindi.containsMatchIn(t.artist)) return "hindi"
        return null
    }
    fun matches(t: Track, language: String?): Boolean {
        val found = verifiedLanguage(t)
        return quality(t) && allowsLanguage(found, selected()) &&
            (language == null || allowsLanguage(found, listOf(language)))
    }

    fun seedLanguage(t: Track): String? = verifiedLanguage(t)?.takeIf { allowsLanguage(it, selected()) }
    private val junk = Regex("(?i)\\b(mashup|teaser|trailer|audio launch|jukebox|full album|status video|whatsapp status|reaction|making of|behind the scenes|promo|nightcore|bass boosted|8d audio|slowed|reverb|sped up|karaoke|cover version|lyrical video mashup|dialogue|ringtone|bgm|shorts?)\\b")
    fun quality(t: Track): Boolean = !junk.containsMatchIn(t.title) && (t.dur <= 0 || (t.dur in 75..600))
    fun ok(t: Track): Boolean = eligible(t, selected())
    fun filter(l: List<Track>): List<Track> = strictFilter(l, selected())
    fun strictFilter(l: List<Track>, allowed: Collection<String>): List<Track> = l.filter { eligible(it, allowed) }
    /** Never reinsert known wrong-language songs when a recommendation source is empty. */
    fun filterKeep(l: List<Track>): List<Track> = filter(l)
}
