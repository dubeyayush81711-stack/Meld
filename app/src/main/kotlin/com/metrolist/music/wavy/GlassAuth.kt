// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wavy.music.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/* Liquid-glass welcome and sign-in screens: black, quiet, big type, frosted pill controls. */

private fun pathOf(d: String): Path = PathParser().parsePathString(d).toPath()

/** Staggered entrance: rises and fades in with a soft spring, like the surface settling. */
@Composable
private fun enterT(delayMs: Int): Float {
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(delayMs.toLong()); go = true }
    val t by animateFloatAsState(if (go) 1f else 0f, spring(dampingRatio = 0.82f, stiffness = 300f), label = "enter")
    return t
}

private fun Modifier.rise(t: Float): Modifier = this.graphicsLayer { alpha = t.coerceIn(0f, 1f); translationY = (1f - t) * 44.dp.toPx() }

/** Black with two soft colour glows low on the screen. Static, so it costs one draw. */

@Composable
private fun AuthBg(content: @Composable BoxScope.() -> Unit) {
    val wideScr = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= Breakpoints.MEDIUM
    Box(Modifier.fillMaxSize().background(Color.Black)) {
      if (wideScr) {
        // tablets: the swirl picture has rounded corners baked in and only fits a tall screen, so draw soft glows instead
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(listOf(Color(0x59C8196E), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * .25f, size.height * .5f), radius = size.maxDimension * .55f))
            drawRect(Brush.radialGradient(listOf(Color(0x4D8C1496), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * .95f, size.height), radius = size.maxDimension * .5f))
        }
      } else {
        // the purple swirl from the first welcome screen; slightly oversized so the rounded corners baked into the picture fall outside the screen
        Image(painterResource(R.drawable.wv_bg), null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f }, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent, Color(0x99000000)))))
      }
        content()
    }
}

/** The headphone picture from the first welcome screen, its square edges faded out so it floats on the swirl. */
@Composable
private fun AuthHeadphone(width: Int) {
    Image(painterResource(R.drawable.wv_hp2), null, Modifier.width(width.dp).aspectRatio(640f / 736f)
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.radialGradient(0f to Color.Black, 0.72f to Color.Black, 1f to Color.Transparent, center = center, radius = size.minDimension / 2f), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
}

/** App icon on a pink halo. */
@Composable
private fun AuthLogo(size: Int) {
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size((size * 2.1f).dp).background(Brush.radialGradient(listOf(Color(0x66FF2D78), Color.Transparent)), CircleShape))
        Image(painterResource(R.mipmap.ic_launcher_static), null, Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.26f).dp)))
    }
}

/* ============================== WELCOME ============================== */
/* ============================== LOGIN ============================== */
private val googleG = listOf(
    pathOf("M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z") to Color(0xFFEA4335),
    pathOf("M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z") to Color(0xFF4285F4),
    pathOf("M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z") to Color(0xFFFBBC05),
    pathOf("M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z") to Color(0xFF34A853))

@Composable
private fun GlassField(value: String, onChange: (String) -> Unit, hint: String, bad: Boolean, password: Boolean, keyboard: KeyboardType, ime: ImeAction, compact: Boolean = false, onIme: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(if (compact) 46.dp else 58.dp).glass(RoundedCornerShape(50), 0.9f)
        .then(if (bad) Modifier.border(1.dp, Color(0xFFFF6B8A), RoundedCornerShape(50)) else Modifier)
        .padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = ts(15, FontWeight.Medium, Color(0x99FFFFFF)))
            BasicTextField(value, onChange, singleLine = true, textStyle = ts(15, FontWeight.Medium), cursorBrush = SolidColor(W.Pink),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ime),
                keyboardActions = KeyboardActions(onNext = { onIme() }, onDone = { onIme() }),
                visualTransformation = if (password && !show) PasswordVisualTransformation() else VisualTransformation.None, modifier = Modifier.fillMaxWidth())
        }
        if (password) Icon(painterResource(if (show) R.drawable.visibility_off else R.drawable.visibility), null, Modifier.size(34.dp).clip(CircleShape).clickable { show = !show }.padding(6.dp), tint = Color(0xB3FFFFFF))
    }
}

@Composable
fun LoginUi(busy: Boolean, toast: Pair<Int, String>?, signup: Boolean, initialEmail: String, onLogin: (String, String, Boolean) -> Unit, onCreate: (String, String, String) -> Unit, onGoogle: () -> Unit, onForgot: (String) -> Unit, onSwitch: (Boolean, String) -> Unit, onGuest: (() -> Unit)? = null) {
    // Ayush (Dec 9): the old email + password page is back (classic dark glass), with Google on it. No account yet -> the sign-up page opens instead of a failed login.
    var em by remember(signup) { mutableStateOf(initialEmail) }; var pw by remember(signup) { mutableStateOf("") }
    var nm by remember(signup) { mutableStateOf("") }
    var bad1 by remember { mutableStateOf(false) }; var bad2 by remember { mutableStateOf(false) }; var bad3 by remember { mutableStateOf(false) }
    var tmsg by remember { mutableStateOf<String?>(null) }; var tnonce by remember { mutableStateOf(0) }
    fun showToast(m: String) { tmsg = m; tnonce++ }
    LaunchedEffect(toast) { toast?.let { showToast(it.second) } }
    val emailOk = Regex("^\\S+@\\S+\\.\\S+$")
    fun validate(): Boolean {
        if (!emailOk.matches(em.trim())) { bad1 = true; showToast("Enter a valid email address"); return false }
        if (signup && nm.isBlank()) { bad3 = true; showToast("Enter your name"); return false }
        if (pw.length < (if (signup) 8 else 6)) { bad2 = true; showToast(if (signup) "Password must be at least 8 characters" else "Enter your password"); return false }
        return true
    }
    // toast pill slides down from the top, holds, slides back
    val ty = remember { Animatable(-90f) }
    LaunchedEffect(tnonce) {
        if (tnonce > 0) { ty.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 380f)); delay(2200); ty.animateTo(-90f, tween(280)) }
    }
    val lcfg = androidx.compose.ui.platform.LocalConfiguration.current
    val wideScr = lcfg.screenWidthDp >= Breakpoints.MEDIUM
    val land = wideScr && lcfg.screenWidthDp > lcfg.screenHeightDp
    AuthBg {
        Column((if (land) Modifier.align(Alignment.Center).statusBarsPadding().navigationBarsPadding().imePadding().widthIn(max = 480.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp) else (if (wideScr) Modifier.align(Alignment.Center).fillMaxHeight().widthIn(max = 520.dp) else Modifier.fillMaxSize()).verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 28.dp)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (land) Arrangement.Center else Arrangement.Top) {
            // Ayush Dec 4: landscape keeps the portrait structure - Wavy up top centre, the login card below it, centred; no side-by-side split
            if (land) {
            Box(Modifier.rise(enterT(60))) { AuthLogo(56) }
            Text("wavy", Modifier.rise(enterT(140)).padding(top = 8.dp), style = ts(24, FontWeight.Bold))
            Text("Your music. Your vibe.", Modifier.rise(enterT(200)).padding(top = 2.dp), style = ts(13, color = Color(0x99FFFFFF)))
            } else {
            Spacer(Modifier.height(54.dp))
            Box(Modifier.rise(enterT(60))) { AuthLogo(76) }
            Text("wavy", Modifier.rise(enterT(140)).padding(top = 14.dp), style = ts(28, FontWeight.Bold))
            Text("Your music. Your vibe.", Modifier.rise(enterT(200)).padding(top = 2.dp), style = ts(14, color = Color(0x99FFFFFF)))
            }
            Column(Modifier.rise(enterT(300)).padding(top = if (land) 16.dp else 34.dp).then(if (land) Modifier.clip(RoundedCornerShape(28.dp)).glass(RoundedCornerShape(28.dp), 1.0f).padding(horizontal = 26.dp, vertical = 14.dp) else Modifier)) {
                LaunchedEffect(Unit) { if (S.s("country", "").isBlank()) S.put("country", java.util.Locale.getDefault().country.ifBlank { "IN" }) }
                if (signup) { Text("Create your account", style = ts(18, FontWeight.SemiBold)); Spacer(Modifier.height(if (land) 8.dp else 14.dp)) }
                GlassField(em, { em = it; bad1 = false }, "Email", bad1, false, KeyboardType.Email, ImeAction.Next, compact = land) { }
                Spacer(Modifier.height(if (land) 8.dp else 14.dp))
                if (signup) { GlassField(nm, { nm = it; bad3 = false }, "Name", bad3, false, KeyboardType.Text, ImeAction.Next, compact = land) { }; Spacer(Modifier.height(if (land) 8.dp else 14.dp)) }
                GlassField(pw, { pw = it; bad2 = false }, if (signup) "New password" else "Password", bad2, true, KeyboardType.Password, ImeAction.Done, compact = land) { if (!busy && validate()) { if (signup) onCreate(em.trim(), nm.trim(), pw) else onLogin(em.trim(), pw, true) } }
            if (!signup) Row(Modifier.rise(enterT(380)).fillMaxWidth().padding(top = if (land) 8.dp else 12.dp), horizontalArrangement = Arrangement.End) {
                Text("Forgot password?", Modifier.clip(RoundedCornerShape(8.dp)).clickable { onForgot(em.trim()) }.padding(vertical = 6.dp), style = ts(13, FontWeight.Medium, Color(0xE0FFFFFF)))
            }
            Box(Modifier.rise(enterT(460)).padding(top = if (land) 12.dp else 18.dp).fillMaxWidth().height(if (land) 46.dp else 58.dp).pressScale().clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(Color(0xFFFF4F97), Color(0xFFFF2470))))
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.06f))), RoundedCornerShape(50))
                .clickable(enabled = !busy) { if (validate()) { if (signup) onCreate(em.trim(), nm.trim(), pw) else onLogin(em.trim(), pw, true) } }, contentAlignment = Alignment.Center) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                else Text(if (signup) "Create account" else "Sign in", style = ts(16, FontWeight.SemiBold))
            }
            Row(Modifier.rise(enterT(540)).padding(top = if (land) 14.dp else 22.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.35f)))))
                Text("or", Modifier.padding(horizontal = 14.dp), style = ts(13, color = Color(0xEBFFFFFF)))
                Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent))))
            }
            Box(Modifier.rise(enterT(620)).padding(top = if (land) 10.dp else 16.dp).fillMaxWidth().height(if (land) 46.dp else 58.dp).pressScale().clip(RoundedCornerShape(50))
                .background(Color.White)
                .clickable(enabled = !busy) { onGoogle() }, contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(22.dp)) {
                        val s = size.minDimension / 48f
                        translate((size.width - 48f * s) / 2f, (size.height - 48f * s) / 2f) { scale(s, Offset.Zero) { googleG.forEach { (p, col) -> drawPath(p, col) } } }
                    }
                    Text("Continue with Google", Modifier.padding(start = 10.dp), style = ts(15, FontWeight.SemiBold, Color(0xFF1F1F1F)))
                }
            }
            // Ayush, Dec 14: "continue as a guest ka option do jisme login na karna pade" - on the first screen, next to
            // sign-in, and above the sign-up row so the phone's navigation bar can never cover it
            if (onGuest != null && !signup) {
                Text(
                    "Continue as guest",
                    Modifier.rise(enterT(760)).navigationBarsPadding().clip(RoundedCornerShape(50)).clickable(enabled = !busy) { onGuest() }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    style = ts(14, FontWeight.SemiBold, Color(0xE6FFFFFF)),
                )
            }
            Row(Modifier.rise(enterT(700)).padding(top = if (land) 12.dp else 22.dp, bottom = if (land) 8.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (signup) "Already have an account? " else "New to Wavy? ", style = ts(13, color = Color.White))
                Text(if (signup) "SIGN IN" else "SIGN UP", Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !busy) { onSwitch(!signup, em.trim()) }.padding(horizontal = 4.dp, vertical = 2.dp), style = ts(13, FontWeight.SemiBold, W.Pink))
            }
            }
        }
        Box(Modifier.fillMaxWidth().statusBarsPadding().offset { IntOffset(0, (16.dp.toPx() + ty.value.dp.toPx()).roundToInt()) }, contentAlignment = Alignment.TopCenter) {
            if (tmsg != null) Box(Modifier.glass(RoundedCornerShape(50), 0.9f).padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text(tmsg ?: "", style = ts(13, color = Color.White))
            }
        }
    }
}
