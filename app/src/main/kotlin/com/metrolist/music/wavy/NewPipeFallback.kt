// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
// Uses the NewPipe Extractor library (GPL-3.0, TeamNewPipe) as a backup way to find a playable audio stream.
package com.metrolist.music.wavy

import com.metrolist.innertube.models.response.PlayerResponse
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

object NewPipeFallback {
    class Found(val url: String, val format: PlayerResponse.StreamingData.Format, val expiresInSeconds: Int)

    private val client by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }
    private var ready = false

    private object Dl : Downloader() {
        override fun execute(request: Request): Response {
            val body = request.dataToSend()?.toRequestBody()
            val b = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body ?: if (request.httpMethod() == "POST") ByteArray(0).toRequestBody() else null)
            b.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0")
            request.headers().forEach { (k, v) -> b.removeHeader(k); v.forEach { b.addHeader(k, it) } }
            client.newCall(b.build()).execute().use { r ->
                if (r.code == 429) throw ReCaptchaException("rate limited", request.url())
                val hs = r.headers.toMultimap()
                return Response(r.code, r.message, hs, r.body?.string(), r.request.url.toString())
            }
        }
    }

    class Cmt(val who: String, val text: String, val likes: Int, val whenText: String)

    /** Top comments of a YouTube video (read only). Blocking: call from a background thread. */
    fun comments(videoId: String): List<Cmt>? = try {
        init()
        val info = org.schabi.newpipe.extractor.comments.CommentsInfo.getInfo("https://www.youtube.com/watch?v=$videoId")
        info.relatedItems.take(40).map { Cmt(it.uploaderName ?: "", it.commentText?.content ?: "", it.likeCount, it.textualUploadDate ?: "") }
    } catch (e: Exception) { null }

    @Synchronized private fun init() { if (!ready) { NewPipe.init(Dl); ready = true } }

    /** Best audio-only stream for a YouTube video id, or null. Blocking: call from a background thread. */
    fun find(videoId: String): Found? = try {
        init()
        val info = StreamInfo.getInfo("https://www.youtube.com/watch?v=$videoId")
        val a = info.audioStreams.filter { !it.content.isNullOrBlank() && it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP }
            .maxByOrNull { it.averageBitrate } ?: null
        a?.let {
            val mime = (it.format?.mimeType ?: "audio/mp4") + (it.codec?.let { c -> "; codecs=\"$c\"" } ?: "")
            Found(it.content, PlayerResponse.StreamingData.Format(
                itag = it.itag, url = it.content, mimeType = mime, bitrate = it.bitrate.coerceAtLeast(it.averageBitrate), width = null, height = null,
                contentLength = null, quality = "tiny", fps = null, qualityLabel = null, averageBitrate = it.averageBitrate, audioQuality = null,
                approxDurationMs = (info.duration * 1000).toString(), audioSampleRate = null, audioChannels = null, loudnessDb = null,
                lastModified = null, signatureCipher = null, cipher = null, audioTrack = null), 5 * 3600)
        }
    } catch (e: Exception) { null }
}
