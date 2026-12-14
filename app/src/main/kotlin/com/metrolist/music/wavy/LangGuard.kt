// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * Strict "only my selected languages" filter for Home and recommendations.
 * Honest limit: there is no language field on a song, so this guesses from the script of the title/artist
 * (Tamil, Telugu, Kannada, Malayalam, Gurmukhi...), a list of well known artists and typical title words.
 * A song with a plain Latin title and an unknown artist cannot be told apart and is kept.
 */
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
    @Volatile private var allowed: Set<String>? = null
    @Volatile private var forUid: String? = null

    @Volatile private var keyed: String? = null
    private fun allow(): Set<String>? {
        val u = Api.uid ?: return null
        val feedSel = S.s("feed_langs", "")
        val saved = S.s("my_langs_$u")
        val histN = try { Recent.list.size } catch (e: Exception) { 0 }
        val key = u + "|" + feedSel + "|" + saved + "|" + histN
        if (keyed == key) return allowed
        // Both keys are written together now, so either can be read; the picker's list is read first because a stale
        // tab value used to override a fresh pick and quietly bring other languages back.
        val raw = if (saved.isNotBlank()) saved else feedSel
        var l = raw.split(",").map { canonical(it) }.filter { it.isNotBlank() }.toSet()
        // Nothing was ever picked: guess the languages from what the person actually plays, so recommendations stay same-language anyway.
        if (l.isEmpty()) l = derivedLangs().ifEmpty { localeLangs() }
        keyed = key; allowed = if (l.isEmpty()) null else if ("south" in l) l + south else l
        return allowed
    }
    /**
     * Nothing picked and nothing played yet (a fresh install): the phone's own language decides, so an Indian phone
     * opens on Hindi charts instead of global English ones. As soon as there is real history, the guess above wins.
     */
    fun localeLangs(loc: java.util.Locale = java.util.Locale.getDefault()): Set<String> {
        val l = when (loc.language.lowercase()) {
            "hi" -> "hindi"; "pa" -> "punjabi"; "ta" -> "tamil"; "te" -> "telugu"; "kn" -> "kannada"
            "ml" -> "malayalam"; "bn" -> "bengali"; "gu" -> "gujarati"; "mr" -> "marathi"
            else -> null
        }
        if (l != null) return setOf(l)
        if (loc.country.equals("IN", true)) return setOf("hindi")
        return emptySet()
    }

    /** Languages guessed from recent plays. Needs enough history before it trusts the guess; a one-off song never changes it. */
    private fun derivedLangs(): Set<String> {
        val hist = try { Recent.load(); Recent.list } catch (e: Exception) { emptyList() }
        // a few plays are enough to see which language someone listens to; waiting for a big history left a new listener
        // with English artists on Home while everything else was Hindi (Ayush, Dec 12)
        if (hist.size < 4) return emptySet()
        val counts = HashMap<String, Int>(); var known = 0
        for (t in hist) { val l = textLang(t) ?: continue; known++; counts[l] = (counts[l] ?: 0) + 1 }
        if (known < 3) return emptySet()
        return counts.filter { it.value >= 2 && it.value * 2 >= known }.keys.sortedByDescending { counts[it] }.take(3).toSet()
    }
    fun selected(): List<String> = allow()?.let { a -> if ("south" in a) a.filter { it !in south } else a.toList() }.orEmpty().toList()
    /** Call after the saved language list changes. */
    fun reset() { keyed = null }

    fun lang(t: Track): String? = chartLang[t.id] ?: textLang(t)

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
        if (!ok(t)) return false
        if (language == null) return true
        val found = lang(t) ?: return true
        return found == canonical(language) || (language == "south" && found in south)
    }
    /** The language a recommendation seed speaks: detected from its text, else the listener's one selected language, so
     *  radio/autoplay seeded by a song we cannot read still stays in his language instead of dropping the constraint
     *  entirely (Ayush Dec 4: bad suggestions). No guess when he listens in several languages. */
    fun seedLanguage(t: Track): String? = lang(t) ?: selected().singleOrNull()
    private val junk = Regex("(?i)\\b(mashup|teaser|trailer|audio launch|jukebox|full album|status video|whatsapp status|reaction|making of|behind the scenes|promo|nightcore|bass boosted|8d audio|slowed|reverb|sped up|karaoke|cover version|lyrical video mashup|dialogue|ringtone|bgm|shorts?)\\b")
    fun quality(t: Track): Boolean = !junk.containsMatchIn(t.title) && (t.dur <= 0 || (t.dur in 75..600))
    fun ok(t: Track): Boolean { if (!quality(t)) return false; return lang_ok(t) }
    private fun lang_ok(t: Track): Boolean { val a = allow() ?: return true; val l = lang(t) ?: return true; return l in a }
    fun filter(l: List<Track>): List<Track> = l.filter { ok(it) }
    /**
     * Strict, for the set: only the chosen languages, and a song whose language cannot be read is left out instead of
     * being guessed in. A small set in the right language beats a full one with another language in it (Ayush, 14 Dec:
     * "jo select kare bas wahi").
     */
    fun strictFilter(l: List<Track>, allowed: Collection<String>): List<Track> {
        val a = allowed.map { canonical(it) }.toSet()
        if (a.isEmpty()) return l
        return l.filter { t -> quality(t) && lang(t)?.let { it in a || ("south" in a && it in south) } == true }
    }
    /** Never reinsert known wrong-language songs when a recommendation source is empty. */
    fun filterKeep(l: List<Track>): List<Track> = filter(l)
}
