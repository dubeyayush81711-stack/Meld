/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.wavy.music.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Lightweight PCM pass-through processor that detects long stretches of near-silence.
 * When [instantModeEnabled] is true and a silence block longer than [minSilenceDurationUs]
 * is detected, [onLongSilence] is invoked exactly once per silent segment.
 */
@UnstableApi
class SilenceDetectorAudioProcessor(
    private val minSilenceDurationUs: Long = 2_000_000L,
    private val silenceThreshold: Int = 256,
    private val onLongSilence: () -> Unit,
) : BaseAudioProcessor() {
    private var sampleRate = 0
    private var channelCount = 0

    @Volatile
    var instantModeEnabled = false

    @Volatile
    private var consecutiveSilentFrames = 0L

    @Volatile
    private var inSilence = false

    private var notifiedThisSilence = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    // The peak of the samples we are handing on, once a second. This is the one number that separates "the decoder
    // is consuming audio and we are producing silence" from "the audio is fine and the silence is downstream"
    // (Main, 15 Dec: he hears nothing while the position advances).
    @Volatile private var peakSinceLog = 0
    @Volatile private var clippedSinceLog = 0
    @Volatile private var samplesSinceLog = 0
    @Volatile private var lastPeakLogAt = 0L

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        if (instantModeEnabled && sampleRate > 0 && channelCount > 0) {
            detectSilence(inputBuffer)
        } else {
            clearSilenceState()
        }

        // read the peak before the copy moves the buffer's position
        if (channelCount > 0) {
            runCatching {
                val dup = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val base = dup.position()
                var peak = 0
                var clipped = 0
                var samples = 0
                var i = base
                while (i + 1 < dup.limit()) {
                    val v = kotlin.math.abs(dup.getShort(i).toInt())
                    if (v > peak) peak = v
                    if (v >= 32767) clipped++
                    samples++
                    i += 2
                }
                if (peak > peakSinceLog) peakSinceLog = peak
                clippedSinceLog += clipped
                samplesSinceLog += samples
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastPeakLogAt >= 1_000L) {
                    lastPeakLogAt = now
                    // how much of the last second sat at full scale, and every stage that can raise the level: a peak of
                    // 32767 with nothing boosting means the stream itself is mastered that loud (his log, 16 Dec)
                    val share = if (samplesSinceLog > 0) clippedSinceLog * 1000 / samplesSinceLog else 0
                    com.wavy.music.wavy.WavyLog.i("WavyAudioOut", "pcm peak=" + peakSinceLog + "/32767 sr=" + sampleRate +
                        " ch=" + channelCount + " instant=" + instantModeEnabled +
                        " fullscale=" + (share / 10) + "." + (share % 10) + "%" +
                        " gains=" + com.wavy.music.wavy.GainLedger.line())
                    peakSinceLog = 0
                    clippedSinceLog = 0
                    samplesSinceLog = 0
                }
            }
        }

        replaceOutputBuffer(inputBuffer.remaining()).apply {
            put(inputBuffer)
            flip()
        }
    }

    private fun detectSilence(inputBuffer: ByteBuffer) {
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

        val frameCount = inputBuffer.remaining() / 2 / channelCount
        val basePosition = inputBuffer.position()

        repeat(frameCount) { frameIndex ->
            var framePeak = 0
            repeat(channelCount) { channelIndex ->
                val sampleIndex = basePosition + (frameIndex * channelCount + channelIndex) * 2
                framePeak = maxOf(framePeak, abs(inputBuffer.getShort(sampleIndex).toInt()))
            }

            if (framePeak < silenceThreshold) {
                consecutiveSilentFrames++
                if (consecutiveSilentFrames * 1_000_000L / sampleRate >= minSilenceDurationUs) {
                    inSilence = true
                    if (!notifiedThisSilence) {
                        notifiedThisSilence = true
                        onLongSilence()
                    }
                }
            } else {
                clearSilenceState()
            }
        }
    }

    private fun clearSilenceState() {
        consecutiveSilentFrames = 0
        inSilence = false
        notifiedThisSilence = false
    }

    fun resetTracking() = clearSilenceState()

    fun isCurrentlySilent(): Boolean = inSilence

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) = clearSilenceState()

    override fun onReset() {
        sampleRate = 0
        channelCount = 0
        clearSilenceState()
    }
}
