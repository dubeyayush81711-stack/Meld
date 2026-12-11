// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.*
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/** Converts a song to AAC in an .m4a file (media3 Transformer, on the phone, no upload) and saves it in Music/Wavy. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
suspend fun convertSongToM4a(ctx: Context, pc: PlayerConnection, t: Track, onPct: (Int) -> Unit = {}): Uri? {
    // Media3's Transformer touches android.media.metrics.LogSessionId, which only exists from Android 12 (API 31).
    // On Android 11 and older that is a NoClassDefFoundError at the first frame, so the feature is simply not offered there.
    if (android.os.Build.VERSION.SDK_INT < 31) return null
    val src = fetchAudio(ctx, pc, t.id, onPct)
    val out = File(ctx.cacheDir, "conv_${t.id}.m4a").also { it.delete() }
    val ok = suspendCancellableCoroutine<Boolean> { cont ->
        Handler(Looper.getMainLooper()).post {
            try {
                val tr = Transformer.Builder(ctx).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (cont.isActive) cont.resume(true) }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { if (cont.isActive) cont.resume(false) }
                    }).build()
                val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src))).setRemoveVideo(true).build()
                tr.start(item, out.absolutePath)
                cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { try { tr.cancel() } catch (_: Exception) {} } }
            } catch (e: Exception) { if (cont.isActive) cont.resume(false) }
        }
    }
    if (!ok || !out.exists() || out.length() == 0L) { out.delete(); return null }
    val name = (t.title + " - " + t.artist + " (AAC)").replace(Regex("[^\\p{L}\\p{N} ()_-]"), "").trim().take(80).ifBlank { t.id }
    return withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT < 29) {
                val dir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MUSIC), "Wavy"); dir.mkdirs()
                val d = File(dir, "$name.m4a"); out.copyTo(d, true)
                android.media.MediaScannerConnection.scanFile(ctx, arrayOf(d.absolutePath), arrayOf("audio/mp4"), null)
                Uri.fromFile(d)
            } else {
                val v = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.m4a"); put(MediaStore.Audio.Media.TITLE, t.title); put(MediaStore.Audio.Media.ARTIST, t.artist)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4"); put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Wavy"); put(MediaStore.Audio.Media.IS_MUSIC, true); put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val u = ctx.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: return@withContext null
                try { ctx.contentResolver.openOutputStream(u)?.use { o -> out.inputStream().use { it.copyTo(o) } } ?: run { ctx.contentResolver.delete(u, null, null); return@withContext null } }
                catch (e: Exception) { ctx.contentResolver.delete(u, null, null); throw e }
                ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                u
            }
        } finally { out.delete() }
    }
}
