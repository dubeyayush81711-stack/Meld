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
        Box(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF1A1620)).padding(24.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(bmp.asImageBitmap(), null, Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)))
                Text(code, Modifier.padding(top = 14.dp), style = ts(26, androidx.compose.ui.text.font.FontWeight.Bold, W.Pink))
                Text("Only Wavy can use this. Open Wavy > Party > Scan QR to join.", Modifier.padding(top = 4.dp).widthIn(max = 260.dp), style = ts(12, color = Color(0xFFCFC8D9)), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("Close", Modifier.padding(top = 14.dp).clickable(onClick = onClose).padding(8.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.SemiBold, W.Pink))
            }
        }
    }
}

/** Camera scanner, opened only when tapped; asks for the camera permission then. Nothing is saved or sent. */
@Composable
fun QrScanDialog(onCode: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    val done = remember { AtomicBoolean(false) }
    var wrongAt by remember { mutableStateOf(0L) }
    var wrongShown by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(wrongAt) { if (wrongAt > 0L) { wrongShown = true; view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); kotlinx.coroutines.delay(2200); wrongShown = false } }
    val lastWrong = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    val exec = remember { Executors.newSingleThreadExecutor() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { try { provider?.unbindAll() } catch (e: Exception) { }; exec.shutdown() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (granted) AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                val pv = PreviewView(c)
                val fut = ProcessCameraProvider.getInstance(c)
                fut.addListener({
                    try {
                        val prov = fut.get(); provider = prov
                        val prev = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                        val ana = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        val reader = MultiFormatReader().also { it.setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))) }
                        ana.setAnalyzer(exec) { img ->
                            try {
                                if (!done.get()) {
                                    val pl = img.planes[0]; val buf = pl.buffer; val data = ByteArray(buf.remaining()); buf.get(data)
                                    val src = PlanarYUVLuminanceSource(data, pl.rowStride, img.height, 0, 0, minOf(pl.rowStride, img.width), img.height, false)
                                    val res = reader.decodeWithState(BinaryBitmap(HybridBinarizer(src)))
                                    val code = partyCodeFrom(res.text)
                                    if (code != null && done.compareAndSet(false, true)) Handler(Looper.getMainLooper()).post { onCode(code) }
                                    else if (code == null && System.currentTimeMillis() - lastWrong.get() > 2500) { lastWrong.set(System.currentTimeMillis()); Handler(Looper.getMainLooper()).post { wrongAt = System.currentTimeMillis() } }
                                }
                            } catch (e: Exception) { } finally { reader.reset(); img.close() }
                        }
                        prov.unbindAll()
                        prov.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, prev, ana)
                    } catch (e: Exception) { }
                }, ContextCompat.getMainExecutor(c))
                pv
            }) else Text("Camera permission is needed to scan. You can also type the code.", Modifier.align(Alignment.Center).padding(32.dp), style = ts(15, color = Color.White))
            if (wrongShown) Text("Wrong QR. This isn't a Wavy room code", Modifier.align(Alignment.Center).clip(RoundedCornerShape(20.dp)).background(Color(0xCC1A1620)).padding(horizontal = 22.dp, vertical = 14.dp), style = ts(15, androidx.compose.ui.text.font.FontWeight.SemiBold, Color.White))
            Text("Point at a Wavy room QR", Modifier.align(Alignment.TopCenter).padding(top = 64.dp), style = ts(16, androidx.compose.ui.text.font.FontWeight.SemiBold, Color.White))
            Text("Close", Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).clickable(onClick = onClose).padding(horizontal = 28.dp, vertical = 12.dp), style = ts(16, androidx.compose.ui.text.font.FontWeight.SemiBold, Color.White))
        }
    }
}
