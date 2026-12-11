// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Switches for the 3D / 8D engine stage. Set by WavyFx from the settings and the connected output (earphones only). */
object WavySpatial {
    @Volatile var mode = 0          // 0 off, 1 = 3D, 2 = 8D
    @Volatile var rotationHz = 0.12f // 8D: turns per second around the head
    @Volatile var gain = 1f          // Volume boost: linear gain 1.0 to 2.0 (100% to 200%), soft limiter keeps peaks under full scale
    @Volatile var amount3d = 0.5f    // 3D intensity 0..1
    @Volatile var depth8d = 0.8f     // 8D intensity 0..1 (how far the sound is pushed around the head)
    @Volatile var dir = 1f           // 8D direction: 1 left to right, -1 right to left
    @Volatile var echo = false       // Echo: repeating delay with feedback
    @Volatile var echoMs = 400f
    @Volatile var echoFb = 0.45f
    @Volatile var echoMix = 0.3f
    @Volatile var night = false      // Night mode: gentle compressor that evens out loud and quiet parts
}

/**
 * 3D and 8D for earphones, done on the PCM stream (16-bit stereo) with float math.
 * 8D: the sound circles the head. Pan, a tiny inter-ear delay on the far ear, a darker far ear (head shadow) and a small front/back level cue.
 * 3D: wider stereo image with a little crosstalk and delay between the ears.
 * Output keeps headroom (-1.5 dB) and a soft limiter above 0.9, so it does not clip. When the mode is off the audio is copied untouched.
 */
class WavySpatialProcessor : BaseAudioProcessor() {
    private var rate = 44100
    private var phase = 0.0
    private var dl = FloatArray(128); private var dr = FloatArray(128); private var wp = 0; private var mask = 127
    private var lpL = 0f; private var lpR = 0f
    private var lastMode = 0
    private var env = 0f; private var gainS = 1f
    private var el = FloatArray(1); private var er = FloatArray(1); private var ep = 0; private var echoWas = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // Anything but 16-bit stereo (mono, 24-bit, float, surround) passes through untouched: NOT_SET makes this stage inactive instead of failing playback.
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) return AudioProcessor.AudioFormat.NOT_SET
        rate = inputAudioFormat.sampleRate
        var n = 128; while (n < rate / 400 + 8) n *= 2   // delay line long enough for the largest delay at this sample rate
        dl = FloatArray(n); dr = FloatArray(n); mask = n - 1; wp = 0
        el = FloatArray(rate + rate / 4); er = FloatArray(rate + rate / 4); ep = 0
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) { dl.fill(0f); dr.fill(0f); el.fill(0f); er.fill(0f); lpL = 0f; lpR = 0f }

    private fun limit(x: Float): Float {
        val a = abs(x)
        return if (a <= 0.9f) x else (if (x < 0f) -1f else 1f) * (0.9f + 0.1f * tanh((a - 0.9f) / 0.1f))
    }

    private fun tap(buf: FloatArray, delay: Float): Float {
        val d = delay.coerceIn(0f, (mask - 2).toFloat()); val i = d.toInt(); val f = d - i
        val a = buf[(wp - i) and mask]; val b = buf[(wp - i - 1) and mask]
        return a + (b - a) * f
    }

    private var w = 0f            // wet amount 0..1, ramps so switching on or off never clicks
    private var curMode = 1
    private var farL = 0f; private var farR = 0f; private var bk = 0f

    override fun queueInput(inputBuffer: ByteBuffer) {
        val n = inputBuffer.remaining()
        if (n == 0) return
        val out = replaceOutputBuffer(n)
        val mode = WavySpatial.mode
        if (mode != 0 && mode != curMode) { dl.fill(0f); dr.fill(0f); lpL = 0f; lpR = 0f; farL = 0f; farR = 0f; curMode = mode }
        val night = WavySpatial.night
        val boostG = WavySpatial.gain.coerceIn(1f, 2f)
        if (mode == 0 && w < 0.001f && !night && WavySpatial.gain <= 1.001f && !WavySpatial.echo) { w = 0f; out.put(inputBuffer); out.flip(); gainS = 1f; env = 0f; return }
        val inc = 2.0 * PI * WavySpatial.rotationHz.coerceIn(0.03f, 0.6f) / rate
        val itdMax = 0.00066f * rate          // about 0.66 ms, the largest delay between ears for a human head
        val k = 1f / 32768f
        val target = if (mode != 0) 1f else 0f
        val rampStep = 1f / (0.08f * rate)    // 80 ms fade in or out
        val amt3 = WavySpatial.amount3d.coerceIn(0f, 1f); val dep = WavySpatial.depth8d.coerceIn(0f, 1f)
        val echoOn = WavySpatial.echo
        if (echoOn && !echoWas) { el.fill(0f); er.fill(0f) }
        echoWas = echoOn
        val echoD = (WavySpatial.echoMs.coerceIn(40f, 900f) * rate / 1000f).toInt().coerceIn(1, el.size - 1)
        val echoFb = WavySpatial.echoFb.coerceIn(0f, 0.8f); val echoMix = WavySpatial.echoMix.coerceIn(0f, 0.6f)
        var i = 0
        val frames = n / 4
        while (i < frames) {
            val l = inputBuffer.short * k; val r = inputBuffer.short * k
            dl[wp and mask] = l; dr[wp and mask] = r
            w = if (w < target) minOf(target, w + rampStep) else maxOf(target, w - rampStep)
            var ol = l; var or = r
            if (w > 0f) {
                if (curMode == 2) {
                    // 8D: the instruments travel round the head while the vocal stays on one side, which is what makes it
                    // read as "8D" instead of the whole song swinging from ear to ear. The mix is split into a centre
                    // (vocals, bass, kick) and the sides (instruments, reverb): the centre is held on the right with a
                    // slow sway, the sides orbit with constant power, a darker far ear (head shadow) and no steps.
                    val th = phase; phase += inc * WavySpatial.dir; if (phase > 2 * PI) phase -= 2 * PI; if (phase < 0.0) phase += 2 * PI
                    val p = sin(th).toFloat(); val front = cos(th).toFloat()
                    val centre = (l + r) * 0.5f; val side = (l - r) * 0.5f
                    // vocal: right of centre, breathing a little with the orbit but never crossing over
                    val vPan = (0.5f + (0.10f + 0.12f * sin(th * 0.5).toFloat()) * dep).coerceIn(0.5f, 0.78f)
                    val vL = centre * (1f - vPan); val vR = centre * vPan
                    // instruments: continuous circular pan, equal power, so the level never dips as it passes
                    val ang = (p * dep + 1f) * (PI.toFloat() / 4f)
                    val gL = cos(ang) * 1.4142f; val gR = sin(ang) * 1.4142f
                    // a mono track has no sides: a little centre rides along so it still moves instead of going silent
                    val ins = side * 2f + centre * 0.35f
                    // head shadow: the ear on the far side loses treble as the sound swings away
                    val aL = 1f - 0.70f * dep * maxOf(p, 0f); val aR = 1f - 0.70f * dep * maxOf(-p, 0f)
                    farL += (ins * gL - farL) * aL; farR += (ins * gR - farR) * aR
                    // behind the head: both ears soften a touch and lean on the average
                    val ab = 1f - 0.35f * dep * maxOf(-front, 0f); bk += ((farL + farR) * 0.5f - bk) * ab
                    val soft = maxOf(-front, 0f) * 0.35f * dep
                    val iL = farL * (1f - soft) + bk * soft; val iR = farR * (1f - soft) + bk * soft
                    // instruments sit a little under the vocal so the words stay in front
                    val insLvl = 0.78f + 0.10f * (1f - dep)
                    var wl = vL + iL * insLvl; var wr = vR + iR * insLvl
                    // depth blends the effect in, so 0 is the untouched song and 1 is the full orbit
                    val blend = 0.35f + 0.65f * dep
                    ol = l + (wl - l) * blend; or = r + (wr - r) * blend
                } else {
                    // 3D: wider stereo. The centre (vocals, bass) stays as mixed, only the sides open up. Strength follows the slider.
                    val m = (l + r) * 0.5f; val s = (l - r) * 0.5f
                    val g = 1f + 1.1f * amt3
                    ol = m + s * g; or = m - s * g
                    val comp = 1f / (1f + 0.18f * amt3); ol *= comp; or *= comp
                }
                ol = l + (ol - l) * w; or = r + (or - r) * w
            }
            wp = (wp + 1) and mask
            if (night) {
                val pk = maxOf(abs(ol), abs(or))
                env = if (pk > env) env + (pk - env) * 0.02f else env + (pk - env) * 0.0004f   // fast attack, slow release
                val tgt = if (env > 0.3f) (0.3f + (env - 0.3f) / 3f) / env else 1f           // 3:1 above 0.3
                gainS += (tgt - gainS) * 0.01f
                ol *= gainS * 1.15f; or *= gainS * 1.15f
            }
            if (echoOn) {
                // Echo: the repeats bounce between the ears (ping-pong), each repeat quieter by the feedback amount.
                val rp = ((ep - echoD) % el.size + el.size) % el.size
                val xl = el[rp]; val xr = er[rp]
                el[ep] = ol + xr * echoFb; er[ep] = or + xl * echoFb
                ep = (ep + 1) % el.size
                ol += xl * echoMix; or += xr * echoMix
            }
            val trim = 1f - 0.05f * w
            out.putShort((limit(ol * boostG * trim) * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            out.putShort((limit(or * boostG * trim) * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            i++
        }
        out.flip()
    }

    private fun tapMono(a: FloatArray, b: FloatArray, delay: Float) = (tap(a, delay) + tap(b, delay)) * 0.5f
}
