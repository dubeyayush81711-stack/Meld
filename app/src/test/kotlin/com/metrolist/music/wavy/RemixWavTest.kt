// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The remix file is a plain RIFF/WAVE: check the header and that every sample survived the round trip. */
class RemixWavTest {
    @Test
    fun writesAValidMonoWav() {
        val samples = floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f)
        val f = File.createTempFile("remix", ".wav")
        try {
            DjMix.writeWav(samples, 44100, f)
            val b = f.readBytes()
            assertEquals(44 + samples.size * 2, b.size)
            assertEquals("RIFF", String(b, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(b, 8, 4, Charsets.US_ASCII))
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(36 + samples.size * 2, bb.getInt(4))
            assertEquals(1, bb.getShort(20).toInt())      // PCM
            assertEquals(1, bb.getShort(22).toInt())      // mono
            assertEquals(44100, bb.getInt(24))
            assertEquals(samples.size * 2, bb.getInt(40))
            assertEquals(16383, bb.getShort(44 + 2 * 1).toInt())   // 0.5
            assertEquals(-16383, bb.getShort(44 + 2 * 2).toInt())  // -0.5
            assertEquals(32767, bb.getShort(44 + 2 * 3).toInt())   // clipped +1
            assertEquals(-32767, bb.getShort(44 + 2 * 4).toInt())  // clipped -1
        } finally { f.delete() }
    }

    @Test
    fun emptyMixStillWritesAHeader() {
        val f = File.createTempFile("remix0", ".wav")
        try {
            DjMix.writeWav(FloatArray(0), 48000, f)
            val b = f.readBytes()
            assertEquals(44, b.size)
            assertEquals(48000, ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(24))
        } finally { f.delete() }
    }
}
