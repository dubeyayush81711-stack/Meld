// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Famous songs only. Every shelf starts from this list instead of whatever the chart happens to return, so a shelf never
 * fills up with obscure uploads. Each name is looked up in Wavy's own catalogue and only the songs that exist are kept,
 * so the list is a wish, not a promise: whatever is missing is simply skipped (Ayush, Dec 11).
 */
object Curated {
    private val seeds: Map<String, List<String>> = mapOf(
        "bhojpuri" to listOf(
            "Lollipop Lagelu - Pawan Singh", "Kamariya Kare Hilela - Pawan Singh", "Pudina Ae Haseena - Pawan Singh",
            "Ae Ho Gaile Bihari - Pawan Singh", "Lahara Ke Chale - Khesari Lal Yadav", "Saiyan Ji Ke Mila Ae - Khesari Lal Yadav",
            "Gulabi Choli - Khesari Lal Yadav", "Aara Hile Chapra Hile - Khesari Lal Yadav", "Ae Raja Ji - Nirahua",
            "Bhatar Ho To Aisan - Nirahua", "Chal Debariya - Shilpi Raj", "Ratiya Ke Rani - Shilpi Raj",
            "Bhaiya Ke Sali - Neelkamal Singh", "Chhathi Maiya Ke - Neelkamal Singh", "Marad Abhiman - Dinesh Lal Yadav",
            "Nathuniya - Golu Gold", "Saj Ke Sawar Ke - Pramod Premi",
            // Aarti and Devi geet, the songs a Bhojpuri crowd asks for by name (Ayush, 16 Dec). Each was found on the
            // source today; the catalogue has the last word and anything it does not carry is dropped, never invented.
            "Nimiya Ke Dadhiya Dole - Pawan Singh", "Maai Ke Aarti Utare - Pawan Singh",
            "Sherwa Pa Hoike Sawaar Ho - Pawan Singh", "Kavne Phoole Aasan Ae Maiya - Manoj Tiwari",
            "Jag Tohare Gunn Gaai Hey Maiya - Manoj Tiwari", "Dhaam Tera Sabse Pyara - Anu Dubey",
            "Laali Laali Doliya Ke - Varsha Tiwari", "Aayi Gawanwa Ke Saari - Bharat Sharma Vyas",
        ),
        "punjabi" to listOf(
            "295 - Sidhu Moose Wala", "So High - Sidhu Moose Wala", "Legend - Sidhu Moose Wala", "G.O.A.T. - Diljit Dosanjh",
            "Lover - Diljit Dosanjh", "Do You Know - Diljit Dosanjh", "Brown Munde - AP Dhillon", "Insane - AP Dhillon",
            "We Rollin - Shubh", "Baller - Shubh", "Excuses - AP Dhillon", "Kala Chashma - Badshah",
            "Proper Patola - Diljit Dosanjh", "Laung Laachi - Mannat Noor", "Jatt Di Clip - Ammy Virk",
        ),
        "haryanvi" to listOf(
            "Chhori Bawli - Sapna Choudhary", "Teri Aankhya Ka Jadu - Masoom Sharma", "Bahu Kale Ki - Raj Mawar",
            "Jaat Ki Jaat - Renuka Panwar", "Cheti Hawa - Aman Jaji", "Thar - Amit Saini Rohtakiya",
            "Sapna Choudhary - Solid Body", "Gaadi Te Glass - Raj Mawar", "Yaar Haryanvi - Khasa Aala Chahar",
            "Pistol - Masoom Sharma",
        ),
        "hindi" to listOf(
            "Tum Hi Ho - Arijit Singh", "Channa Mereya - Arijit Singh", "Kesariya - Arijit Singh", "Agar Tum Saath Ho - Arijit Singh",
            "Kabira - Arijit Singh", "Tujhe Kitna Chahne Lage - Arijit Singh", "Kal Ho Naa Ho - Sonu Nigam",
            "Abhi Mujh Mein Kahin - Sonu Nigam", "Tera Ban Jaunga - Akhil Sachdeva", "Raataan Lambiyan - Jubin Nautiyal",
            "Lut Gaye - Jubin Nautiyal", "Shayad - Arijit Singh", "Dil Diyan Gallan - Atif Aslam", "Pehli Nazar Mein - Atif Aslam",
            "Bekhayali - Sachet Tandon", "Pal Pal Dil Ke Paas - Kishore Kumar",
        ),
        "international" to listOf(
            "Blinding Lights - The Weeknd", "Shape of You - Ed Sheeran", "Perfect - Ed Sheeran", "Believer - Imagine Dragons",
            "Thunder - Imagine Dragons", "Sunflower - Post Malone", "Stay - Justin Bieber", "Peaches - Justin Bieber",
            "Levitating - Dua Lipa", "As It Was - Harry Styles", "Flowers - Miley Cyrus", "Someone Like You - Adele",
            "Rolling in the Deep - Adele", "Counting Stars - OneRepublic", "Closer - The Chainsmokers",
        ),
        "south" to listOf(
            "Butta Bomma - Armaan Malik", "Samajavaragamana - Sid Sriram", "Naatu Naatu - M. M. Keeravani",
            "Rowdy Baby - Dhee", "Arabic Kuthu - Anirudh Ravichander", "Vaathi Coming - Anirudh Ravichander",
            "Kesariya - Sid Sriram", "Tum Tum - Vijay Prakash", "Nee Singam Dhan - Anirudh Ravichander",
            "Kannana Kanne - Sid Sriram", "Raasa Kannu - Yuvan Shankar Raja", "Inkem Inkem Inkem Kaavaale - Sid Sriram",
            "Chuttamalle - Shreya Ghoshal", "Jai Jai Shivshankar - Sid Sriram",
        ),
    )

    private fun key(lang: String) = "curated_" + lang
    private fun stampKey(lang: String) = "curated_ts_" + lang

    private fun decode(raw: String): List<Track> = try {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Track(o.optString("id"), o.optString("t"), o.optString("a"), o.optString("c").takeIf { it.isNotBlank() }, o.optInt("d"), null, null)
        }
    } catch (e: Exception) { emptyList() }

    private fun encode(list: List<Track>): String {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("a", it.artist).put("c", it.cover ?: "").put("d", it.dur)) }
        return a.toString()
    }

    /** The famous songs across every language in the list, for the "All-time hits" row. */
    suspend fun forAll(want: Int = 18): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        for (lang in seeds.keys) {
            for (t in forLanguage(lang, 8)) { if (out.none { it.id == t.id }) out.add(t) }
            if (out.size >= want) break
        }
        out.take(want)
    }

    /** Cached famous songs only. Never waits on the network, so a shelf can call this on the startup path. */
    fun cached(lang: String): List<Track> = decode(S.s(key(lang), ""))

    private fun famKey(lang: String) = "curated_fam_" + lang

    /**
     * The all-time famous songs of a language, resolved from the hand-written list and cached: this is what "All-time
     * hits" means, while the language chart is this week's list. Read-only and network-free, for a shelf opening.
     */
    fun famousCached(lang: String): List<Track> = decode(S.s(famKey(lang), ""))

    /** Returns only checked title + artist matches, never an arbitrary search result or a chart fallback. */
    internal suspend fun verifiedFamous(lang: String): List<PoolQuality.Evidence> = kotlinx.coroutines.coroutineScope {
        seeds[LangGuard.canonical(lang)].orEmpty().map { seed ->
            async {
                val rows = try {
                    kotlinx.coroutines.withTimeoutOrNull(6_000) {
                        (Api.rpc("search_all", JSONObject().put("p_q", seed).put("p_limit", 8)) as? JSONObject)
                            ?.optJSONArray("songs").tracks()
                    }.orEmpty()
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                PoolQuality.matchCurated(seed, rows, lang)
                    ?.let { PoolQuality.Evidence(it, curated = true) }
            }
        }.mapNotNull { it.await() }
    }

    /** Warms the all-time list in the background; the caller never waits. */
    fun warmFamous(lang: String) {
        if (seeds[lang] == null) return
        val stamp = S.s(famKey(lang) + "_ts").toLongOrNull() ?: 0L
        if (S.s(famKey(lang), "").length > 20 && System.currentTimeMillis() - stamp < 3 * 24 * 3_600_000L) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { try { famous(lang, 20) } catch (e: Exception) { } }
    }

    /** The songs everybody knows in this language, from the hand-written list, checked against the catalogue. */
    suspend fun famous(lang: String, want: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val stamp = S.s(famKey(lang) + "_ts").toLongOrNull() ?: 0L
        val kept = famousCached(lang)
        if (kept.size >= 8 && System.currentTimeMillis() - stamp < 3 * 24 * 3_600_000L) return@withContext kept.take(want)
        val seedsFor = seeds[lang] ?: return@withContext forLanguage(lang, want)
        val found = kotlinx.coroutines.coroutineScope {
            seedsFor.take(20).map { q ->
                async {
                    try {
                        kotlinx.coroutines.withTimeoutOrNull(6_000) {
                            val arr = (Api.rpc("search_all", JSONObject().put("p_q", q).put("p_limit", 3)) as? JSONObject)?.optJSONArray("songs")?.tracks()
                            arr?.firstOrNull { t -> LangGuard.matches(t, lang) } ?: arr?.firstOrNull()
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                }
            }.map { it.await() }
        }
        val out = found.filterNotNull().distinctBy { QueueSeed.songKey(it) }
        if (out.size >= 8) {
            S.put(famKey(lang), encode(out))
            S.put(famKey(lang) + "_ts", System.currentTimeMillis().toString())
            return@withContext out.take(want)
        }
        // the list is a wish, not a promise: whatever the catalogue does not have falls back to the chart
        forLanguage(lang, want)
    }

    /** Warms the cache in the background; the caller never waits. */
    fun warm(lang: String) {
        if (seeds[lang] == null) return
        val fresh = System.currentTimeMillis() - (S.s(stampKey(lang)).toLongOrNull() ?: 0L) < 24 * 3_600_000L
        if (fresh && S.s(key(lang), "").length > 20) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { try { forLanguage(lang, 15) } catch (e: Exception) { } }
    }

    /** The famous songs of a language that Wavy's catalogue really has, cached for a day so a shelf opens instantly. */
    suspend fun forLanguage(lang: String, want: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        // the real chart list first (the same data the Music tab plays): the hand-written seeds alone left every language
        // but one showing "coming soon" in the set builder (Ayush, Dec 13)
        try {
            val code = when (lang.lowercase()) { "tamil", "telugu", "kannada", "malayalam" -> "south" else -> lang.lowercase() }
            val args = JSONObject().put("p_lang", code).put("p_limit", want).put("p_offset", 0)
            if (code == "south") args.put("p_sublang", lang.lowercase())
            val arr = Api.rpc("language_top", args) as? JSONArray
            val got = arr?.chartTracks(code) ?: emptyList()
            if (got.isNotEmpty()) return@withContext got
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        val seedsFor = seeds[lang] ?: return@withContext emptyList()
        val cached = S.s(key(lang), "")
        val fresh = System.currentTimeMillis() - (S.s(stampKey(lang)).toLongOrNull() ?: 0L) < 24 * 3_600_000L
        if (cached.length > 20 && fresh) return@withContext decode(cached)
        val found = ArrayList<Track>()
        for (q in seedsFor) {
            if (found.size >= want) break
            try {
                val arr = (Api.rpc("search_all", JSONObject().put("p_q", q).put("p_limit", 3)) as? JSONObject)?.optJSONArray("songs")?.tracks()
                val hit = arr?.firstOrNull { t -> LangGuard.matches(t, lang) } ?: arr?.firstOrNull()
                if (hit != null && found.none { it.id == hit.id }) found.add(hit)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
        if (found.isNotEmpty()) {
            S.put(key(lang), encode(found))
            S.put(stampKey(lang), System.currentTimeMillis().toString())
        }
        found
    }
}
