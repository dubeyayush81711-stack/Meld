package com.metrolist.music.wavy

import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Real YouTube Music results for a fixed query set, scored before and after our ranking. Runs only when WAVY_SEARCH_EVAL=1 (needs network). */
class SearchEvalTest {
    private data class Q(val kind: String, val q: String, val title: List<String>, val artist: List<String> = emptyList())
    private val set = listOf(
        Q("typo", "arjit singh tum hi ho", listOf("tum hi ho"), listOf("arijit")),
        Q("typo", "kesaria", listOf("kesariya"), listOf("arijit")),
        Q("typo", "shape of yu", listOf("shape of you"), listOf("ed sheeran")),
        Q("typo", "bleinding lights", listOf("blinding lights"), listOf("weeknd")),
        Q("typo", "excuses ap dhilon", listOf("excuses"), listOf("dhillon")),
        Q("typo", "pasuri", listOf("pasoori"), listOf("ali sethi")),
        Q("typo", "channa mereya", listOf("channa mereya"), listOf("arijit")),
        Q("typo", "baarish ban jana", listOf("baarish ban jaana"), listOf("payal")),
        Q("typo", "apna bana lo", listOf("apna bana le"), listOf("arijit")),
        Q("typo", "sidhu moosewala 295", listOf("295"), listOf("sidhu")),
        Q("typo", "diljit dosanjh lover", listOf("lover"), listOf("diljit")),
        Q("typo", "perfet ed sheran", listOf("perfect"), listOf("ed sheeran")),
        Q("hinglish", "tere liye", listOf("tere liye"), listOf()),
        Q("hinglish", "tum hi aana", listOf("tum hi aana"), listOf("jubin")),
        Q("hinglish", "raatan lambiyan", listOf("raataan lambiyan"), listOf("jubin")),
        Q("hinglish", "kahani suno", listOf("kahani suno"), listOf("kaifi")),
        Q("hinglish", "dil diyan gallan", listOf("dil diyan gallan"), listOf("atif")),
        Q("hinglish", "ve kamleya", listOf("ve kamleya"), listOf("arijit")),
        Q("hinglish", "heeriye", listOf("heeriye"), listOf("jasleen", "arijit")),
        Q("hinglish", "maan meri jaan", listOf("maan meri jaan"), listOf("king")),
        Q("artist+song", "arijit singh kesariya", listOf("kesariya"), listOf("arijit")),
        Q("artist+song", "ap dhillon brown munde", listOf("brown munde"), listOf("dhillon")),
        Q("artist+song", "karan aujla softly", listOf("softly"), listOf("karan aujla")),
        Q("artist+song", "the weeknd blinding lights", listOf("blinding lights"), listOf("weeknd")),
        Q("artist+song", "anuv jain husn", listOf("husn"), listOf("anuv")),
        Q("artist+song", "shreya ghoshal deewani mastani", listOf("deewani mastani"), listOf("shreya")),
        Q("artist+song", "sidhu moose wala levels", listOf("levels"), listOf("sidhu")),
        Q("artist+song", "badshah genda phool", listOf("genda phool"), listOf("badshah")),
        Q("artist+song", "king maan meri jaan", listOf("maan meri jaan"), listOf("king")),
        Q("artist+song", "kk tadap tadap", listOf("tadap tadap"), listOf("kk")),
        Q("south", "butta bomma", listOf("butta bomma"), listOf("armaan", "thaman")),
        Q("south", "naatu naatu", listOf("naatu naatu"), listOf("rahul", "kaala")),
        Q("south", "why this kolaveri di", listOf("kolaveri"), listOf("dhanush")),
        Q("south", "arabic kuthu", listOf("arabic kuthu", "halamithi"), listOf("anirudh")),
        Q("south", "srivalli", listOf("srivalli"), listOf("sid sriram")),
        Q("south", "kanave kanave", listOf("kanave kanave"), listOf("anirudh")),
    )
    private fun fold(x: String) = java.text.Normalizer.normalize(x.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    private fun hit(x: SongItem, q: Q) = q.title.any { fold(x.title).contains(it) } && (q.artist.isEmpty() || q.artist.any { a -> fold(x.artists.joinToString { it.name }).contains(a) })

    @Test fun run() {
        assumeTrue(System.getenv("WAVY_SEARCH_EVAL") == "1")
        val out = StringBuilder(); var n = 0
        val tally = HashMap<String, IntArray>()   // engine|kind -> [top1, top3, total]
        fun add(engine: String, kind: String, rank: Int) { val a = tally.getOrPut("$engine|$kind") { IntArray(3) }; a[2]++; if (rank == 0) a[0]++; if (rank in 0..2) a[1]++ }
        runBlocking {
            for (q in set) {
                val res = YouTube.search(q.q, YouTube.SearchFilter.FILTER_SONG)
                if (n == 0 && res.isFailure) out.append("FIRST ERROR: " + res.exceptionOrNull()?.toString()?.take(300) + "\n")
                val items = (res.getOrNull()?.items.orEmpty().filterIsInstance<SongItem>())
                val raw = items
                val ranked = rankTyped(q.q, items).filterIsInstance<SongItem>()
                val smart = rankSmart(q.q, items).filterIsInstance<SongItem>()
                fun pos(l: List<SongItem>) = l.indexOfFirst { hit(it, q) }
                val pr = pos(raw); val pk = pos(ranked); val ps = pos(smart)
                add("youtube", q.kind, pr); add("current", q.kind, pk); add("smart", q.kind, ps); n++
                out.append("${q.kind} | ${q.q} | results=${items.size} | youtube=${pr + 1} current=${pk + 1} smart=${ps + 1} | top(smart)=${smart.firstOrNull()?.title} - ${smart.firstOrNull()?.artists?.joinToString { it.name }}\n")
            }
        }
        out.append("\n(rank 0 means not in the results; 1 = first)\n")
        for (e in listOf("youtube", "current", "smart")) {
            val all = tally.filterKeys { it.startsWith("$e|") }.values
            val t = all.sumOf { it[2] }; val a = all.sumOf { it[0] }; val b = all.sumOf { it[1] }
            out.append("$e: first place $a/$t, top 3 $b/$t\n")
            tally.filterKeys { it.startsWith("$e|") }.toSortedMap().forEach { (k, v) -> out.append("   ${k.substringAfter('|')}: first ${v[0]}/${v[2]}, top3 ${v[1]}/${v[2]}\n") }
        }
        File("build").mkdirs(); File("build/search-eval.txt").writeText(out.toString()); println(out)
    }
}
