package dev.tablauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Matrix
import android.view.View

/** Theme colours for the light dashboard and its dark variant. */
class Palette(val dark: Boolean) {
    val ink = if (dark) 0xFFE8ECF6.toInt() else 0xFF111A35.toInt()
    val muted = if (dark) 0xFFA3ADC4.toInt() else 0xFF626D88.toInt()
    val faint = if (dark) 0xFF8C96AD.toInt() else 0xFF5F6A84.toInt()
    val icon = if (dark) 0xFFDDE3F0.toInt() else 0xFF17213B.toInt()
    val blue = if (dark) 0xFF4D9BFF.toInt() else 0xFF1677F9.toInt()
    val link = if (dark) 0xFF7DB8FF.toInt() else 0xFF0A5FE0.toInt()
    val card = if (dark) 0x1CFFFFFF else 0xDBFFFFFF.toInt()
    val cardStroke = if (dark) 0x26FFFFFF else 0xF2E7ECF8.toInt()
    val side = if (dark) 0x12FFFFFF else 0x94FFFFFF.toInt()
    val sideStroke = if (dark) 0x1FFFFFFF else 0xE6DCE4F5.toInt()
    val tile = if (dark) 0x14FFFFFF else 0xFFFFFFFF.toInt()
    val tile2 = if (dark) 0x0AFFFFFF else 0xFFF6F9FF.toInt()
    val tileStroke = if (dark) 0x22FFFFFF else 0xFFE7ECF7.toInt()
    val divider = if (dark) 0x1FFFFFFF else 0xFFEEF1F8.toInt()
    val pill = if (dark) 0x1FFFFFFF else 0xFFF1F4FB.toInt()
    val navActive = if (dark) 0xFF213761.toInt() else 0xFFE3EDFF.toInt()
    val navActiveText = if (dark) 0xFF9CC8FF.toInt() else 0xFF0757D9.toInt()
    val ringTrack = if (dark) 0x26FFFFFF else 0xFFE9EEF8.toInt()
    val ringInner = if (dark) 0xFF141B2E.toInt() else 0xFFFFFFFF.toInt()
    val dock = if (dark) 0x1FFFFFFF else 0xD1FFFFFF.toInt()
    val dockActive = if (dark) 0xFF213761.toInt() else 0xFFE8F1FF.toInt()
    val bgTop = if (dark) 0xFF0E1424.toInt() else 0xFFFBFCFF.toInt()
    val bgMid = if (dark) 0xFF0B1020.toInt() else 0xFFF5F8FF.toInt()
    val bgEnd = if (dark) 0xFF0A0E1A.toInt() else 0xFFFFFFFF.toInt()
    val glowA = if (dark) 0x553A64C8 else 0xA6D6E4FF.toInt()
    val glowB = if (dark) 0x40604AB8 else 0x8CE8E2FF.toInt()
    val wave = if (dark) 0x14FFFFFF else 0xF2FFFFFF.toInt()
    val shadow = if (dark) 0x00000000 else 0x262A4378
    val terminalBg = if (dark) 0xFF0D1220.toInt() else 0xFF141A2B.toInt()
}

/** Page background: soft gradients and white waves along the bottom (sizes in design px × scale). */
class BackgroundView(ctx: Context, var p: Palette, private val s: Float, private val ox: Float, private val oy: Float) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        paint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(p.bgTop, p.bgMid, p.bgEnd), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
        fun blob(cx: Float, cy: Float, rx: Float, ry: Float, col: Int) {
            val m = Matrix(); m.setScale(1f, ry / rx, cx, cy)
            val g = RadialGradient(cx, cy, rx, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP); g.setLocalMatrix(m)
            paint.shader = g; c.drawRect(0f, 0f, w, h, paint)
        }
        blob(ox + 690 * s, oy + 624 * s, 520 * s, 300 * s, p.glowA)
        blob(ox + 1228 * s, oy + 656 * s, 420 * s, 300 * s, p.glowB)
        paint.shader = LinearGradient(0f, 0f, w, 0f, p.wave, p.wave and 0x33FFFFFF, Shader.TileMode.CLAMP)
        val path = Path().apply {
            moveTo(0f, oy + 600 * s)
            cubicTo(ox + 180 * s, oy + 700 * s, ox + 360 * s, oy + 690 * s, ox + 560 * s, oy + 742 * s)
            cubicTo(ox + 760 * s, oy + 794 * s, ox + 1000 * s, oy + 800 * s, w, oy + 690 * s)
            lineTo(w, h); lineTo(0f, h); close()
        }
        c.drawPath(path, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f * s
        paint.color = if (p.dark) 0x22FFFFFF else 0xFFE1E9FA.toInt()
        c.drawPath(Path().apply { moveTo(ox + 760 * s, h); cubicTo(ox + 940 * s, oy + 730 * s, ox + 1120 * s, oy + 720 * s, w, oy + 640 * s) }, paint)
        paint.style = Paint.Style.FILL
    }
}

/** Ribbon swoosh on the right of the welcome card. */
class SwooshView(ctx: Context, private val dark: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val k = w / 330f
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, h, w, 0f, intArrayOf(0x00E9EFFD, if (dark) 0x332B4C8F else 0xFFDBE6FD.toInt(), 0x33FFFFFF), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(Path().apply {
            moveTo(40 * k, h); cubicTo(120 * k, 120 * k, 170 * k, 60 * k, 230 * k, 30 * k)
            cubicTo(270 * k, 10 * k, 310 * k, 8 * k, w, 14 * k); lineTo(w, h); close()
        }, paint)
        paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 3 * k
        paint.shader = LinearGradient(0f, h, w, 0f, intArrayOf(0x00FFFFFF, 0xCC9FC0FF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawPath(Path().apply { moveTo(60 * k, h); cubicTo(140 * k, 118 * k, 180 * k, 62 * k, 240 * k, 34 * k); cubicTo(280 * k, 18 * k, 312 * k, 16 * k, w, 24 * k) }, paint)
        paint.shader = null; paint.color = if (dark) 0x33FFFFFF else 0xE6FFFFFF.toInt(); paint.strokeWidth = 6 * k
        c.drawPath(Path().apply { moveTo(110 * k, h); cubicTo(170 * k, 118 * k, 210 * k, 76 * k, 260 * k, 54 * k); cubicTo(300 * k, 40 * k, 318 * k, 40 * k, w, 44 * k) }, paint)
    }
}

/** Usage ring: gradient arc on a light track. */
class RingView(ctx: Context, private val p: Palette, private val colors: IntArray) : View(ctx) {
    var pct = 0f
        set(v) { field = v.coerceIn(0f, 100f); invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(c: Canvas) {
        val sw = width * 0.065f
        val r = RectF(sw / 2 + 1, sw / 2 + 1, width - sw / 2 - 1, height - sw / 2 - 1)
        paint.strokeWidth = sw; paint.shader = null; paint.color = p.ringTrack
        c.drawArc(r, 0f, 360f, false, paint)
        if (pct <= 0f) return
        val sweep = 360f * pct / 100f
        val start = 200f
        val g = SweepGradient(width / 2f, height / 2f, colors, null)
        val m = Matrix(); m.setRotate(start, width / 2f, height / 2f); g.setLocalMatrix(m)
        // gradient only across the drawn sweep
        val stops = FloatArray(colors.size) { i -> (sweep / 360f) * i / (colors.size - 1).coerceAtLeast(1) }
        val g2 = SweepGradient(width / 2f, height / 2f, colors, stops); g2.setLocalMatrix(m)
        paint.shader = g2
        c.drawArc(r, start, sweep, false, paint)
    }
}

/** Soft ellipse "pad" glow under the assistant. */
class GlowView(ctx: Context, private val dark: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = width / 2f
        val g = RadialGradient(cx, cy, r, intArrayOf(if (dark) 0x6670A0FF else 0xFFFFFFFF.toInt(), if (dark) 0x33507ADC else 0xD9D6E4FF.toInt(), 0x00D6E4FF), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        val m = Matrix(); m.setScale(1f, height.toFloat() / width, cx, cy); g.setLocalMatrix(m)
        paint.shader = g; c.drawOval(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}

/** Orbit ellipse; front=true draws only the lower half (in front of the assistant). */
class OrbitView(ctx: Context, private val front: Boolean, private val dark: Boolean) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun onDraw(c: Canvas) {
        val sw = width * 0.0065f
        paint.strokeWidth = sw.coerceAtLeast(1.5f)
        paint.color = if (front) 0x8C7CB2FF.toInt() else 0x737CB2FF
        if (dark) paint.color = if (front) 0xB37CB2FF.toInt() else 0x807CB2FF.toInt()
        val r = RectF(sw, sw, width - sw, height - sw)
        c.save(); c.rotate(-7f, width / 2f, height / 2f)
        if (front) c.drawArc(r, 0f, 180f, false, paint) else c.drawOval(r, paint)
        c.restore()
    }
}

/** Small glowing orb. */
class OrbView(ctx: Context, private val a: Int, private val b: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val r = width / 2f
        paint.shader = RadialGradient(r, r, r * 2.2f, intArrayOf(0x66A9D1FF, 0x00A9D1FF), null, Shader.TileMode.CLAMP)
        c.drawCircle(r, r, r, paint)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), a, b, Shader.TileMode.CLAMP)
        c.drawCircle(r, r, r * 0.86f, paint)
        paint.shader = null; paint.color = Color.argb(150, 255, 255, 255)
        c.drawCircle(r * 0.72f, r * 0.68f, r * 0.22f, paint)
    }
}
