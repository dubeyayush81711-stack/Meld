// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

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
}
