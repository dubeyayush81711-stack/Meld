package com.wavy.music.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

@UnstableApi
class VolumeNormalizationAudioProcessor : BaseAudioProcessor() {
    private var encoding = C.ENCODING_INVALID
    private var bytesPerSample = 0

    @Volatile
    var enabled = false
        set(value) {
            if (field != value) {
                field = value
                Timber.tag(TAG).d("Normalization processor enabled: $value")
            }
        }

    private data class GainState(val targetGainMb: Int, val linearGain: Double)

    @Volatile
    private var currentGain = GainState(0, 1.0)

    @Synchronized
    fun setTargetGain(gainMb: Int) {
        if (currentGain.targetGainMb != gainMb) {
            val linearGain = 10.0.pow(gainMb / 2000.0)
            currentGain = GainState(gainMb, linearGain)
            Timber.tag(TAG).d("Target gain set to $gainMb mB (Linear multiplier: $linearGain)")
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        encoding = inputAudioFormat.encoding
        bytesPerSample =
            when (encoding) {
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_24BIT -> 3
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
                else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
            }

        Timber.tag(TAG).d(
            "Configured: sampleRate=${inputAudioFormat.sampleRate}, channels=${inputAudioFormat.channelCount}, encoding=$encoding",
        )
        return inputAudioFormat
    }

    /**
     * A debug tap on the audio that is actually being played: the bytes that reach the speaker are also copied here
     * while a clip is being recorded, so a recognition test can run on real playback instead of the microphone
     * (Main, 15 Dec). Nothing is captured unless someone arms it, and it disarms itself at the byte limit.
     */
    @Volatile private var tapSink: java.io.ByteArrayOutputStream? = null
    @Volatile private var tapLimit = 0L
    @Volatile private var tapRate = 44_100
    @Volatile private var tapChannels = 2

    fun startTap(seconds: Int, sampleRate: Int, channelCount: Int) {
        tapRate = sampleRate
        tapChannels = channelCount
        val bps = if (encoding == C.ENCODING_PCM_FLOAT) 4 else bytesPerSample.coerceAtLeast(2)
        tapLimit = (seconds.coerceIn(3, 30).toLong() * sampleRate * channelCount * bps)
        tapSink = java.io.ByteArrayOutputStream()
        android.util.Log.i("WavyFind", "tap armed secs=" + seconds + " rate=" + sampleRate + " ch=" + channelCount + " limit=" + tapLimit)
    }

    /** Stops the tap and writes what it caught as a wav; null when nothing was captured. */
    fun stopTap(file: java.io.File): Int {
        val out = tapSink ?: return 0
        tapSink = null
        val pcm = out.toByteArray()
        if (pcm.isEmpty()) return 0
        return try {
            java.io.DataOutputStream(java.io.BufferedOutputStream(file.outputStream())).use { o ->
                val dataLen = pcm.size
                fun le32(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff); o.write((v shr 16) and 0xff); o.write((v shr 24) and 0xff) }
                fun le16(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
                o.writeBytes("RIFF"); le32(36 + dataLen); o.writeBytes("WAVEfmt "); le32(16)
                le16(1); le16(tapChannels); le32(tapRate); le32(tapRate * tapChannels * 2); le16(tapChannels * 2); le16(16)
                o.writeBytes("data"); le32(dataLen)
                o.write(pcm)
            }
            pcm.size
        } catch (e: Exception) { 0 }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        // the tap reads a duplicate, so the real audio path below is untouched
        tapSink?.let { sink ->
            try {
                val dup = inputBuffer.duplicate()
                val room = (tapLimit - sink.size()).coerceAtMost(dup.remaining().toLong()).toInt()
                if (room > 0) { val b = ByteArray(room); dup.get(b, 0, room); sink.write(b) }
                if (sink.size() >= tapLimit) tapSink = null
            } catch (e: Exception) { }
        }

        val gain = currentGain
        val applyGain = enabled && gain.targetGainMb != 0
        val sampleCount = inputBuffer.remaining() / bytesPerSample
        val output = replaceOutputBuffer(sampleCount * bytesPerSample)

        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        output.order(ByteOrder.LITTLE_ENDIAN)

        when (encoding) {
            C.ENCODING_PCM_16BIT ->
                repeat(sampleCount) {
                    val sample = inputBuffer.getShort()
                    output.putShort(
                        if (applyGain) {
                            (sample * gain.linearGain)
                                .coerceIn(-32768.0, 32767.0)
                                .toInt()
                                .toShort()
                        } else {
                            sample
                        },
                    )
                }

            C.ENCODING_PCM_24BIT ->
                repeat(sampleCount) {
                    val b0 = inputBuffer.get().toInt() and 0xFF
                    val b1 = inputBuffer.get().toInt() and 0xFF
                    val b2 = inputBuffer.get().toInt()
                    val sample = (b2 shl 16) or (b1 shl 8) or b0
                    val processed =
                        if (applyGain) {
                            (sample * gain.linearGain)
                                .coerceIn(-8388608.0, 8388607.0)
                                .toInt()
                        } else {
                            sample
                        }
                    output.put((processed and 0xFF).toByte())
                    output.put(((processed shr 8) and 0xFF).toByte())
                    output.put(((processed shr 16) and 0xFF).toByte())
                }

            C.ENCODING_PCM_32BIT ->
                repeat(sampleCount) {
                    val sample = inputBuffer.getInt()
                    output.putInt(
                        if (applyGain) {
                            (sample * gain.linearGain)
                                .coerceIn(-2147483648.0, 2147483647.0)
                                .toLong()
                                .toInt()
                        } else {
                            sample
                        },
                    )
                }

            C.ENCODING_PCM_FLOAT ->
                repeat(sampleCount) {
                    val sample = inputBuffer.getFloat()
                    output.putFloat(
                        if (applyGain) {
                            (sample * gain.linearGain.toFloat()).coerceIn(-1.0f, 1.0f)
                        } else {
                            sample
                        },
                    )
                }
        }

        output.flip()
    }

    override fun onReset() {
        encoding = C.ENCODING_INVALID
        bytesPerSample = 0
    }

    private companion object {
        const val TAG = "VolumeNormalizationProcessor"
    }
}
