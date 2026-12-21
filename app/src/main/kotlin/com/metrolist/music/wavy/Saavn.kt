// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * JioSaavn as a full-song source for the Indian catalogue (Main, 15 Dec): no token, complete tracks rather than
 * previews, and it answers from India. It is the second provider in the chain, after YouTube and before the iTunes
 * preview, and it is matched on title plus artist with the duration as confirmation, so a wrong song is never played
 * to fill a gap.
 *
 * The search endpoint hands back a DES-encrypted media URL; the key below is the long-standing public one the web
 * player uses. Nothing secret, no account, no key of ours.
 */
object Saavn {
    private const val BASE = "https://www.jiosaavn.com/api.php"
    private const val DES_KEY = "38346591"

    @Volatile var lastQuery: String = "-"
    @Volatile var lastCount: Int = -1
    @Volatile var lastHttp: Int = -1
    @Volatile var lastTop: String = "-"
    /** Why the last lookup came back empty: no results, a title or artist mismatch, or a different length. */
    @Volatile var lastReject: String = "-"
    @Volatile var lastTried: String = "-"

    /**
     * True when the URL really serves audio: a 2xx or a 206, a byte range that starts with an MP4 "ftyp" box, and a
     * content type that is audio (or octet-stream, which some CDNs send for an .mp4). Anything else is refused here,
     * because the player turns it into a parse error and the song is lost either way.
     */
    private fun isAudio(url: String): Boolean = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 4_000
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=0-15")
            setRequestProperty("User-Agent", "Wavy")
        }
        val code = c.responseCode
        val type = c.contentType.orEmpty().lowercase()
        val head = ByteArray(16)
        var n = 0
        try { c.inputStream.use { ins -> n = ins.read(head) } } catch (e: Exception) { n = 0 }
        c.disconnect()
        val ftyp = n >= 8 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp"
        val audioType = type.startsWith("audio/") || type.startsWith("video/mp4") || type.startsWith("application/octet-stream")
        (code in 200..206) && ftyp && (audioType || type.isBlank())
    }.getOrDefault(false)

    private fun get(url: String, timeoutMs: Int = 8_000): Pair<Int, String> {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Wavy")
        }
        return try {
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            code to text
        } finally {
            runCatching { c.disconnect() }
        }
    }

    /** The web player's own obfuscation: DES/ECB with the public key, base64 in, a plain https URL out. */
    fun decrypt(enc: String): String? = try {
        val cipher = javax.crypto.Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(DES_KEY.toByteArray(), "DES"))
        String(cipher.doFinal(android.util.Base64.decode(enc, android.util.Base64.DEFAULT)))
    } catch (t: Throwable) {
        null
    }

    /**
     * The best playable full-song URL for this track, or null when nothing really matches. [wantSec] is the length of
     * the track we are trying to save, used to confirm a candidate; 0 when it is not known.
     *
     * Two queries, because a long credit list poisons the search: the song title plus the first artist, then the title
     * alone. Every candidate that is looked at leaves its verdict in [lastReject], so "found=false" is never the whole
     * story (Main, 15 Dec: the log must say why a provider was rejected).
     */
    /**
     * [relaxed] accepts a result that fails only the title/artist comparison. It exists for one case: a stream ended
     * early (EOF) and the song has to come from somewhere else, so the catalogue match that was refused as "not the
     * same recording" is better than handing the player the same truncated stream again (Main, 21 Dec).
     */
    suspend fun find(title: String, artist: String, wantSec: Int = 0, relaxed: Boolean = false): String? = withContext(Dispatchers.IO) {
        lastCount = -1
        lastHttp = -1
        lastTop = "-"
        lastReject = "-"
        val firstArtist = AltSource.firstArtist(artist)
        val queries = LinkedHashSet<String>()
        (title + " " + firstArtist).trim().take(120).takeIf { it.isNotBlank() }?.let { queries.add(it) }
        title.trim().take(120).takeIf { it.isNotBlank() }?.let { queries.add(it) }
        for (q in queries) {
            lastTried = q
            val url = "$BASE?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&q=" +
                URLEncoder.encode(q, "UTF-8") + "&n=15"
            val (code, body) = try {
                get(url)
            } catch (t: Throwable) {
                WavyLog.w("WavySaavn", "lookup failed for " + title + ": " + (t.message ?: t.javaClass.simpleName))
                lastReject = "lookup_failed " + (t.javaClass.simpleName)
                continue
            }
            lastHttp = code
            if (code !in 200..299) {
                WavyLog.w("WavySaavn", "lookup http=" + code + " for " + title)
                lastReject = "http=" + code
                continue
            }
            val results = try {
                JSONObject(body).optJSONArray("results")
            } catch (t: Throwable) {
                lastReject = "parse_failed " + (t.javaClass.simpleName)
                null
            } ?: continue
            lastCount = results.length()
            if (results.length() == 0) {
                lastReject = "no_results for query=\"" + q + "\""
                continue
            }
            lastTop = (0 until minOf(results.length(), 3)).mapNotNull { i ->
                val o = results.optJSONObject(i) ?: return@mapNotNull null
                o.optString("title") + " - " + o.optString("subtitle")
            }.joinToString(" | ").take(300)
            WavyLog.i("WavySaavn", "chars=" + q.length + " http=" + code + " results=" + lastCount + " top=" + lastTop)
            for (i in 0 until results.length()) {
                val o = results.optJSONObject(i) ?: continue
                val name = o.optString("title")
                val credits = o.optString("subtitle")
                val mi = o.optJSONObject("more_info")
                val enc = mi?.optString("encrypted_media_url").orEmpty()
                if (enc.isBlank()) {
                    lastReject = "no_media_url \"" + name + "\""
                    continue
                }
                if (AltSource.isWrongVersion(name)) {
                    lastReject = "wrong_version \"" + name + "\""
                    continue
                }
                if (!relaxed && !AltSource.matches(title, artist, name, credits)) {
                    lastReject = "title_or_artist_mismatch \"" + name + "\" credits=\"" + credits + "\""
                    continue
                }
                val dur = mi?.optInt("duration", 0) ?: 0
                if (!AltSource.durationOk(wantSec, dur * 1000L)) {
                    lastReject = "duration_mismatch want=" + wantSec + "s got=" + dur + "s \"" + name + "\""
                    continue
                }
                val clear = decrypt(enc)
                if (clear.isNullOrBlank()) {
                    lastReject = "decrypt_failed \"" + name + "\""
                    continue
                }
                // ask for the best the catalogue has: the 96 kbps file and the 320 kbps file share a name, and the
                // catalogue only admits to the 320 file when its own flag says so. Main, 19 Dec: a vocal cracked on one
                // song, and the audio chain was clean (eqEnabled=false, gains 0, spatial 1.00) - the stream was 96 kbps.
                // So the 320 file is tried first whenever the name has the 96 suffix, and the 96 file is kept only if the
                // 320 one does not serve audio.
                var best = clear
                var kbps = 96
                val hi = clear.replace("_96.mp4", "_320.mp4")
                if (hi != clear && isAudio(hi)) { best = hi; kbps = 320 }
                else if (mi?.optString("320kbps") == "true") { best = hi; kbps = 320 }
                // A decrypted Saavn URL is not proof of audio: his phone took one, handed it to the player and the
                // decoder answered ERROR_CODE_PARSING_CONTAINER_MALFORMED (16 Dec, 20:30 IST), which means the CDN sent
                // something that is not an audio container. Ask for the first bytes of the URL we are about to play and
                // refuse a candidate that does not start like an MP4/M4A and is not served as audio.
                if (!isAudio(best)) {
                    lastReject = "not_audio \"" + name + "\""
                    continue
                }
                // Main, 17 Dec: when the length passes only because of the tolerance rather than an exact match, say so.
                // The tolerance is what lets a shorter edit of the same song through, so a wrong recording has to be
                // findable in the log afterwards instead of being a mystery.
                val durGap = if (wantSec > 30 && dur > 0) kotlin.math.abs(dur - wantSec) else 0
                WavyLog.i("WavySaavn", "matched" + (if (relaxed) " (relaxed: name not compared)" else "") + " title=\"" + name + "\" credits=\"" + credits + "\" dur=" + dur + "s kbps=" + kbps + " urlLen=" + best.length +
                    " host=" + runCatching { java.net.URI(best).host ?: "-" }.getOrDefault("-") +
                    (if (durGap > 2) " by_tolerance=" + durGap + "s (want=" + wantSec + "s got=" + dur + "s, accepted by the 12s/12% rule)" else " exact_length"))
                return@withContext best
            }
        }
        WavyLog.i("WavySaavn", "no match for \"" + title + "\" / \"" + artist + "\": " + lastReject +
            " (tried=\"" + lastTried + "\" results=" + lastCount + ")")
        null
    }
}
