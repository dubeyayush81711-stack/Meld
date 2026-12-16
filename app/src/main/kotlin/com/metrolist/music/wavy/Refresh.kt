package com.wavy.music.wavy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * How fresh the catalogue is, and when it is allowed to fetch.
 *
 * Nothing here runs on a timer: a phone that wakes up to refetch sixteen charts is a phone with a flat battery. Every
 * entry carries its own age and is refreshed the next time something needs it, at the interval that suits what it is.
 * One low-priority warm pass may run when the app is open, at most every six hours, on an unmetered connection with
 * the battery out of the red, and only for the languages the listener actually chose.
 */
internal object Refresh {
    /** Charts move daily: a day old is current, a week old is a different chart. */
    const val CHART_MS = 24L * 3_600_000L
    /** A pool too short to play is retried in half an hour, in case the chart was mid-publish. */
    const val SHORT_POOL_MS = 30L * 60_000L
    /** Editorial lists for a language are curation, not news: a week. */
    const val EDITORIAL_MS = 7L * 24 * 3_600_000L
    /** Mood playlists are edited weekly at most, and a two-day copy is honest evidence. */
    const val MOOD_MS = 48L * 3_600_000L
    /** Measured audio does not change: a month, and the file itself is deleted after reading it. */
    const val ENERGY_MS = 30L * 24 * 3_600_000L
    /** How long a song the source no longer serves stays out of every pool. */
    const val DEAD_MS = 30L * 24 * 3_600_000L
    /** The warm pass runs at most this often, and never on a metered connection. */
    const val WARM_EVERY_MS = 6L * 3_600_000L

    private const val DEAD_KEY = "dc_dead_ids_v1"
    private const val WARM_KEY = "dc_warm_at_v1"

    /**
     * Songs the source would not serve. Playback and the analyser both report here, so a track that 404s stops being
     * offered instead of failing in his hand: the id keeps its date and expires after a month in case it comes back.
     */
    object Dead {
        private var mem: MutableMap<String, Long>? = null
        @Synchronized private fun load(): MutableMap<String, Long> = mem ?: HashMap<String, Long>().also { m ->
            S.s(DEAD_KEY).split("\n").forEach { line ->
                val p = line.split("|")
                if (p.size >= 2) p[1].toLongOrNull()?.let { at -> m[p[0]] = at }
            }
            mem = m
        }
        @Synchronized fun add(id: String) {
            if (id.isBlank()) return
            val m = load()
            m[id] = System.currentTimeMillis()
            while (m.size > 500) m.remove(m.keys.first())
            val snap = m.entries.joinToString("\n") { (k, v) -> k + "|" + v }
            Thread { S.put(DEAD_KEY, snap) }.start()
        }
        fun isDead(id: String): Boolean {
            val at = load()[id] ?: return false
            return System.currentTimeMillis() - at < DEAD_MS
        }
        fun filter(list: List<Track>): List<Track> = list.filterNot { isDead(it.id) }
    }

    /** True when a background refresh is allowed right now: open app, unmetered, not too often. */
    fun mayWarm(ctx: Context?): Boolean {
        val last = S.s(WARM_KEY).toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - last < WARM_EVERY_MS) return false
        if (ctx != null) {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            if (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return false
        }
        S.put(WARM_KEY, System.currentTimeMillis().toString())
        return true
    }
}
