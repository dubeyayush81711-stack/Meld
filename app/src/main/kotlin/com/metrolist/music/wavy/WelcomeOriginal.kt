// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.wavy.music.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.cos

/* Native (Compose) conversion of the welcome.html and login.html reference. All sizes are in "cqw" (1/100 of the screen-box width), exactly like his CSS. */

private fun rgba(r: Int, g: Int, b: Int, a: Float) = Color(r / 255f, g / 255f, b / 255f, a)
private val EaseC = CubicBezierEasing(.25f, .1f, .25f, 1f)
private val EaseIO = CubicBezierEasing(.42f, 0f, .58f, 1f)
private val EaseOut = CubicBezierEasing(0f, 0f, .58f, 1f)
private val UpE = CubicBezierEasing(.2f, .8f, .2f, 1f)
internal val PoppinsBI = FontFamily(Font(R.font.poppins_bold_italic, FontWeight.Bold, FontStyle.Italic))

private fun prog(t: Float, delay: Float, dur: Float, e: Easing = EaseC): Float = if (t < delay) 0f else e.transform(((t - delay) / dur).coerceIn(0f, 1f))
private fun ping(t: Float, delay: Float, cycle: Float, e: Easing = EaseIO): Float {
    if (t < delay) return 0f
    val x = ((t - delay) % cycle) / cycle
    return if (x < .5f) e.transform(x * 2f) else e.transform((1f - x) * 2f)
}
private fun lin(t: Float, delay: Float, cycle: Float): Float = if (t < delay) -1f else ((t - delay) % cycle) / cycle

private class Cq(val u: Float, val d: Density, val w: Float, val h: Float) {
    fun dp(x: Float): Dp = with(d) { (x * u).toDp() }
    fun sp(x: Float): TextUnit = with(d) { (x * u).toSp() }
    fun spPx(px: Float): TextUnit = with(d) { px.toSp() }
}

private fun Modifier.at(c: Cq, x: Float, y: Float) = offset { IntOffset((x * c.u).roundToInt(), (y * c.u).roundToInt()) }
private fun Modifier.sz(c: Cq, w: Float, h: Float) = requiredSize(c.dp(w), c.dp(h))
private fun Modifier.upIn(c: Cq, tt: () -> Float, delay: Float, dur: Float = .8f) = graphicsLayer {
    val p = prog(tt(), delay, dur, UpE); alpha = p; translationY = (1f - p) * 5f * c.u
}

private fun cssLinear(angle: Float, w: Float, h: Float, ox: Float, oy: Float, vararg stops: Pair<Float, Color>): Brush {
    val a = Math.toRadians(angle.toDouble())
    val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
    val len = abs(w * dx) + abs(h * dy)
    val cx = ox + w / 2f; val cy = oy + h / 2f
    return Brush.linearGradient(colorStops = stops, start = Offset(cx - dx * len / 2f, cy - dy * len / 2f), end = Offset(cx + dx * len / 2f, cy + dy * len / 2f))
}
private fun DrawScope.vGrad(vararg stops: Pair<Float, Color>) = Brush.verticalGradient(colorStops = stops, startY = 0f, endY = size.height)

/** Soft outer shadow approximated with stacked rounded rects. */
private fun DrawScope.softShadow(r: Rect, rad: Float, blur: Float, color: Color, dy: Float = 0f) {
    val n = 7
    for (i in 0 until n) {
        val f = (i + 1f) / n
        val g = blur * (1f - f * .9f)
        drawRoundRect(color.copy(alpha = color.alpha * .22f * (1f / (n * .55f)) * 3f / n * (n - i) / n * 2f), Offset(r.left - g, r.top - g + dy), Size(r.width + 2 * g, r.height + 2 * g), CornerRadius(rad + g))
    }
}
private fun DrawScope.ellipseGlow(cx: Float, cy: Float, rx: Float, ry: Float, vararg stops: Pair<Float, Color>) {
    withTransform({ scale(1f, ry / rx, Offset(cx, cy)) }) {
        drawCircle(Brush.radialGradient(colorStops = stops, center = Offset(cx, cy), radius = rx), rx, Offset(cx, cy))
    }
}

@Composable
private fun CqStage(ratio: Float, content: @Composable BoxScope.(Cq, () -> Float) -> Unit) {
    val d = LocalDensity.current
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val t0 = withFrameMillis { it }
        while (true) withFrameMillis { clock.longValue = it - t0 }
    }
    val hold = remember { floatArrayOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0B0508), Color(0xFF140611), Color(0xFF070708))))) {
        val wPx = constraints.maxWidth.toFloat()
        hold[0] = max(hold[0], constraints.maxHeight.toFloat())
        val hPx = hold[0]
        val aw = min(wPx, hPx * ratio); val ah = aw / ratio
        val c = Cq(aw / 100f, d, aw, ah)
        Box(Modifier.offset { IntOffset(((wPx - aw) / 2f).toInt(), ((hPx - ah) / 2f).toInt()) }
            .requiredSize(with(d) { aw.toDp() }, with(d) { ah.toDp() }).clipToBounds().background(Color(0xFF070708))) {
            content(c) { clock.longValue / 1000f }
        }
    }
}

@Composable
private fun fitPx(c: Cq, text: String, target: Float, family: FontFamily, weight: FontWeight, style: FontStyle = FontStyle.Normal, ls: Float = 0f): Float {
    val tm = rememberTextMeasurer()
    return remember(c.u, text) {
        val r = tm.measure(text, TextStyle(fontFamily = family, fontWeight = weight, fontStyle = style, fontSize = c.spPx(100f), letterSpacing = c.sp(ls)), softWrap = false, maxLines = 1)
        100f * target * c.u / r.size.width.toFloat()
    }
}

@Composable
private fun BgImage(c: Cq, tt: () -> Float) {
    Image(ImageBitmap.imageResource(R.drawable.wv_bg), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = Modifier.at(c, -3f, -3f).sz(c, 106f, 106f * c.h / c.w).graphicsLayer {
            val p = ping(tt(), 0f, 32f); val s = 1f + .06f * p
            scaleX = s; scaleY = s; translationX = -1f * c.u * p; translationY = 1f * c.u * p
        })
}

private class Pt(var x: Float, var y: Float, var r: Float, var v: Float, var ph: Float, var c: Int, var a: Float)

@Composable
private fun Particles(c: Cq, tt: () -> Float) {
    val w = c.w; val h = c.h; val s = w / 390f
    val rnd = remember { kotlin.random.Random(System.nanoTime()) }
    fun reset(p: Pt, init: Boolean) {
        p.x = rnd.nextFloat() * w; p.y = if (init) rnd.nextFloat() * h else h + 10f * s
        p.r = (rnd.nextFloat() * 1.6f + .6f) * s; p.v = (rnd.nextFloat() * .35f + .12f) * s
        p.ph = rnd.nextFloat() * 6.28f; p.c = if (rnd.nextFloat() < .6f) 0 else 1; p.a = rnd.nextFloat() * .5f + .35f
    }
    val pts = remember(w) { List(42) { Pt(0f, 0f, 0f, 0f, 0f, 0, 0f).also { reset(it, true) } } }
    val last = remember { floatArrayOf(0f) }
    val c0 = rgba(255, 70, 150, 1f); val c1 = rgba(170, 120, 255, 1f)
    Canvas(Modifier.fillMaxSize()) {
        val t = tt() * 1000f
        val dt = (t - last[0]).coerceIn(0f, 50f) / 16.667f; last[0] = t
        for (p in pts) {
            p.y -= p.v * dt; p.x += sin(t / 1500f + p.ph) * .25f * s * dt
            if (p.y < -10f * s) reset(p, false)
            val k = .6f + .4f * sin(t / 500f + p.ph)
            val col = if (p.c == 0) c0 else c1
            val ctr = Offset(p.x, p.y)
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = p.a * k), col.copy(alpha = 0f)), center = ctr, radius = p.r * 4f), p.r * 4f, ctr)
        }
    }
}

private fun DrawScope.streak(c: Cq, t: Float, top: Float, delay: Float, dur: Float, hgt: Float, a1: Float, a2: Float, ca: Float) {
    val q = lin(t, delay, dur); if (q < 0f) return
    val al = when { q < .15f -> a1 * q / .15f; q < .8f -> a1 + (a2 - a1) * (q - .15f) / .65f; else -> a2 * (1f - (q - .8f) / .2f) }
    val u = c.u
    val x0 = -60f * u; val y0 = top * u; val w = 60f * u; val hh = hgt * u
    withTransform({
        translate(200f * u * q, -115f * u * q)
        rotate(-30f, Offset(x0 + w / 2f, y0 + hh / 2f))
    }) {
        val br = Brush.horizontalGradient(listOf(Color.Transparent, rgba(255, 70, 160, ca * al), Color.Transparent), x0, x0 + w)
        drawRoundRect(br, Offset(x0, y0 - hh * .6f), Size(w, hh * 2.2f), CornerRadius(hh * 1.1f), alpha = .35f)
        drawRoundRect(br, Offset(x0, y0), Size(w, hh), CornerRadius(hh))
    }
}


/* ============================== WELCOME (tablet) ============================== */
@Composable
private fun WelcomeWide(onStart: () -> Unit) {
    val go by rememberUpdatedState(onStart)
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(leaving) { if (leaving) { delay(250); go() } }
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "wv")
    val bob by inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(5200, easing = EaseIO), androidx.compose.animation.core.RepeatMode.Reverse), label = "bob")
    val glowA by inf.animateFloat(0.55f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(3400, easing = EaseIO), androidx.compose.animation.core.RepeatMode.Reverse), label = "ga")
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF070708)).windowInsetsPadding(WindowInsets.systemBars)) {
        val land = maxWidth > maxHeight
        val stageH = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            ellipseGlow(size.width * (if (land) .27f else .5f), size.height * (if (land) .5f else .28f), size.width * .5f, size.height * .5f, 0f to rgba(200, 25, 110, .30f * glowA), 1f to Color.Transparent)
            ellipseGlow(size.width * .9f, size.height * .95f, size.width * .5f, size.height * .35f, 0f to rgba(140, 20, 150, .30f), 1f to Color.Transparent)
        }
        @Composable fun Hero(mod: Modifier) {
            Box(mod, contentAlignment = Alignment.Center) {
                // soft pink bloom behind the headphones and a floor shadow under them
                Canvas(Modifier.fillMaxSize()) {
                    ellipseGlow(size.width * .5f, size.height * .46f, size.width * .46f, size.height * .42f, 0f to rgba(255, 45, 120, .22f * glowA), .55f to rgba(150, 25, 150, .10f), 1f to Color.Transparent)
                    ellipseGlow(size.width * .5f, size.height * .93f, size.width * .28f, size.height * .035f, 0f to rgba(0, 0, 0, .75f), 1f to Color.Transparent)
                }
                val heroMod = Modifier.fillMaxHeight(if (land) .72f else .84f).aspectRatio(800f / 920f)
                    .graphicsLayer { translationY = -14f * bob; rotationZ = .8f * bob; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.radialGradient(0f to Color.Black, .8f to Color.Black, 1f to Color.Transparent, center = center, radius = size.minDimension / 2f), blendMode = BlendMode.DstIn)
                    }
                Image(ImageBitmap.imageResource(R.drawable.wv_hp2), null, heroMod, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
                Image(ImageBitmap.imageResource(R.drawable.wv_hpglow2), null, heroMod.graphicsLayer { alpha = glowA - .3f }, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
            }
        }
        @Composable fun Copy(mod: Modifier, compact: Boolean = false, tiny: Boolean = false) {
            // compact = landscape: shorter fonts/spacing so nothing clips, and the card scrolls as a
            // safety net so the Get Started button is always reachable (Ayush 5:36: text was clipped,
            // no way in).
            val wavySize = if (tiny) 26f else if (compact) 34f else 46f
            val headSize = if (tiny) 20f else if (compact) 26f else 40f
            val headLine = if (tiny) 26f else if (compact) 33f else 50f
            val subSize = if (tiny) 11f else if (compact) 13f else 17f
            val subLine = if (tiny) 16f else if (compact) 20f else 26f
            val padH = if (tiny) 22.dp else if (compact) 28.dp else 40.dp
            val padV = if (tiny) 12.dp else if (compact) 20.dp else 38.dp
            val sp1 = if (tiny) 6.dp else if (compact) 12.dp else 26.dp
            val sp2 = if (tiny) 6.dp else if (compact) 8.dp else 14.dp
            val sp3 = if (tiny) 10.dp else if (compact) 16.dp else 34.dp
            val btnH = if (tiny) 44.dp else if (compact) 50.dp else 62.dp
            Box(mod, contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 520.dp).padding(if (compact) 14.dp else 24.dp).glass(androidx.compose.foundation.shape.RoundedCornerShape(32.dp), 1.1f).verticalScroll(rememberScrollState()).padding(horizontal = padH, vertical = padV)) {
                    Row {
                        listOf("W" to (Color(0xFFFFF1F6) to Color(0xFFFFC4D9)), "a" to (Color(0xFFFFE0EC) to Color(0xFFFFA3C3)), "v" to (Color(0xFFFFC2D8) to W.Pink), "y" to (Color(0xFFFF9CC0) to Color(0xFFFF2F7D))).forEach { (ch, g) ->
                            Text(ch, style = TextStyle(brush = Brush.verticalGradient(listOf(g.first, g.second)), fontFamily = PoppinsBI, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = androidx.compose.ui.unit.TextUnit(wavySize, androidx.compose.ui.unit.TextUnitType.Sp)), softWrap = false)
                        }
                    }
                    Spacer(Modifier.height(sp1))
                    Text("Millions Of Songs\nWaiting For You.", style = TextStyle(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, fontSize = androidx.compose.ui.unit.TextUnit(headSize, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(headLine, androidx.compose.ui.unit.TextUnitType.Sp), color = Color.White))
                    Spacer(Modifier.height(sp2))
                    Text("Discover New Artists, Trending Tracks,\nAnd Playlists Made For You.", style = TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Normal, fontSize = androidx.compose.ui.unit.TextUnit(subSize, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(subLine, androidx.compose.ui.unit.TextUnitType.Sp), color = Color.White.copy(alpha = .8f)))
                    Spacer(Modifier.height(sp3))
                    Box(Modifier.fillMaxWidth().height(btnH).pressSwell().glass(androidx.compose.foundation.shape.RoundedCornerShape(50), 1.1f)
                        .clickable(enabled = !leaving, interactionSource = remember { MutableInteractionSource() }, indication = null) { leaving = true }
                        .padding(horizontal = 28.dp), contentAlignment = Alignment.CenterStart) {
                        Text("Get Started", style = ts(if (compact) 16 else 18, FontWeight.SemiBold))
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.wavy_next), null, Modifier.align(Alignment.CenterEnd).size(24.dp), tint = Color.White)
                    }
                }
            }
        }
        // Ayush Dec 4: landscape keeps the portrait structure - headphone art with the same bob/glow animation up top, the card below, centred; no side-by-side split
        // no outer scroll: the card scrolls itself when space is tight (a scrollable inside a scrollable crashes with infinite height)
        if (land) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            // phones rotated to landscape land here (widthDp >= 600) with a short stage: shrink the
            // hero and use the tiny copy tier so the whole card incl. Get Started fits on screen
            val short = stageH < 440.dp
            Hero(Modifier.height(stageH * (if (short) 0.26f else 0.40f)).fillMaxWidth())
            Copy(Modifier.weight(1f).fillMaxWidth().padding(bottom = 16.dp), compact = true, tiny = short)
        }
        else Column(Modifier.fillMaxSize()) { Hero(Modifier.weight(1f).fillMaxWidth()); Copy(Modifier.fillMaxWidth().padding(bottom = 16.dp)) }
    }
}

/* ============================== WELCOME ============================== */
@Composable
fun WelcomeUi(onStart: () -> Unit) {
    // tablets get their own layout (hero beside / above the text) instead of the phone canvas with black bars
    if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= Breakpoints.MEDIUM) { WelcomeWide(onStart); return }
    val scope = rememberCoroutineScope()
    val go by rememberUpdatedState(onStart)
    CqStage(1089f / 2307f) { c, tt ->
        val u = c.u
        BgImage(c, tt)
        // bgglow
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = ping(tt(), 0f, 5f) }) {
            ellipseGlow(size.width * .8f, size.height * .72f, size.width * .6f, size.height * .18f, 0f to rgba(200, 25, 110, .35f), 1f to Color.Transparent)
            ellipseGlow(size.width * .15f, size.height * .90f, size.width * .5f, size.height * .14f, 0f to rgba(140, 20, 150, .35f), 1f to Color.Transparent)
        }
        // fx: rings + streaks
        Canvas(Modifier.fillMaxSize()) {
            val t = tt()
            for (d in floatArrayOf(0f, 1.7f, 3.4f)) {
                val q = lin(t, d, 5f); if (q < 0f) continue
                val sc = .7f + 1.8f * EaseOut.transform(q)
                val al = if (q < .15f) .6f * EaseOut.transform(q / .15f) else .6f * (1f - EaseOut.transform((q - .15f) / .85f))
                val ctr = Offset(49.6f * u, 76f * u); val rad = 20f * u * sc
                drawCircle(rgba(255, 60, 150, .35f * al), rad, ctr, style = Stroke(3f * u))
                drawCircle(rgba(255, 80, 170, al), rad, ctr, style = Stroke(.3f * u))
                drawCircle(rgba(255, 60, 150, .25f * al), rad - 1.5f * u, ctr, style = Stroke(3f * u))
            }
            streak(c, t, 150f, 0f, 7f, 2f, .85f, .5f, .6f)
            streak(c, t, 110f, 2.4f, 9f, 1.4f, .85f, .5f, .6f)
            streak(c, t, 185f, 4.6f, 8f, 2f, .85f, .5f, .6f)
        }
        Particles(c, tt)
        // logo glow
        Canvas(Modifier.at(c, 11f, 18.5f).sz(c, 33f, 14f).graphicsLayer { alpha = ping(tt(), 1f, 3.4f) }) {
            ellipseGlow(size.width / 2f, size.height / 2f, size.width / 2f, size.height / 2f, 0f to rgba(255, 60, 130, .5f), 1f to Color.Transparent)
        }
        // logo
        Row(Modifier.at(c, 14.6f, 18.2f).graphicsLayer { alpha = prog(tt(), .15f, .9f, EaseOut) }, verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.sz(c, 9.4f, 9.4f)) {
                val t = tt(); val r = 2.8f * u
                drawCircle(Brush.radialGradient(listOf(rgba(255, 50, 130, .45f), Color.Transparent), center, 9.7f * u), 9.7f * u, center)
                val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
                clipPath(shape) {
                    drawRect(cssLinear(145f, size.width, size.height, 0f, 0f, 0f to Color(0xFFFF5A9B), .62f to Color(0xFFC10E66), 1f to Color(0xFF12030C)))
                    drawRoundRect(vGrad(0f to Color.White.copy(alpha = .5f), 1f to Color.White.copy(alpha = .04f)).let { Brush.verticalGradient(listOf(Color.White.copy(alpha = .5f), Color.White.copy(alpha = .04f)), 0f, size.height * .52f) },
                        Offset.Zero, Size(size.width, size.height * .52f), CornerRadius(r))
                    val delays = floatArrayOf(0f, -.35f, -.7f, -.2f)
                    val bw = .95f * u; val gap = .75f * u; val tot = 4 * bw + 3 * gap
                    for (i in 0 until 4) {
                        val hh = (2f + 3.4f * ping(t, delays[i], 1.1f)) * u
                        val x = (size.width - tot) / 2f + i * (bw + gap)
                        drawRoundRect(Color.White, Offset(x, (size.height - hh) / 2f), Size(bw, hh), CornerRadius(bw / 2f))
                    }
                }
                drawRoundRect(Color.White.copy(alpha = .25f), Offset.Zero, size, CornerRadius(r), style = Stroke(.25f * u))
            }
            Spacer(Modifier.width(c.dp(2.4f)))
            Row {
                val cols = listOf("W" to (Color(0xFFFFF1F6) to Color(0xFFFFC4D9)), "a" to (Color(0xFFFFE0EC) to Color(0xFFFFA3C3)),
                    "v" to (Color(0xFFFFC2D8) to W.Pink), "y" to (Color(0xFFFF9CC0) to Color(0xFFFF2F7D)))
                cols.forEachIndexed { i, (ch, g) ->
                    Text(ch, Modifier.padding(end = c.dp(.5f)).graphicsLayer { translationY = -1f * u * ping(tt(), i * .15f, 2.4f) },
                        style = TextStyle(brush = Brush.verticalGradient(listOf(g.first, g.second)), fontFamily = PoppinsBI, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic,
                            fontSize = c.sp(9.2f), lineHeight = c.sp(11.5f)), softWrap = false)
                }
            }
        }
        // halo
        Canvas(Modifier.at(c, 14f, 44f).sz(c, 72f, 72f).graphicsLayer { val t = tt(); alpha = if (t < 1.6f) prog(t, .4f, 1.2f) else ping(t, 1.6f, 3.4f) }) {
            val r = size.width / 2f
            drawCircle(Brush.radialGradient(0f to rgba(200, 40, 170, .28f), .6f to rgba(90, 30, 200, .12f), 1f to Color.Transparent, center = center, radius = r), r, center)
        }
        // shadow
        Canvas(Modifier.at(c, 24f, 117f).sz(c, 52f, 9f).graphicsLayer {
            val t = tt()
            if (t < 1.5f) { alpha = prog(t, .9f, 1f) } else { val f = ping(t, 1.5f, 5f); alpha = .95f - .3f * f; scaleX = 1f - .16f * f; scaleY = 1f - .16f * f }
        }) {
            ellipseGlow(size.width / 2f, size.height / 2f, size.width / 2f, size.height / 2f, 0f to rgba(0, 0, 0, .92f), .6f to rgba(60, 0, 50, .55f), 1f to Color.Transparent)
        }
        // headphones
        Box(Modifier.at(c, 8.4f, 28.9f).sz(c, 82.3f, 82.3f * 920f / 800f).graphicsLayer {
            val t = tt()
            if (t < 1.5f) { val p = prog(t, .3f, 1.2f, UpE); alpha = p; translationY = (1f - p) * 8f * u; scaleX = .88f + .12f * p; scaleY = .88f + .12f * p }
            else { val f = ping(t, 1.5f, 5f); translationY = -2.6f * u * f; rotationZ = .6f * f }
        }) {
            val mask: androidx.compose.ui.draw.CacheDrawScope.() -> androidx.compose.ui.draw.DrawResult = {
                onDrawWithContent {
                    drawContent()
                    drawRect(Color.Black, Offset.Zero, Size(size.width * .24f, size.height * .14f), blendMode = BlendMode.DstOut)
                    drawRect(Color.Black, Offset(size.width * .82f, size.height * .86f), Size(size.width * .18f, size.height * .14f), blendMode = BlendMode.DstOut)
                    val cx = size.width / 2f; val cy = size.height / 2f
                    withTransform({ scale(1f, size.height / size.width, Offset(cx, cy)) }) {
                        drawRect(Brush.radialGradient(0f to Color.Black, .86f to Color.Black, 1f to Color.Transparent, center = Offset(cx, cy), radius = size.width / 2f),
                            Offset(0f, cy - size.width / 2f), Size(size.width, size.width), blendMode = BlendMode.DstIn)
                    }
                }
            }
            Image(ImageBitmap.imageResource(R.drawable.wv_hp2), null, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache(mask))
            Image(ImageBitmap.imageResource(R.drawable.wv_hpglow2), null, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = ping(tt(), 0f, 3.4f) }.drawWithCache(mask))
        }
        // glass
        Box(Modifier.at(c, 6f, 128f).sz(c, 88f, 76f).graphicsLayer { alpha = prog(tt(), .8f, .9f) }.drawBehind {
            val t = tt(); val r = 9f * u; val rect = Rect(0f, 0f, size.width, size.height)
            softShadow(rect, r, 8f * u, Color.Black.copy(alpha = .4f), 4f * u)
            val shape = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(r))) }
            clipPath(shape) {
                drawRect(cssLinear(160f, size.width, size.height, 0f, 0f, 0f to Color.White.copy(alpha = .14f), .45f to Color.White.copy(alpha = .04f), 1f to rgba(255, 120, 200, .07f)))
                val x = if (t < 2f) 1f else ((t - 2f) % 7f) / 7f
                val pos = if (x < .6f) 160f - 220f * EaseIO.transform(x / .6f) else -60f
                val iw = size.width * 2.6f; val off = (size.width - iw) * pos / 100f
                drawRect(cssLinear(115f, iw, size.height, off, 0f, 0f to Color.Transparent, .35f to Color.Transparent, .5f to Color.White.copy(alpha = .16f), .65f to Color.Transparent, 1f to Color.Transparent))
                drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .4f), Color.Transparent), 0f, size.height * .12f), Offset.Zero, size, CornerRadius(r), style = Stroke(.7f * u))
            }
            drawRoundRect(Color.White.copy(alpha = .13f), Offset.Zero, size, CornerRadius(r), style = Stroke(.22f * u))
        })
        // headline + sub
        val h1 = fitPx(c, "Millions Of Songs", 64.1f, Poppins, FontWeight.SemiBold)
        Column(Modifier.at(c, 13.5f, 131.8f).wrapContentSize(Alignment.TopStart, unbounded = true).upIn(c, tt, 1f)) {
            val st = TextStyle(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, fontSize = c.spPx(h1), lineHeight = c.sp(10.1f), color = Color.White)
            Text("Millions Of Songs", style = st, softWrap = false); Text("Waiting For You.", style = st, softWrap = false)
        }
        val sb = fitPx(c, "Discover New Artists, Trending Tracks,", 62.7f, Poppins, FontWeight.Normal)
        Column(Modifier.at(c, 13.3f, 156.2f).wrapContentSize(Alignment.TopStart, unbounded = true).upIn(c, tt, 1.2f)) {
            val st = TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Normal, fontSize = c.spPx(sb), lineHeight = c.sp(6.2f), color = Color.White.copy(alpha = .8f))
            Text("Discover New Artists, Trending Tracks,", style = st, softWrap = false); Text("And Playlists Made For You.", style = st, softWrap = false)
        }
        // The original layout, with the current glass control.
        var leaving by remember { mutableStateOf(false) }
        LaunchedEffect(leaving) { if (leaving) { delay(250); go() } }
        Box(Modifier.at(c, 13.3f, 178.6f).sz(c, 73.4f, 12.9f).pressSwell()
            .glass(androidx.compose.foundation.shape.RoundedCornerShape(50), 1.1f)
            .clickable(enabled = !leaving, interactionSource = remember { MutableInteractionSource() }, indication = null) { leaving = true }
            .padding(horizontal = c.dp(6f)), contentAlignment = Alignment.CenterStart) {
            Text("Get Started", style = ts(16, FontWeight.SemiBold))
            androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.wavy_next), null,
                Modifier.align(Alignment.CenterEnd).size(22.dp), tint = Color.White)
        }
    }
}

