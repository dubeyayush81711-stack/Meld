// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.widget.RemoteViews
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.metrolist.music.R
import com.metrolist.music.playback.MusicService
import com.metrolist.music.widget.MusicWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The Wavy music widget set: small, medium, large (now playing + recently played), top picks and top charts. Real data only. */
object WavyMusicWidgets {
    private const val PREFS = "wavy_widget_state"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val art = HashMap<String, Bitmap>()

    data class Row(val id: String, val title: String, val artist: String, val cover: String?)

    enum class Kind(val receiver: Class<*>, val layout: Int, val rows: Int, val coverDp: Int, val numbered: Boolean = false) {
        SMALL(WavyWidgetSmall::class.java, R.layout.wm_small, 0, 48),
        MEDIUM(WavyWidgetMedium::class.java, R.layout.wm_medium, 0, 126),
        LARGE(WavyWidgetLarge::class.java, R.layout.wm_large, 3, 112),
        PICKS(WavyWidgetPicks::class.java, R.layout.wm_picks, 4, 64),
        CHARTS(WavyWidgetCharts::class.java, R.layout.wm_charts, 5, 48, true),
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Called by the player whenever its state is pushed. Only a real change (song or play/pause) repaints. */
    fun onState(ctx: Context, id: String?, title: String, artist: String, artwork: String?, playing: Boolean) {
        if (id == null) return
        val p = prefs(ctx)
        val same = p.getString("id", null) == id && p.getBoolean("playing", false) == playing
        if (same) return
        p.edit().putString("id", id).putString("title", title).putString("artist", artist).putString("art", artwork ?: "").putBoolean("playing", playing).apply()
        refreshAll(ctx)
    }

    fun refreshAll(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { runCatching { render(app, null) } }
    }

    /** Looks a song up in what the widgets last showed, for the tap-to-play route. */
    fun lookup(ctx: Context, id: String): Track? {
        val a = runCatching { JSONArray(prefs(ctx).getString("tracks", "[]")) }.getOrNull() ?: return null
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getString("i") == id) return Track(id, o.getString("t"), o.getString("a"), o.optString("c").ifBlank { null }, 0, null, null) }
        return null
    }

    suspend fun render(ctx: Context, only: Pair<Kind, IntArray>?) = mutex.withLock {
        val mgr = AppWidgetManager.getInstance(ctx)
        val targets = ArrayList<Pair<Kind, IntArray>>()
        if (only != null) targets.add(only) else Kind.values().forEach { k ->
            val ids = runCatching { mgr.getAppWidgetIds(ComponentName(ctx, k.receiver)) }.getOrNull() ?: IntArray(0)
            if (ids.isNotEmpty()) targets.add(k to ids)
        }
        if (targets.isEmpty()) return@withLock
        S.init(ctx); Api.init(ctx); Recent.load()
        val p = prefs(ctx)
        val running = MusicService.isRunning
        val savedId = p.getString("id", null)
        val cur: Row? = if (savedId != null) Row(savedId, p.getString("title", "") ?: "", p.getString("artist", "") ?: "", p.getString("art", "")?.ifBlank { null })
        else Recent.list.firstOrNull()?.let { Row(it.id, it.title, it.artist, it.cover) }
        val playing = running && p.getBoolean("playing", false) && savedId != null
        val recents = Recent.list.filter { it.id != cur?.id }.take(3).map { Row(it.id, it.title, it.artist, it.cover) }
        val shown = ArrayList<Row>(); cur?.let { shown.add(it) }; shown.addAll(recents)
        for ((kind, ids) in targets) {
            val rows: List<Row> = when (kind) {
                Kind.LARGE -> recents
                Kind.PICKS -> topPicks()
                Kind.CHARTS -> charts(ctx)
                else -> emptyList()
            }
            if (kind == Kind.PICKS || kind == Kind.CHARTS) shown.addAll(rows)
            for (id in ids) runCatching { mgr.updateAppWidget(id, build(ctx, kind, id, cur, playing, rows)) }
        }
        runCatching {
            val arr = JSONArray(); shown.distinctBy { it.id }.forEach { arr.put(JSONObject().put("i", it.id).put("t", it.title).put("a", it.artist).put("c", it.cover ?: "")) }
            p.edit().putString("tracks", arr.toString()).apply()
        }
    }

    private fun thumb(t: Track) = t.cover ?: ("https://i.ytimg.com/vi/" + t.id + "/hqdefault.jpg")

    private fun topPicks(): List<Row> {
        val covers = Recent.list.associate { it.id to it.cover }
        val top = PlayCount.top(4).map { Row(it.id, it.title, it.artist, covers[it.id] ?: ("https://i.ytimg.com/vi/" + it.id + "/hqdefault.jpg")) }
        if (top.size >= 4) return top
        val have = top.map { it.id }.toSet()
        return top + Recent.list.filter { it.id !in have }.take(4 - top.size).map { Row(it.id, it.title, it.artist, it.cover) }
    }

    private suspend fun charts(ctx: Context): List<Row> {
        val p = prefs(ctx)
        val age = System.currentTimeMillis() - p.getLong("charts_ts", 0L)
        if (age > 6 * 3600_000L || p.getString("charts", "")!!.isBlank()) {
            runCatching {
                val picks = selectedChartPicks(8).take(5)
                if (picks.isNotEmpty()) {
                    val a = JSONArray(); picks.forEach { a.put(JSONObject().put("i", it.id).put("t", it.title).put("a", it.artist).put("c", thumb(it))) }
                    p.edit().putString("charts", a.toString()).putLong("charts_ts", System.currentTimeMillis()).apply()
                }
            }
        }
        return runCatching {
            val a = JSONArray(p.getString("charts", "[]"))
            (0 until a.length()).map { val o = a.getJSONObject(it); Row(o.getString("i"), o.getString("t"), o.getString("a"), o.optString("c").ifBlank { null }) }
        }.getOrDefault(emptyList())
    }

    private val loader by lazy(LazyThreadSafetyMode.NONE) { ImageLoader.Builder(appCtxHolder!!).build() }
    @Volatile private var appCtxHolder: Context? = null

    private suspend fun cover(ctx: Context, url: String?, sizeDp: Int, radiusDp: Float): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val px = (sizeDp * d).toInt().coerceAtLeast(48)
        val key = "$url|$px"
        art[key]?.let { return it }
        appCtxHolder = ctx.applicationContext
        val raw: Bitmap? = if (url.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { loader.execute(ImageRequest.Builder(ctx).data(url).size(px, px).allowHardware(false).build()).image?.toBitmap() }.getOrNull()
        }
        val src = raw ?: runCatching {
            val dr = ctx.packageManager.getApplicationIcon(ctx.packageName)
            Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); dr.setBounds(0, 0, px, px); dr.draw(c) }
        }.getOrNull() ?: Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val side = minOf(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { isAntiAlias = true; isFilterBitmap = true; shader = BitmapShader(Bitmap.createScaledBitmap(sq, px, px, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        val r = radiusDp * d
        Canvas(out).drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), r, r, paint)
        if (art.size > 40) art.clear()
        art[key] = out
        return out
    }

    private fun open(ctx: Context, req: Int, route: String?): PendingIntent {
        val i = Intent(ctx, WavyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).setAction("wavy.widget.$req")
        if (route != null) i.putExtra("wavy_widget_route", route)
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun toggle(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 7001, Intent(ctx, MusicWidgetReceiver::class.java).setAction(MusicWidgetReceiver.ACTION_PLAY_PAUSE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private suspend fun build(ctx: Context, kind: Kind, wid: Int, cur: Row?, playing: Boolean, rows: List<Row>): RemoteViews {
        val v = RemoteViews(ctx.packageName, kind.layout)
        val white = 0xFFFFFFFF.toInt(); val soft = 0xD9FFFFFF.toInt()
        v.setInt(R.id.wm_root, "setBackgroundResource", if (playing) R.drawable.wm_bg_playing else R.drawable.wm_bg)
        v.setOnClickPendingIntent(R.id.wm_root, open(ctx, wid * 20, null))
        if (playing) v.setInt(R.id.note, "setColorFilter", white)
        else v.setInt(R.id.note, "setColorFilter", ctx.getColor(R.color.wm_accent))
        when (kind) {
            Kind.SMALL, Kind.MEDIUM, Kind.LARGE -> {
                val title = cur?.title ?: "Nothing played yet"
                val artist = cur?.artist ?: "Play a song in Wavy"
                v.setTextViewText(R.id.title, title); v.setTextViewText(R.id.artist, artist)
                v.setImageViewBitmap(R.id.cover, cover(ctx, cur?.cover ?: cur?.id?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }, kind.coverDp, if (kind == Kind.SMALL) 10f else 8f))
                v.setTextViewText(R.id.pill_tx, if (playing) "Pause" else if (cur == null) "Open" else "Play")
                v.setImageViewResource(R.id.pill_ic, if (playing) R.drawable.ic_wm_pause else R.drawable.ic_wm_play)
                v.setOnClickPendingIntent(R.id.pill, if (cur != null && !MusicService.isRunning) open(ctx, wid * 20 + 1, "wplay:" + cur.id) else toggle(ctx))
                if (kind != Kind.SMALL) {
                    v.setTextViewText(R.id.label, if (playing) "NOW PLAYING" else "RECENTLY PLAYED")
                    v.setTextColor(R.id.label, if (playing) soft else ctx.getColor(R.color.wm_accent))
                }
            }
            else -> v.setTextViewText(R.id.label, if (kind == Kind.PICKS) "Top Picks" else "Top Charts")
        }
        if (kind == Kind.PICKS || kind == Kind.CHARTS) v.setTextColor(R.id.label, if (playing) white else ctx.getColor(R.color.wm_accent))
        if (kind.rows > 0) {
            val ids = listOf(
                intArrayOf(R.id.r1, R.id.r1_cv, R.id.r1_t, R.id.r1_a, R.id.r1_n), intArrayOf(R.id.r2, R.id.r2_cv, R.id.r2_t, R.id.r2_a, R.id.r2_n),
                intArrayOf(R.id.r3, R.id.r3_cv, R.id.r3_t, R.id.r3_a, R.id.r3_n))
            val ex = if (kind.rows > 3) listOf(intArrayOf(R.id.r4, R.id.r4_cv, R.id.r4_t, R.id.r4_a, R.id.r4_n), intArrayOf(R.id.r5, R.id.r5_cv, R.id.r5_t, R.id.r5_a, R.id.r5_n)) else emptyList()
            (ids + ex).forEachIndexed { i, a ->
                if (i >= kind.rows) return@forEachIndexed
                val r = rows.getOrNull(i)
                v.setViewVisibility(a[0], if (r == null) android.view.View.INVISIBLE else android.view.View.VISIBLE)
                if (r != null) {
                    v.setTextViewText(a[2], r.title); v.setTextViewText(a[3], r.artist)
                    v.setImageViewBitmap(a[1], cover(ctx, r.cover ?: ("https://i.ytimg.com/vi/" + r.id + "/hqdefault.jpg"), kind.coverDp.let { if (kind == Kind.LARGE) 48 else it }, 6f))
                    if (kind.numbered) v.setTextViewText(a[4], (i + 1).toString())
                    v.setOnClickPendingIntent(a[0], open(ctx, wid * 20 + 2 + i, "wplay:" + r.id))
                }
            }
        }
        return v
    }
}

abstract class WavyMusicProvider(private val kind: WavyMusicWidgets.Kind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { WavyMusicWidgets.render(context.applicationContext, kind to ids) } catch (e: Exception) { } finally { pending.finish() } }
    }
}
class WavyWidgetSmall : WavyMusicProvider(WavyMusicWidgets.Kind.SMALL)
class WavyWidgetMedium : WavyMusicProvider(WavyMusicWidgets.Kind.MEDIUM)
class WavyWidgetLarge : WavyMusicProvider(WavyMusicWidgets.Kind.LARGE)
class WavyWidgetPicks : WavyMusicProvider(WavyMusicWidgets.Kind.PICKS)
class WavyWidgetCharts : WavyMusicProvider(WavyMusicWidgets.Kind.CHARTS)
