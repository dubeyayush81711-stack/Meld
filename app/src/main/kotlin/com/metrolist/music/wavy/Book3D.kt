// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A real 3D book drawn with perspective maths: front cover (the art, warped onto its quad), back cover, spine, page block and top/bottom,
 * lit from the upper left. yaw turns it round its height, pitch tips it toward the viewer.
 */
@Composable
fun Book3D(url: String?, yawDeg: Float, pitchDeg: Float, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var bmp by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var spine by remember(url) { mutableStateOf(0xFF22222A.toInt()) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            try {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).allowHardware(false).size(480).build())
                val b = (r as? SuccessResult)?.image?.toBitmap()
                if (b != null) {
                    val sw = Palette.from(b).maximumColorCount(8).generate().let { it.darkMutedSwatch ?: it.dominantSwatch }
                    if (sw != null) spine = androidx.core.graphics.ColorUtils.blendARGB(sw.rgb, 0xFF000000.toInt(), 0.35f)
                    bmp = b
                }
            } catch (e: Exception) { }
        }
    }
    val fill = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.FILL } }
    val img = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG) }
    val line = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 1f } }
    Canvas(modifier) {
        val cw = size.width; val ch = size.height
        val bw = 1f; val bh = 1.5f; val bt = 0.2f
        val yaw = Math.toRadians(yawDeg.toDouble()); val pit = Math.toRadians(pitchDeg.toDouble())
        val cy = Math.cos(yaw).toFloat(); val sy = Math.sin(yaw).toFloat(); val cp = Math.cos(pit).toFloat(); val sp = Math.sin(pit).toFloat()
        fun rot(x: Float, y: Float, z: Float): FloatArray {
            val x1 = x * cy + z * sy; val z1 = -x * sy + z * cy
            val y2 = y * cp - z1 * sp; val z2 = y * sp + z1 * cp
            return floatArrayOf(x1, y2, z2)
        }
        val fd = 3.4f  // eye distance
        val unit = minOf(cw / 1.45f, ch / 2.1f)
        fun proj(p: FloatArray): FloatArray { val k = fd / (fd - p[2]); return floatArrayOf(cw / 2f + p[0] * k * unit, ch / 2f + p[1] * k * unit) }
        val hx = bw / 2; val hy = bh / 2; val hz = bt / 2
        // corners: index bits x(0/1) y(0/1) z(0/1) -> -/+; z+ is the front
        fun c(xs: Int, ys: Int, zs: Int) = rot(if (xs == 0) -hx else hx, if (ys == 0) -hy else hy, if (zs == 0) -hz else hz)
        val cs = Array(8) { c(it and 1, (it shr 1) and 1, (it shr 2) and 1) }
        val ps = Array(8) { proj(cs[it]) }
        fun idx(xs: Int, ys: Int, zs: Int) = xs or (ys shl 1) or (zs shl 2)
        val light = floatArrayOf(-0.45f, -0.5f, 0.74f)
        // drop shadow under the book
        drawIntoCanvas { cv ->
            val n = cv.nativeCanvas
            fill.shader = android.graphics.RadialGradient(cw / 2f, ch * 0.93f, cw * 0.42f, intArrayOf(0x66000000, 0x00000000), null, android.graphics.Shader.TileMode.CLAMP)
            n.save(); n.scale(1f, 0.16f, cw / 2f, ch * 0.93f); n.drawCircle(cw / 2f, ch * 0.93f, cw * 0.42f, fill); n.restore(); fill.shader = null
            // faces: (corner indices in drawing order, outward normal in model space)
            class Face(val a: Int, val b: Int, val c2: Int, val d: Int, val nx: Float, val ny: Float, val nz: Float, val kind: Int)
            val faces = listOf(
                Face(idx(0, 0, 1), idx(1, 0, 1), idx(1, 1, 1), idx(0, 1, 1), 0f, 0f, 1f, 0),   // front cover
                Face(idx(1, 0, 0), idx(0, 0, 0), idx(0, 1, 0), idx(1, 1, 0), 0f, 0f, -1f, 1),  // back
                Face(idx(0, 0, 0), idx(0, 0, 1), idx(0, 1, 1), idx(0, 1, 0), -1f, 0f, 0f, 2),  // spine (left)
                Face(idx(1, 0, 1), idx(1, 0, 0), idx(1, 1, 0), idx(1, 1, 1), 1f, 0f, 0f, 3),   // page block (right)
                Face(idx(0, 0, 0), idx(1, 0, 0), idx(1, 0, 1), idx(0, 0, 1), 0f, -1f, 0f, 4),  // top
                Face(idx(0, 1, 1), idx(1, 1, 1), idx(1, 1, 0), idx(0, 1, 0), 0f, 1f, 0f, 4),   // bottom
            )
            for (f in faces) {
                val nr = rot(f.nx, f.ny, f.nz)
                // facing the eye? (eye at +z, distance fd)
                val ctr = rot(0f, 0f, 0f)
                val mid = floatArrayOf((cs[f.a][0] + cs[f.c2][0]) / 2, (cs[f.a][1] + cs[f.c2][1]) / 2, (cs[f.a][2] + cs[f.c2][2]) / 2)
                val vx = ctr[0] - mid[0]; val vy = ctr[1] - mid[1]; val vz = fd - mid[2]
                if (nr[0] * vx + nr[1] * vy + nr[2] * vz <= 0f) continue
                val q = floatArrayOf(ps[f.a][0], ps[f.a][1], ps[f.b][0], ps[f.b][1], ps[f.c2][0], ps[f.c2][1], ps[f.d][0], ps[f.d][1])
                val path = android.graphics.Path().apply { moveTo(q[0], q[1]); lineTo(q[2], q[3]); lineTo(q[4], q[5]); lineTo(q[6], q[7]); close() }
                val lit = (nr[0] * light[0] + nr[1] * light[1] + nr[2] * light[2]).coerceIn(0f, 1f)
                n.save(); n.clipPath(path)
                when (f.kind) {
                    0 -> {
                        val b = bmp
                        if (b != null) {
                            val m = android.graphics.Matrix()
                            m.setPolyToPoly(floatArrayOf(0f, 0f, b.width.toFloat(), 0f, b.width.toFloat(), b.height.toFloat(), 0f, b.height.toFloat()), 0, q, 0, 4)
                            n.drawBitmap(b, m, img)
                        } else { fill.color = 0xFF2A2A32.toInt(); n.drawPath(path, fill) }
                        // cover sheen + spine hinge groove
                        fill.shader = android.graphics.LinearGradient(q[0], q[1], q[4], q[5], intArrayOf(0x30FFFFFF, 0x00FFFFFF, 0x22000000), floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP)
                        n.drawPath(path, fill); fill.shader = null
                        line.color = 0x55000000; line.strokeWidth = 2f
                        val gx = 0.07f
                        n.drawLine(q[0] + (q[2] - q[0]) * gx, q[1] + (q[3] - q[1]) * gx, q[6] + (q[4] - q[6]) * gx, q[7] + (q[5] - q[7]) * gx, line)
                    }
                    1 -> { fill.color = spine; n.drawPath(path, fill)
                        // barcode patch on the back
                        fill.color = 0xFFF2F2F2.toInt()
                        val bx0 = 0.18f; val bx1 = 0.52f; val by0 = 0.80f; val by1 = 0.92f
                        fun pt(u: Float, v: Float) = floatArrayOf(q[0] + (q[2] - q[0]) * u + (q[6] - q[0]) * v, q[1] + (q[3] - q[1]) * u + (q[7] - q[1]) * v)
                        val a1 = pt(bx0, by0); val a2 = pt(bx1, by0); val a3 = pt(bx1, by1); val a4 = pt(bx0, by1)
                        n.drawPath(android.graphics.Path().apply { moveTo(a1[0], a1[1]); lineTo(a2[0], a2[1]); lineTo(a3[0], a3[1]); lineTo(a4[0], a4[1]); close() }, fill) }
                    2 -> { fill.color = spine; n.drawPath(path, fill)
                        fill.shader = android.graphics.LinearGradient(q[0], q[1], q[2], q[3], intArrayOf(0x40FFFFFF, 0x00FFFFFF, 0x30000000), null, android.graphics.Shader.TileMode.CLAMP)
                        n.drawPath(path, fill); fill.shader = null }
                    3 -> { fill.color = 0xFFEFE8D8.toInt(); n.drawPath(path, fill)
                        line.color = 0x33806A50; line.strokeWidth = 1f
                        for (i in 1..9) { val u = i / 10f
                            n.drawLine(q[0] + (q[2] - q[0]) * u, q[1] + (q[3] - q[1]) * u, q[6] + (q[4] - q[6]) * u, q[7] + (q[5] - q[7]) * u, line) } }
                    else -> { fill.color = 0xFFE4DCCA.toInt(); n.drawPath(path, fill) }
                }
                // lighting: darken faces turned away from the light
                fill.color = android.graphics.Color.argb(((1f - (0.45f + 0.55f * lit)) * 255f * 0.9f).toInt().coerceIn(0, 200), 0, 0, 0)
                n.drawPath(path, fill)
                n.restore()
            }
        }
    }
}
