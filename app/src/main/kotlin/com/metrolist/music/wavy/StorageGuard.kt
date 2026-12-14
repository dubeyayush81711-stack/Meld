// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import android.os.StatFs
import com.wavy.music.constants.MaxSongCacheSizeKey
import com.wavy.music.utils.dataStore
import com.wavy.music.utils.get
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Ayush, Dec 14: "ye size apne aap itna jada na le". Wavy must not eat the phone.
 *
 * Cached audio is re-downloadable, so it lives in cacheDir (Android can reclaim it, and Clear cache in the
 * system settings works), it is hard-capped, and stale entries are dropped by age. Nothing here is
 * unbounded: an old 5 GB or "unlimited" setting lands on the cap. The old copy in filesDir (user data) is
 * deleted once on the first start after this change.
 */
object StorageGuard {
    /** Hard ceiling for cached audio. Ayush asked for a very small footprint, so this is deliberately low. */
    const val CAP_MB = 80
    const val MIN_CAP_MB = 16

    /** Cover art is bounded separately and small: a 64 px thumbnail is a few KB on disk. */
    const val IMAGE_CAP_MB = 48

    private const val LOW_FREE_BYTES = 1_000L * 1024 * 1024 // under 1 GB free we shrink to the minimum
    private const val STALE_DAYS = 7L

    fun streamDir(ctx: Context): File = File(ctx.cacheDir, "exoplayer")

    /** The cap actually used, in MB. */
    fun streamCapMb(ctx: Context): Int {
        val asked = runCatching { ctx.dataStore[MaxSongCacheSizeKey] }.getOrNull() ?: CAP_MB
        val ceiling = if (freeBytes(ctx) < LOW_FREE_BYTES) MIN_CAP_MB else CAP_MB
        return asked.coerceIn(MIN_CAP_MB, ceiling)
    }

    fun freeBytes(ctx: Context): Long =
        runCatching { StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    private fun sizeOf(f: File?): Long =
        try {
            f?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        } catch (e: Exception) {
            0L
        }

    fun cacheBytes(ctx: Context): Long = sizeOf(ctx.cacheDir) + sizeOf(ctx.externalCacheDir)
    fun dataBytes(ctx: Context): Long = sizeOf(ctx.filesDir)

    fun appBytes(ctx: Context): Long =
        try {
            val ai = ctx.packageManager.getApplicationInfo(ctx.packageName, 0)
            sizeOf(File(ai.sourceDir)) + (ai.nativeLibraryDir?.let { sizeOf(File(it)) } ?: 0L)
        } catch (e: Exception) {
            0L
        }

    data class Sizes(val app: Long, val data: Long, val cache: Long, val free: Long)

    fun sizes(ctx: Context): Sizes = Sizes(appBytes(ctx), dataBytes(ctx), cacheBytes(ctx), freeBytes(ctx))

    /** Runs off the main thread at every start: move the old cache out of user data, then drop stale files. */
    fun onStart(ctx: Context) {
        try {
            migrateLegacy(ctx)
        } catch (e: Throwable) {
        }
        try {
            trim(ctx)
        } catch (e: Throwable) {
        }
    }

    /** The stream cache used to sit in filesDir, which Android counts as user data. Delete that copy once. */
    private fun migrateLegacy(ctx: Context) {
        if (S.b("stream_cache_moved_v1", false)) return
        val legacy = File(ctx.filesDir, "exoplayer")
        val gone = !legacy.exists() || legacy.deleteRecursively()
        if (gone) S.put("stream_cache_moved_v1", true)
    }

    /**
     * Drops cache files older than [days]. Anything touched in the last day stays (it may be the song that
     * is playing or the one after it). On a phone that is low on space the window shrinks to an hour.
     */
    fun trim(ctx: Context, days: Long = STALE_DAYS) {
        val low = freeBytes(ctx) < LOW_FREE_BYTES
        val ageMs = if (low) TimeUnit.HOURS.toMillis(6) else TimeUnit.DAYS.toMillis(days)
        val keepMs = if (low) TimeUnit.HOURS.toMillis(1) else TimeUnit.DAYS.toMillis(1)
        val cutoff = System.currentTimeMillis() - ageMs
        val newestAllowed = System.currentTimeMillis() - keepMs
        listOfNotNull(ctx.cacheDir, ctx.externalCacheDir).forEach { root ->
            try {
                root.walkTopDown()
                    .filter { it.isFile && it.lastModified() in 1..minOf(cutoff, newestAllowed) }
                    .forEach { runCatching { it.delete() } }
            } catch (e: Exception) {
            }
        }
    }

    /**
     * One tap: drop cached songs and pictures, keeping whatever was written in the last two minutes so the
     * song that is playing does not lose its file under the player. Returns the bytes freed.
     */
    fun clearCache(ctx: Context): Long {
        val before = cacheBytes(ctx)
        val newestAllowed = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(2)
        listOfNotNull(ctx.cacheDir, ctx.externalCacheDir).forEach { root ->
            try {
                root.walkTopDown()
                    .filter { it.isFile && it.lastModified() < newestAllowed }
                    .forEach { runCatching { it.delete() } }
            } catch (e: Exception) {
            }
        }
        return (before - cacheBytes(ctx)).coerceAtLeast(0L)
    }
}
