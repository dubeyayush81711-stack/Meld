// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.composed
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.metrolist.music.R

const val WAVY_BUILD = "t-616"
const val WAVY_VERSION = "0.1"

/** Highest release this build was shipped as. Bump to the release number before cutting each release; the in-app updater compares against this, not the dev number. */
const val WAVY_SHIP = 327

object W {
    val Pink get() = Theming.cur().accent
    val Pink2 get() = Theming.cur().accent
    val Violet get() = Theming.cur().accent2
    val Bg get() = Theming.cur().bg
    val Bg2 = Color(0xFF0D0D10)
    val Card get() = Theming.cur().card
    val Base get() = Theming.cur().base
    val Maroon = Color(0xFF3B0C20)
    val Dim = Color(0xFFA9A3B3)
    val Grad get() = Brush.linearGradient(listOf(Theming.cur().accent, Theming.cur().accent2))
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Figtree = FontFamily(
    *listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
        Font(R.font.figtree, w, variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w.weight)))
    }.toTypedArray()
)

/**
 * Anton (SIL OFL, bundled with its licence in assets/licenses): the heavy condensed uppercase face the new
 * onboarding and set screens are drawn in. It has one weight, so every display style uses Regular and leans on
 * size and tracking instead.
 */
val Anton = FontFamily(Font(R.font.anton_regular, FontWeight.Normal))

val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

/** Inter (OFL, bundled): the closest free family to the iPhone music-app look Ayush asked for (Dec 4) - clean grotesque,
 *  tight bold titles, calm grey secondary rows. Apple's own font cannot be bundled on Android, and no company name shows in the app. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Fixed-width digits for clocks and counters so numbers do not jitter as they change. */
fun tn(st: TextStyle) = st.copy(fontFeatureSettings = "tnum")

fun ts(size: Int, weight: FontWeight = FontWeight.Normal, color: Color = Color.White) =
    TextStyle(fontFamily = Theming.family(), fontSize = (size * 0.92f).sp, fontWeight = weight, color = color, lineHeight = (size * 0.92f * 1.25f).sp)

/** On wide landscape screens (tablets) the glass fills and rims get stronger so the effect reads without hardware blur (Ayush: glass looked flat on his API-30 tablet). Portrait and phones never touch this. */
object GlassBoost { var on by androidx.compose.runtime.mutableStateOf(false) }
private fun gb(a: Float): Float = (a * if (GlassBoost.on) 1.7f else 1f).coerceAtMost(0.34f)

/** Liquid-glass surface: clear fill that is lighter at the top-left, a rim that catches light on the top-left and bounces it back at the bottom-right, a thin highlight just under the top edge and a faint glow at the bottom. No blur, so it stays cheap in lists. */
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape, strength: Float = 1f): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = gb(0.09f) * strength), Color.White.copy(alpha = gb(0.02f) * strength), Color.White.copy(alpha = gb(0.05f) * strength))))
    .drawBehind {
        val w = size.width; val h = size.height
        // a hairline of light just under the top edge, like light bending into a curved rim instead of a flat white finish
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = gb(0.11f) * strength), Color.Transparent), startX = w * 0.18f, endX = w * 0.82f), Offset(w * 0.18f, 2.dp.toPx()), Offset(w * 0.82f, 2.dp.toPx()), strokeWidth = 1.5.dp.toPx())
        // soft shade where the edge curves away at the bottom, so the rim reads as a lens, not paint
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.10f * strength)), startY = h * 0.72f, endY = h))
        // a soft specular spot that slides with the phone's tilt, like light moving over curved glass
        if (Tilt.active) drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.11f * strength), Color.Transparent), center = Offset(w * (0.5f + 0.4f * Tilt.x), h * (0.25f + 0.2f * Tilt.y)), radius = maxOf(w, h) * 0.55f))
    }
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.02f), Color.White.copy(alpha = 0.06f))), shape)
    .liquidPress()

/** Grid columns that grow with the screen width: 2 on phones, more on wide and tablet screens. */
fun gridCols(widthDp: Int): Int = when { widthDp >= 840 -> 4; widthDp >= 560 -> 3; else -> 2 }

/** The screen content, recorded once into a layer, so glass sitting above it can show its own magnified copy. */
val LocalLensSource = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.graphics.layer.GraphicsLayer?> { null }

/** Concave-mirror glass: what is behind the glass shows again inside it, enlarged around the glass's centre, so it reads as a bulging lens instead of frosted paper. Uses a clipped backdrop replay with an 18 dp blur. Needs a source from [LocalLensSource], otherwise it does nothing. */
fun Modifier.lensMagnify(shape: androidx.compose.ui.graphics.Shape, zoom: Float = 1.18f): Modifier = this.composed {
    val src = LocalLensSource.current
    val replay = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.toPx() }
    // API 30 leaks the replayed layer's nodes into accessibility (TalkBack and UI dumps see a mirrored copy); the lens needs API 31 blur anyway, so fall back to plain glass below it.
    if (src == null || !LensBudget.allowed || android.os.Build.VERSION.SDK_INT < 31) this else {
        var origin by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
        this.clip(shape)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .drawBehind {
                replay.renderEffect = if (CanBlur) androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Clamp) else null
                replay.record {
                withTransform({
                    scale(zoom, zoom, pivot = Offset(size.width / 2f, size.height / 2f))
                    translate(-origin.x, -origin.y)
                }) { drawLayer(src) }
                // the two ends curve harder than the middle: a narrow band there is enlarged much more, which gives the bulging rim of a concave lens
                val band = minOf(size.height * 0.55f, size.width / 3f)
                for (end in 0..1) {
                    val l = if (end == 0) 0f else size.width - band
                    clipRect(l, 0f, l + band, size.height) {
                        withTransform({
                            scale(zoom * 1.45f, zoom * 1.45f, pivot = Offset(if (end == 0) 0f else size.width, size.height / 2f))
                            translate(-origin.x, -origin.y)
                        }) { drawLayer(src) }
                    }
                }
                }
                drawLayer(replay)
            }
    }
}

/** Stop the optional lens for this session after sustained slow frames. No timers or work when disabled. */
object LensBudget { var allowed by androidx.compose.runtime.mutableStateOf(true) }

@Composable
fun WatchLensBudget() {
    androidx.compose.runtime.LaunchedEffect(GlassBlur.full, Reduce.on) {
        if (!GlassBlur.active || !CanBlur || !LensBudget.allowed) return@LaunchedEffect
        kotlinx.coroutines.delay(2500)
        var prev = 0L; var slow = 0; var samples = 0; var bad = 0
        while (LensBudget.allowed) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            if (prev != 0L) {
                val gap = now - prev
                // a gap over 250 ms is the screen sitting idle, not slow drawing
                if (gap in 40_000_001L..250_000_000L) slow++
                if (++samples >= 90) {
                    bad = if (slow >= 45) bad + 1 else 0
                    if (bad >= 3) LensBudget.allowed = false
                    slow = 0; samples = 0
                }
            }
            prev = now
        }
    }
}

/** The navbar's own glass, as it looked in build 270: lighter top-left fill, bright rim that catches light and bounces back, thin highlight under the top edge. */
fun Modifier.glassClassic(shape: androidx.compose.ui.graphics.Shape, strength: Float = 1f): Modifier = this
    .clip(shape)
    .background(Brush.linearGradient(listOf(Color.White.copy(alpha = gb(0.18f) * strength), Color.White.copy(alpha = gb(0.07f) * strength), Color.White.copy(alpha = gb(0.11f) * strength))))
    .drawBehind {
        val w = size.width; val h = size.height
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.42f * strength), Color.Transparent), startX = w * 0.1f, endX = w * 0.9f), Offset(w * 0.1f, 1.5.dp.toPx()), Offset(w * 0.9f, 1.5.dp.toPx()), strokeWidth = 1.dp.toPx())
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.07f * strength)), startY = h * 0.6f, endY = h))
    }
    .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.10f))), shape)

/** For dialogs and pop-ups: a dialog sits in its own window with nothing blurred behind it, so a see-through glass lets the screen show through the text. Same rim as glass, solid fill. */
fun Modifier.glassSolid(shape: androidx.compose.ui.graphics.Shape): Modifier = this.composed {
    // dialogs rise in from below with a small spring and a touch of scale, instead of just appearing
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { shown = true }
    val t by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = 300f), label = "pop")
    val box = androidx.compose.runtime.remember { floatArrayOf(0f, 0f, 1f, 1f) }
    val fromTap = androidx.compose.runtime.remember { TapOrigin.fresh() && !Reduce.on }   // decided once, when the dialog opens
    this.onGloballyPositioned { c -> val p = c.positionInWindow(); box[0] = p.x; box[1] = p.y; box[2] = c.size.width.toFloat().coerceAtLeast(1f); box[3] = c.size.height.toFloat().coerceAtLeast(1f) }
        .graphicsLayer {
            alpha = t.coerceIn(0f, 1f)
            if (fromTap) {
                // opens out of the tapped control: scale from the touch point as seen from the dialog
                translationY = (1f - t) * 16.dp.toPx(); val k = 0.8f + 0.2f * t; scaleX = k; scaleY = k
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(((TapOrigin.at.x - box[0]) / box[2]).coerceIn(0f, 1f), ((TapOrigin.at.y - box[1]) / box[3]).coerceIn(-0.5f, 1.5f))
            } else { translationY = (1f - t) * 56.dp.toPx(); val k = 0.94f + 0.06f * t; scaleX = k; scaleY = k }
        }
        .clip(shape)
        // same tint, top sheen, tilt highlight and rim as the glass sheets; a dialog window cannot blur the screen, so the fill is firmer
        .background(Color(0xF2121212))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), endY = 420f))
        .drawBehind { if (Tilt.active) drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.09f), Color.Transparent), center = Offset(size.width * (0.5f + 0.4f * Tilt.x), size.height * (0.12f + 0.1f * Tilt.y)), radius = size.width * 0.7f)) }
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.02f))), shape)
        .liquidPress()
}

/** Real blur needs Android 12 (API 31) RenderEffect. Below that the glass pieces fall back to a firmer tint. */
val CanBlur: Boolean = android.os.Build.VERSION.SDK_INT >= 31

val LocalSheetHaze = androidx.compose.runtime.compositionLocalOf<dev.chrisbanes.haze.HazeState?> { null }

/** Bottom sheets: real blur of what is behind them when a blur source is provided, with a strong dark tint so text stays readable. */
fun Modifier.glassPanel(shape: androidx.compose.ui.graphics.Shape): Modifier = this.composed {
    val h = LocalSheetHaze.current
    val blur = h != null && GlassBlur.full
    // real blur needs Android 12 (API 31) RenderEffect; below that the sheet is nearly opaque so nothing behind it shows through unreadably
    val frosted = blur && CanBlur
    // the sheet rises with a soft spring, like liquid settling, instead of snapping in
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { shown = true }
    val rise by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 320f), label = "rise")
    val box = androidx.compose.runtime.remember { floatArrayOf(0f, 0f, 1f, 1f) }   // left, top, width, height in root coordinates
    this.onGloballyPositioned { c -> val p = c.positionInRoot(); box[0] = p.x; box[1] = p.y; box[2] = c.size.width.toFloat().coerceAtLeast(1f); box[3] = c.size.height.toFloat().coerceAtLeast(1f) }
        // the sheet grows out of the thing that was just tapped: its scale origin is the tap point seen from the sheet, falling back to the bottom edge when nothing was tapped
        .graphicsLayer {
            val r = rise.coerceIn(0f, 1f)
            val tapped = TapOrigin.fresh() && !Reduce.on
            val ox = if (tapped) ((TapOrigin.at.x - box[0]) / box[2]).coerceIn(0f, 1f) else 0.5f
            val oy = if (tapped) ((TapOrigin.at.y - box[1]) / box[3]).coerceIn(-0.4f, 1f) else 1f
            translationY = (1f - r) * (if (tapped) 24.dp.toPx() else 90.dp.toPx()); alpha = r
            val k = (if (tapped) 0.82f else 0.96f) + (if (tapped) 0.18f else 0.04f) * r; scaleX = k; scaleY = k
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(ox, oy)
        }   // grows out of the tapped element like a bubble opening, not a plain slide
        // shadow follows the backdrop: darker and wider over a bright wallpaper, barely there on near black
        .then(if (Reduce.on) Modifier else Modifier.shadow((10 + 22 * BackdropLuma.v).dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.35f + 0.5f * BackdropLuma.v), spotColor = Color.Black.copy(alpha = 0.35f + 0.5f * BackdropLuma.v)))
        .clip(shape)
        .then(if (blur) Modifier.hazeBlur(input = dev.chrisbanes.haze.HazeInput.Sources(h!!), style = dev.chrisbanes.haze.blur.HazeBlurStyle { blurRadius(32.dp) }) else Modifier)
        // without the optional full blur the sheet is a see-through tinted glass (the screen behind shows faintly) with a light sheen at the top, not a flat solid
        .background(if (frosted) Color(0xB3121212) else if (blur) Color(0xF2121212) else GlassSheet.copy(alpha = 0.88f))
        .then(if (frosted) Modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent), endY = 600f)) else Modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), endY = 420f)))
        .drawBehind { if (Tilt.active) drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.09f), Color.Transparent), center = Offset(size.width * (0.5f + 0.4f * Tilt.x), size.height * (0.12f + 0.1f * Tilt.y)), radius = size.width * 0.7f)) }
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.02f))), shape)
}

/** True while a main list or pager is being scrolled, so the bottom bar can drift apart and float like the reference. */
object UiScroll { var busy by androidx.compose.runtime.mutableStateOf(false) }

/** Feeds one list or pager's scroll state into [UiScroll]; resets when the screen leaves. */
@Composable
fun WatchScroll(scrolling: Boolean) {
    androidx.compose.runtime.LaunchedEffect(scrolling) { UiScroll.busy = scrolling }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { UiScroll.busy = false } }
}

/** App-wide sheet host rendered at the root, so menus frost the real screen instead of living in a Dialog window that cannot blur. */
object SheetHost {
    var content by androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null)
    var owner by androidx.compose.runtime.mutableIntStateOf(0)
}

/** Shows [sheet] at the app root while this stays composed. [dismiss] removes it; [onGone] runs then, so callers can reset their own state. */
/** One place for the haptic-feedback setting: every tap/hold vibration in the app goes through here. */
fun hapticTick(h: androidx.compose.ui.hapticfeedback.HapticFeedback, type: androidx.compose.ui.hapticfeedback.HapticFeedbackType = androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) { if (S.b("beh_haptics", true)) h.performHapticFeedback(type) }

@Composable
fun ShowSheet(onGone: () -> Unit = {}, sheet: @Composable (dismiss: () -> Unit) -> Unit) {
    val id = androidx.compose.runtime.remember { ++SheetHost.owner }
    val cur = androidx.compose.runtime.rememberUpdatedState(sheet)
    androidx.compose.runtime.DisposableEffect(Unit) {
        SheetHost.owner = id
        SheetHost.content = { cur.value { if (SheetHost.owner == id) SheetHost.content = null; onGone() } }
        onDispose { if (SheetHost.owner == id) SheetHost.content = null }
    }
}

val GlassSheet: Color get() = Theming.cur().sheet
val GlassBar = Color(0x99111B21)

/** Midnight canvas with three drifting liquid orbs and a diagonal sheen, same as the glass design background. */
@Composable
fun Backdrop(modifier: Modifier = Modifier.fillMaxSize(), streaks: Boolean = true, tint: Color = Color(0xFF131316), content: @Composable BoxScope.() -> Unit) {
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "orbs")
    val p1 by (if (Reduce.on) androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.35f) } else tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(14000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "o1"))
    val p2 by (if (Reduce.on) androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.5f) } else tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(19000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "o2"))
    val p3 by (if (Reduce.on) androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.65f) } else tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(23000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "o3"))
    Box(modifier.background(W.Bg)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = minOf(size.height, w * 2.2f)
            fun orb(c: Color, cx: Float, cy: Float, r: Float) = drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0.34f * c.alpha), Color.Transparent), center = Offset(cx, cy), radius = r), r, Offset(cx, cy))
            orb(Color(0xFFFF2E54).copy(alpha = 0.50f), w * (0.15f + 0.55f * p1), h * (0.12f + 0.25f * p2), w * 0.62f)
            orb(Color(0xFF10B981).copy(alpha = 0.36f), w * (0.85f - 0.55f * p2), h * (0.45f + 0.2f * p3), w * 0.66f)
            orb(Color(0xFFFBBF24).copy(alpha = 0.34f), w * (0.2f + 0.6f * p3), h * (0.78f - 0.2f * p1), w * 0.60f)
            drawRect(Brush.linearGradient(0.16f to Color.Transparent, 0.33f to Color(0x0EFFFFFF), 0.48f to Color(0x04FFFFFF), 0.66f to Color(0x0BFFFFFF), 0.84f to Color.Transparent, start = Offset(0f, 0f), end = Offset(w, size.height)))
        }
        content()
    }
}

/** Highest-resolution square art: Google-hosted covers accept a size suffix, so ask for a large square. */
fun hiRes(u: String?): String? {
    if (u == null) return null
    if ((u.contains("googleusercontent.com") || u.contains("ggpht.com")) && u.contains("=")) {
        // Save data (Settings > Data-saving) loads artwork at half resolution.
        val w = if (S.b("datasaver_on")) 544 else Perf.imageWidth
        val sz = "w" + w + "-h" + w
        return u.substringBeforeLast("=") + "=" + sz + "-l90-rj"
    }
    return u
}

/** Tiny art for blurred backdrops: the GPU stretch softens it for free, no live blur pass. */
