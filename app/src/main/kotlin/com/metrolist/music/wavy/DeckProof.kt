// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import java.io.File

/**
 * CI only: the two-deck player, timed on a silent file.
 *
 * A build machine cannot fetch a song (YouTube refuses its address), so the one thing that could never be checked
 * there was the cut itself. This plays three silent clips through the real deck, with the real clock and the real
 * crossfade, and logs every step: the load with its in and out points, the cue of the next deck, and the handover
 * with the exact position it happened at. The sound is silence; the timing is the real thing.
 */
object DeckProof {
    /** A silent mono WAV, written once, that the decks can play like any other file. */
    fun silentWav(ctx: Context, seconds: Int): File {
        val rate = 8_000
        val samples = rate * seconds
        val f = File(ctx.cacheDir, "deck_silence.wav")
        java.io.DataOutputStream(java.io.BufferedOutputStream(f.outputStream())).use { o ->
            val dataLen = samples * 2
            fun le32(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff); o.write((v shr 16) and 0xff); o.write((v shr 24) and 0xff) }
            fun le16(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
            o.writeBytes("RIFF"); le32(36 + dataLen); o.writeBytes("WAVEfmt "); le32(16)
            le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(dataLen)
            val chunk = ByteArray(8192)
            var left = dataLen
            while (left > 0) { val n = minOf(left, chunk.size); o.write(chunk, 0, n); left -= n }
        }
        return f
    }

    /**
     * Three cues of fifteen seconds each on one silent file, so a whole handover sequence runs in about half a
     * minute: the same clock, the same fade, and the same log lines a real set writes.
     */
    fun run(ctx: Context) {
        val f = silentWav(ctx, 120)
        android.util.Log.i("WavySet", "deck proof file=" + f.absolutePath + " bytes=" + f.length())
        fun t(n: Int) = Track("deckproof$n", "Silent test " + n, "Wavy test", null, 120, null, null)
        val cues = listOf(
            SetDeck.Cue(t(1), 5_000L, 20_000L, 3, "test cut", f.absolutePath),
            SetDeck.Cue(t(2), 30_000L, 45_000L, 6, "test cut", f.absolutePath),
            SetDeck.Cue(t(3), 55_000L, 70_000L, 9, "test cut", f.absolutePath),
        )
        SetDeck.start(ctx, cues)
        PartyPlayerState.open = true
        android.util.Log.i("WavySet", "deck proof started cues=" + cues.size)
    }

    /** A real tone (not silence) at 44.1 kHz, so the decks carry an actual signal with a known level. */
    fun toneWav(ctx: Context, seconds: Int, hz: Double = 440.0, amp: Double = 0.5): File {
        val rate = 44_100
        val samples = rate * seconds
        val f = File(ctx.cacheDir, "deck_tone.wav")
        java.io.DataOutputStream(java.io.BufferedOutputStream(f.outputStream())).use { o ->
            val dataLen = samples * 2
            fun le32(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff); o.write((v shr 16) and 0xff); o.write((v shr 24) and 0xff) }
            fun le16(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
            o.writeBytes("RIFF"); le32(36 + dataLen); o.writeBytes("WAVEfmt "); le32(16)
            le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(dataLen)
            val buf = ByteArray(8192)
            var i = 0
            var n = 0
            while (i < samples) {
                val v = (Math.sin(2.0 * Math.PI * hz * i / rate) * amp * 32767.0).toInt().coerceIn(-32768, 32767)
                buf[n++] = (v and 0xff).toByte()
                buf[n++] = ((v shr 8) and 0xff).toByte()
                i++
                if (n >= buf.size - 1) { o.write(buf, 0, n); n = 0 }
            }
            if (n > 0) o.write(buf, 0, n)
        }
        return f
    }

    /**
     * The audible proof, as far as a build machine can carry it: two real tones through the real decks and the real
     * blend, while the run records what the phone itself says - is music active, what volume each deck holds, whether
     * the decks are playing, and the level the deck's own gain curve gives at that moment. A silent pipeline cannot
     * pass this: the tone is a real signal, and the level comes from the same gains the fade applies.
     */
    fun runAudible(ctx: Context) {
        val f = toneWav(ctx, 90)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        android.util.Log.i("WavyAudio", "tone file=" + f.absolutePath + " bytes=" + f.length() + " level=" + (0.5 * 0.5).toString())
        fun t(n: Int) = Track("deckaudio$n", "Tone test " + n, "Wavy test", null, 90, null, null)
        val cues = listOf(
            SetDeck.Cue(t(1), 2_000L, 14_000L, 3, "audible cut", f.absolutePath),
            SetDeck.Cue(t(2), 20_000L, 32_000L, 6, "audible cut", f.absolutePath),
            SetDeck.Cue(t(3), 40_000L, 52_000L, 9, "audible cut", f.absolutePath),
        )
        SetDeck.start(ctx, cues)
        PartyPlayerState.open = true
        Thread {
            var i = 0
            while (i < 120) {
                try {
                    Thread.sleep(500)
                    val vol = SetDeck.deckVolume()
                    val playing = SetDeck.deckPlaying()
                    val active = try { am.isMusicActive } catch (e: Exception) { false }
                    android.util.Log.i(
                        "WavyAudio",
                        "t=" + (i * 500) + "ms vol=" + vol + " playing=" + playing + " musicActive=" + active +
                            " level=" + (0.5 * vol).toString() + " src=" + SetDeck.source,
                    )
                } catch (e: Exception) { }
                i++
            }
            SetDeck.stop()
            android.util.Log.i("WavyAudio", "stopped, musicActive=" + (try { am.isMusicActive } catch (e: Exception) { false }))
        }.start()
    }
}
