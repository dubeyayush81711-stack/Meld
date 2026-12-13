// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The gate: the artwork the app opens on, once.
 *
 * The picture is the screen: drawn edge to edge, cropped to fill (never stretched), and the whole screen is the
 * button. A tap splits the picture down the middle and the two halves slide apart, which is the app opening. The
 * picture already carries its words, so the only thing drawn over it is a working SKIP INTRO pill placed exactly
 * over the printed one, in the artwork's own colours, so the printed one never shows twice.
 *
 * The image is decoded once at the size it will be shown at (never the full 3900 px source, which would be a
 * hundred megabytes of bitmap on a small phone) and kept, so a replay is instant.
 */
object Gate {
    /** Which part of the artwork the printed pill occupies, as a fraction of the picture. */
    const val PILL_L = 0.35f
    const val PILL_R = 0.66f
    const val PILL_T = 0.915f
    const val PILL_B = 0.972f

    /** The artwork's own pixel size, the reference for every fraction above. */
    const val IMG_W = 975f
    const val IMG_H = 1613f

    private var cached: Bitmap? = null

    /** True the first time the app is opened on this phone, and again after "Replay intro". */
    fun shouldShow(): Boolean = !S.b("gate_seen_v1", false)

    fun seen() = S.put("gate_seen_v1", true)

    /** Asks the gate to open again from Settings; the app watches this counter. */
    private val replayState = androidx.compose.runtime.mutableIntStateOf(0)
    val replay: Int get() = replayState.value
    fun replayNow() { S.put("gate_seen_v1", false); replayState.value = replayState.value + 1 }

    /** The artwork, decoded to about one and a half screens so it stays sharp without eating the heap. */
    fun image(ctx: android.content.Context, w: Int, h: Int): ImageBitmap? {
        cached?.let { return it.asImageBitmap() }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.assets.open("gate.jpg").use { BitmapFactory.decodeStream(it, null, bounds) }
            val target = max(w, h) * 3 / 2
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
            val dec = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888   // RGB_565 would band the gold and the green
            }
            val bmp = ctx.assets.open("gate.jpg").use { BitmapFactory.decodeStream(it, null, dec) }
            cached = bmp
            bmp?.asImageBitmap()
        } catch (e: Exception) { null }
    }
}

@Composable
fun GateScreen(onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val ink = Color(0xFF070707)
    val hap = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current
    val lite = PerfProfile.lite || Reduce.on
    var leaving by remember { mutableStateOf(false) }
    val split = remember { Animatable(0f) }
    val pillPress = remember { MutableInteractionSource() }
    val pillPressed by pillPress.collectIsPressedAsState()
    val wholePress = remember { MutableInteractionSource() }

    // the picture is drawn edge to edge, so the bars go away while it is on screen and come back after it
    DisposableEffect(Unit) {
        val act = view.context as? Activity
        try {
            if (act != null) androidx.core.view.WindowCompat.getInsetsController(act.window, view).apply {
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } catch (e: Exception) { }
        onDispose {
            try {
                if (act != null) androidx.core.view.WindowCompat.getInsetsController(act.window, view)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } catch (e: Exception) { }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink)) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val img = remember(wPx, hPx) { Gate.image(ctx, wPx.roundToInt(), hPx.roundToInt()) }

        // until the picture is ready the screen is the same ink with the same pink glow, so there is no flash
        if (img == null) { Box(Modifier.fillMaxSize().drawBehindPinkBloom()); return@BoxWithConstraints }

        // cover: fill the screen and crop what does not fit, never stretch
        val scale = max(wPx / Gate.IMG_W, hPx / Gate.IMG_H)
        val dw = Gate.IMG_W * scale
        val dh = Gate.IMG_H * scale
        val dx = (wPx - dw) / 2f
        val dy = (hPx - dh) / 2f
        val dstOffset = IntOffset(dx.roundToInt(), dy.roundToInt())
        val dstSize = IntSize(dw.roundToInt(), dh.roundToInt())

        val open: () -> Unit = {
            if (!leaving) {
                leaving = true
                hap.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    // a slow phone gets a plain fade: two sliding halves there cost more than they give
                    split.animateTo(1f, tween(if (lite) 260 else 420, easing = FastOutSlowInEasing))
                    Gate.seen()
                    onOpen()
                }
            }
        }

        Box(
            Modifier.fillMaxSize()
                .clickable(interactionSource = wholePress, indication = null) { open() }
        ) {
            Canvas(Modifier.fillMaxSize().alpha(if (lite) 1f - split.value else 1f)) {
                if (lite) {
                    drawImage(img, dstOffset = dstOffset, dstSize = dstSize)
                } else {
                    val half = wPx / 2f
                    val shift = wPx * 0.55f * split.value
                    clipRect(0f, 0f, half, hPx) { translate(-shift, 0f) { drawImage(img, dstOffset = dstOffset, dstSize = dstSize) } }
                    clipRect(half, 0f, wPx, hPx) { translate(shift, 0f) { drawImage(img, dstOffset = dstOffset, dstSize = dstSize) } }
                }
            }

            // a working SKIP INTRO exactly over the printed one, in the artwork's own colours
            val pwPx = (Gate.PILL_R - Gate.PILL_L) * dw
            val phPx = (Gate.PILL_B - Gate.PILL_T) * dh
            val pxPx = dx + Gate.PILL_L * dw
            val pyPx = dy + Gate.PILL_T * dh
            Box(
                Modifier.offset { IntOffset(pxPx.roundToInt(), pyPx.roundToInt()) }
                    .size(with(density) { pwPx.toDp() }, with(density) { phPx.toDp() })
                    .clip(RoundedCornerShape(50))
                    .background(if (pillPressed) Color(0xFFE7D6A8) else Color(0xFFF4E8C8))
                    .border(1.5.dp, Color(0xFFC6A75A), RoundedCornerShape(50))
                    .clickable(interactionSource = pillPress, indication = null) {
                        if (!leaving) { leaving = true; hap.performHapticFeedback(HapticFeedbackType.LongPress); Gate.seen(); onOpen() }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "SKIP INTRO",
                    style = TextStyle(
                        fontFamily = FontFamily.Serif,
                        fontSize = with(density) { (phPx * 0.34f).toSp() },
                        letterSpacing = 2.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF2B2A14),
                    )
                )
            }
        }
    }
}
