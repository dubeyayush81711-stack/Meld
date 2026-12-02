// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** QR of a room code, drawn on this phone (zxing core, Apache-2.0). The payload is just the plain code, so it also works typed. */
fun qrBitmap(text: String, px: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, mapOf(EncodeHintType.MARGIN to 1))
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    for (x in 0 until px) for (y in 0 until px) bmp.setPixel(x, y, if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
    return bmp
}

/** Where friends get the app: the newest Wavy build on the GitHub releases page of this project. */
const val WAVY_DOWNLOAD = "https://github.com/dubeyayush81711-stack/Meld/releases/latest"

/** QR payload: a Wavy-only text, not a web link, so other scanners open nothing. The download link goes only through Invite. */
fun roomLink(code: String) = "wavy-room:$code"

/** A room code out of scanned text: the plain 6-letter code, or a Wavy room link. */
fun partyCodeFrom(text: String): String? {
    val raw = text.trim()
    val t = (if (raw.startsWith("wavy-room:")) raw.substringAfter("wavy-room:") else if (raw.contains("wavy-join-")) raw.substringAfter("wavy-join-") else raw).trim().uppercase()
    return if (Regex("^[A-HJ-NP-Z2-9]{6}$").matches(t)) t else null
}

@Composable
fun QrShowDialog(code: String, onClose: () -> Unit) {
    val bmp = remember(code) { qrBitmap(roomLink(code), 640) }
    Dialog(onDismissRequest = onClose) {
        Box(Modifier.glassSolid(RoundedCornerShape(24.dp)).padding(24.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(bmp.asImageBitmap(), null, Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)))
                Text(code, Modifier.padding(top = 14.dp), style = ts(26, androidx.compose.ui.text.font.FontWeight.Bold, W.Pink))
                Text("Only Wavy can use this. Open Wavy > Party > Scan QR to join.", Modifier.padding(top = 4.dp).widthIn(max = 260.dp), style = ts(12, color = Color(0xFFCFC8D9)), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                val ctx = LocalContext.current
                Text("Share QR image", Modifier.padding(top = 12.dp).glass(RoundedCornerShape(50), 0.8f).clickable {
                    try {
                        val f = java.io.File(ctx.cacheDir, "wavy-room-$code.png")
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.FileProvider", f)
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png").putExtra(android.content.Intent.EXTRA_STREAM, uri).putExtra(android.content.Intent.EXTRA_TEXT, "Wavy room $code. Open Wavy > Party > Scan QR > From gallery.").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share QR image").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) { android.widget.Toast.makeText(ctx, "Could not share the image", android.widget.Toast.LENGTH_SHORT).show() }
                }.padding(horizontal = 20.dp, vertical = 10.dp), style = ts(14, androidx.compose.ui.text.font.FontWeight.Medium, Color.White))
                Text("Close", Modifier.padding(top = 14.dp).clickable(onClick = onClose).padding(8.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.SemiBold, W.Pink))
            }
        }
    }
}

/** Camera scanner, opened only when tapped; asks for the camera permission then. Nothing is saved or sent. */
@Composable
fun QrScanDialog(onCode: (String) -> Unit, onClose: () -> Unit, resultMsg: String? = null, resultTick: Int = 0) {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val view = androidx.compose.ui.platform.LocalView.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    val done = remember { AtomicBoolean(false) }
    val lastWrong = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    val exec = remember { Executors.newSingleThreadExecutor() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cam by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var msgAt by remember { mutableStateOf(0L) }
    var locked by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { try { provider?.unbindAll() } catch (e: Exception) { }; exec.shutdown() } }
    LaunchedEffect(msgAt) { if (msgAt > 0L) { if (S.b("beh_haptics", true)) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); kotlinx.coroutines.delay(2200); msg = null } }
    // the server said no (ended room, unknown code): say so and go back to scanning
    LaunchedEffect(resultTick) { if (resultTick > 0) { locked = null; done.set(false); msg = resultMsg ?: "That code did not work"; msgAt = System.currentTimeMillis() } }
    LaunchedEffect(locked) { val c = locked; if (c != null) { if (S.b("beh_haptics", true)) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); kotlinx.coroutines.delay(450); onCode(c) } }
    // Called on the main thread with the text of a QR, from the camera or from a picked picture.
    val onText: (String?) -> Unit = { t ->
        if (locked == null) {
            val code = if (t == null) null else partyCodeFrom(t)
            if (code != null) { if (done.compareAndSet(false, true)) locked = code }
            else { msg = if (t == null) "No QR found in that picture" else "Wrong QR. This isn't a Wavy room code"; msgAt = System.currentTimeMillis() }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) exec.execute {
            val text = try { decodePicture(ctx, uri) } catch (e: Throwable) { null }
            Handler(Looper.getMainLooper()).post { onText(text) }
        }
    }
    val accent = W.Pink
    val sweep = androidx.compose.animation.core.rememberInfiniteTransition(label = "scan").animateFloat(0.08f, 0.92f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1800, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "line")
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (granted) AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                val pv = PreviewView(c)
                val fut = ProcessCameraProvider.getInstance(c)
                fut.addListener({
                    try {
                        val prov = fut.get(); provider = prov
                        val prev = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                        val ana = ImageAnalysis.Builder().setTargetResolution(android.util.Size(640, 480)).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        // fast pass on every frame; the slower "try harder" pass only on every 5th frame
                        val reader = MultiFormatReader().also { it.setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))) }
                        val hard = MultiFormatReader().also { it.setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }
                        var frameNo = 0
                        ana.setAnalyzer(exec) { img ->
                            try {
                                if (!done.get()) {
                                    val pl = img.planes[0]; val buf = pl.buffer; val data = ByteArray(buf.remaining()); buf.get(data)
                                    // only the middle square (what the frame shows) is read: fewer pixels, faster
                                    val side = (minOf(img.width, img.height) * 0.86f).toInt()
                                    val src = PlanarYUVLuminanceSource(data, pl.rowStride, img.height, (img.width - side) / 2, (img.height - side) / 2, side, side, false)
                                    val bb = BinaryBitmap(HybridBinarizer(src))
                                    frameNo++
                                    val res = try { reader.decodeWithState(bb) } catch (e: Exception) { if (frameNo % 5 == 0) hard.decodeWithState(bb) else throw e }
                                    val ok = partyCodeFrom(res.text) != null
                                    if (ok || System.currentTimeMillis() - lastWrong.get() > 2500) {
                                        if (!ok) lastWrong.set(System.currentTimeMillis())
                                        val txt = res.text
                                        Handler(Looper.getMainLooper()).post { onText(txt) }
                                    }
                                }
                            } catch (e: Exception) { } finally { reader.reset(); hard.reset(); img.close() }
                        }
                        prov.unbindAll()
                        val camera = prov.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, prev, ana)
                        cam = camera
                        // focus on the middle straight away and keep refocusing there until a code is found (QR codes are held close)
                        val centre = androidx.camera.core.SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
                        fun refocus() {
                            if (done.get()) return
                            try { camera.cameraControl.startFocusAndMetering(androidx.camera.core.FocusMeteringAction.Builder(centre, androidx.camera.core.FocusMeteringAction.FLAG_AF or androidx.camera.core.FocusMeteringAction.FLAG_AE).build()) } catch (e: Exception) { }
                            pv.postDelayed({ refocus() }, 2500)
                        }
                        refocus()
                        pv.setOnTouchListener { v, ev ->
                            if (ev.action == android.view.MotionEvent.ACTION_UP) {
                                try { camera.cameraControl.startFocusAndMetering(androidx.camera.core.FocusMeteringAction.Builder(pv.meteringPointFactory.createPoint(ev.x, ev.y)).build()) } catch (e: Exception) { }
                                v.performClick()
                            }
                            true
                        }
                    } catch (e: Exception) { }
                }, ContextCompat.getMainExecutor(c))
                pv
            }) else Text("Camera permission is needed to scan. Allow it in Settings, pick a picture below, or type the code.", Modifier.align(Alignment.Center).padding(32.dp), style = ts(15, color = Color.White), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            // Dimmed outside, bright corners, moving line.
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val side = minOf(size.width, size.height) * 0.66f
                val l = (size.width - side) / 2f; val t = (size.height - side) / 2f - 24.dp.toPx()
                val dim = Color(0x99000000)
                drawRect(dim, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, t))
                drawRect(dim, androidx.compose.ui.geometry.Offset(0f, t + side), androidx.compose.ui.geometry.Size(size.width, size.height - t - side))
                drawRect(dim, androidx.compose.ui.geometry.Offset(0f, t), androidx.compose.ui.geometry.Size(l, side))
                drawRect(dim, androidx.compose.ui.geometry.Offset(l + side, t), androidx.compose.ui.geometry.Size(size.width - l - side, side))
                val col = if (locked != null) Color(0xFF7CE8A6) else accent
                val arm = 34.dp.toPx(); val sw = 4.dp.toPx()
                fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                    drawLine(col, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x + dx * arm, y), sw, androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(col, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x, y + dy * arm), sw, androidx.compose.ui.graphics.StrokeCap.Round)
                }
                corner(l, t, 1f, 1f); corner(l + side, t, -1f, 1f); corner(l, t + side, 1f, -1f); corner(l + side, t + side, -1f, -1f)
                if (locked == null) { val y = t + side * sweep.value; drawLine(col.copy(alpha = 0.8f), androidx.compose.ui.geometry.Offset(l + 12.dp.toPx(), y), androidx.compose.ui.geometry.Offset(l + side - 12.dp.toPx(), y), 2.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round) }
            }
            Text("Scan QR code", Modifier.align(Alignment.TopCenter).padding(top = 56.dp), style = ts(18, androidx.compose.ui.text.font.FontWeight.SemiBold, Color.White))
            Text("\u2190", Modifier.align(Alignment.TopStart).padding(top = 44.dp, start = 12.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(horizontal = 16.dp, vertical = 8.dp), style = ts(24, color = Color.White))
            Text(if (locked != null) "Room found. Joining..." else "Point at the room's QR code", Modifier.align(Alignment.Center).padding(top = 300.dp), style = ts(14, color = Color(0xFFE6E0F0)))
            if (msg != null) Text(msg!!, Modifier.align(Alignment.Center).padding(top = 360.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xCC181818)).padding(horizontal = 22.dp, vertical = 14.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.SemiBold, Color.White))
            androidx.compose.foundation.layout.Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                Text(if (torch) "Torch on" else "Torch", Modifier.clip(RoundedCornerShape(50)).background(if (torch) Color(0x66FFFFFF) else Color(0x33FFFFFF)).clickable { torch = !torch; try { cam?.cameraControl?.enableTorch(torch) } catch (e: Exception) { } }.padding(horizontal = 22.dp, vertical = 12.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.Medium, Color.White))
                Text("From gallery", Modifier.glass(RoundedCornerShape(50), 0.8f).clickable { pick.launch("image/*") }.padding(horizontal = 22.dp, vertical = 12.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.Medium, Color.White))
            }
            Text("Enter room code instead", Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(horizontal = 20.dp, vertical = 10.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.SemiBold, W.Pink))
        }
    }
}

/** Reads a QR out of a picked picture; null when none is found. */
private fun decodePicture(ctx: android.content.Context, uri: android.net.Uri): String? {
    val opt = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opt) }
    var sample = 1; while (opt.outWidth / sample > 1600 || opt.outHeight / sample > 1600) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val w = bmp.width; val h = bmp.height; val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h); bmp.recycle()
    val reader = MultiFormatReader().also { it.setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }
    return try { reader.decodeWithState(BinaryBitmap(HybridBinarizer(com.google.zxing.RGBLuminanceSource(w, h, px)))).text } catch (e: Exception) { null }
}
