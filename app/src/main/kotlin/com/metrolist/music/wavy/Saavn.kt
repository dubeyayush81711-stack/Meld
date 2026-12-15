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
    suspend fun find(title: String, artist: String, wantSec: Int = 0): String? = withContext(Dispatchers.IO) {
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
            WavyLog.i("WavySaavn", "query=\"" + q + "\" http=" + code + " results=" + lastCount + " top=" + lastTop)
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
                if (!AltSource.matches(title, artist, name, credits)) {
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
                // ask for the best the catalogue has: the 96 kbps file and the 320 kbps file share a name
                val best = if (mi?.optString("320kbps") == "true") clear.replace("_96.mp4", "_320.mp4") else clear
                WavyLog.i("WavySaavn", "matched title=\"" + name + "\" credits=\"" + credits + "\" dur=" + dur + "s urlLen=" + best.length +
                    " host=" + runCatching { java.net.URI(best).host ?: "-" }.getOrDefault("-"))
                return@withContext best
            }
        }
        WavyLog.i("WavySaavn", "no match for \"" + title + "\" / \"" + artist + "\": " + lastReject +
            " (tried=\"" + lastTried + "\" results=" + lastCount + ")")
        null
    }
}
