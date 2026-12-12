// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown

/** How the phone is tilted, -1..1 on each axis, from the accelerometer. Glass highlights slide with it, like light moving across curved glass. Only listens while the app is on screen, and never when Reduce animations is on or the slow-frame cutoff has fired. */
object Tilt {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
    private var lastAt = 0L
    private var fx = 0f; private var fy = 0f
    val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            // low-pass so hand tremor does not shimmer, and update at most about 15 times a second with a dead band so a still phone redraws nothing
            fx += (e.values[0] / 9.8f - fx) * 0.15f; fy += (e.values[1] / 9.8f - fy) * 0.15f
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAt < 66) return
            val nx = fx.coerceIn(-1f, 1f); val ny = fy.coerceIn(-1f, 1f)
            if (kotlin.math.abs(nx - x) > 0.03f || kotlin.math.abs(ny - y) > 0.03f) { x = nx; y = ny; lastAt = now }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }
    val active get() = !Reduce.on && LensBudget.allowed && !PerfProfile.softGfx
}

/** Starts listening for tilt while the root is composed and the effects are allowed. */
@Composable
fun WatchTilt() {
    val ctx = LocalContext.current
    val on = Tilt.active
    DisposableEffect(on) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val s = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (on && sm != null && s != null) sm.registerListener(Tilt.listener, s, SensorManager.SENSOR_DELAY_UI)
        onDispose { try { sm?.unregisterListener(Tilt.listener) } catch (_: Exception) {} }
    }
}

/** Where the finger last touched down (root coordinates) and when, so a sheet can grow out of the thing that was tapped. */
object TapOrigin {
    @Volatile var at = Offset.Zero
    @Volatile var time = 0L
    fun fresh() = android.os.SystemClock.uptimeMillis() - time < 1500
}

fun Modifier.trackTap(): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        TapOrigin.at = d.position; TapOrigin.time = android.os.SystemClock.uptimeMillis(); Diag.noteTap()
    }
}

/** Average brightness of what sits behind the glass, 0 (black) to 1 (white). The default backdrop is near black; a custom wallpaper sets it from its pixels. Shadows get stronger over brighter backdrops. */
object BackdropLuma {
    @Volatile var v = 0.08f
    fun measure(b: android.graphics.Bitmap) {
        try {
            val s = android.graphics.Bitmap.createScaledBitmap(b, 12, 12, true)
            var sum = 0f
            for (x in 0 until 12) for (y in 0 until 12) { val p = s.getPixel(x, y); sum += (0.2126f * android.graphics.Color.red(p) + 0.7152f * android.graphics.Color.green(p) + 0.0722f * android.graphics.Color.blue(p)) / 255f }
            v = (sum / 144f).coerceIn(0f, 1f)
        } catch (_: Throwable) {}
    }
}
