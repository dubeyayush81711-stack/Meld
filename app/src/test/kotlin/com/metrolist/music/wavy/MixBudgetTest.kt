// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * The blend analyser must never hold a whole track in memory: on a 256 MB phone the old path threw OutOfMemoryError and
 * the song never started (Ayush, 14 Dec). These tests pin the bound down: a long file is decoded into a fixed window, and
 * the memory the analysis needs does not grow with the length of the track.
 */
class MixBudgetTest {
    /** A plain 16-bit mono WAV of [seconds] seconds, written in small chunks so the test itself stays light. */
    private fun wav(file: File, rate: Int, seconds: Int): File {
        val dataLen = rate.toLong() * seconds * 2
        DataOutputStream(BufferedOutputStream(file.outputStream())).use { o ->
            fun le32(v: Long) { o.write((v and 0xFF).toInt()); o.write(((v shr 8) and 0xFF).toInt()); o.write(((v shr 16) and 0xFF).toInt()); o.write(((v shr 24) and 0xFF).toInt()) }
            fun le16(v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF) }
            o.write("RIFF".toByteArray()); le32(36 + dataLen); o.write("WAVE".toByteArray())
            o.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(rate.toLong()); le32(rate * 2L); le16(2); le16(16)
            o.write("data".toByteArray()); le32(dataLen)
            val buf = ByteArray(4096)
            var written = 0L
            while (written < dataLen) { o.write(buf); written += buf.size }
        }
        return file
    }

    @Test
    fun aLongFileIsDecodedIntoAFixedWindow() {
        val f = File.createTempFile("long", ".wav")
        try {
            wav(f, 44_100, 300)                     // five minutes: 26 MB on disk
            val pcm = DjMix.decodePcm(f, 30)
            assertNotNull(pcm)
            // 30 s at 44.1 kHz, and never more than the hard ceiling whatever the file length is
            assertEquals(1_323_000, pcm!!.first.size)
            assertTrue(pcm.first.size <= 1_440_000)
        } finally { f.delete() }
    }

    @Test
    fun theAnalysisWindowDoesNotGrowWithTheTrack() {
        val short = File.createTempFile("short", ".wav")
        val long = File.createTempFile("longer", ".wav")
        try {
            wav(short, 22_050, 40)                  // 40 s
            wav(long, 22_050, 600)                  // ten minutes
            val a = DjMix.decodePcm(short, 30)!!.first.size
            val b = DjMix.decodePcm(long, 30)!!.first.size
            assertEquals(a, b)                      // the same window, no matter how long the file is
            assertEquals(22_050 * 30, a)
        } finally { short.delete(); long.delete() }
    }

    @Test
    fun aShorterFileThanTheWindowIsReturnedAsItIs() {
        val f = File.createTempFile("tiny", ".wav")
        try {
            wav(f, 22_050, 5)
            val pcm = DjMix.decodePcm(f, 30)
            assertNotNull(pcm)
            assertTrue(pcm!!.first.size >= 22_050)   // one second or more: usable
            assertTrue(pcm.first.size <= 22_050 * 5)
        } finally { f.delete() }
    }
}
