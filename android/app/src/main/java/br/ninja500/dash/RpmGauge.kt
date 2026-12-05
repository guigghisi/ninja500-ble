package br.ninja500.dash

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Conta-giros em arco com a marcha no centro. */
class RpmGauge @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {

    var rpm = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    var gear = "–"
        set(v) { if (field != v) { field = v; invalidate() } }
    var live = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val maxRpm = 12000f
    private val redline = 10500f
    private val start = 150f
    private val sweep = 240f

    private val acc = c.getColor(R.color.acc)
    private val hot = c.getColor(R.color.hot)
    private val line = c.getColor(R.color.line)
    private val ink = c.getColor(R.color.ink)
    private val dim = c.getColor(R.color.dim)

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    override fun onMeasure(w: Int, h: Int) {
        val sw = MeasureSpec.getSize(w)
        val sh = MeasureSpec.getSize(h)
        val s = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) sw else min(sw, sh)
        setMeasuredDimension(s, s)
    }

    override fun onDraw(cv: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val stroke = s * 0.075f
        val r = s / 2f - stroke
        rect.set(cx - r, cy - r, cx + r, cy + r)
        fun ang(v: Float) = start + sweep * (v / maxRpm).coerceIn(0f, 1f)

        arc.strokeWidth = stroke
        arc.color = line
        cv.drawArc(rect, start, sweep, false, arc)
        arc.color = (hot and 0x00FFFFFF) or 0x55000000
        cv.drawArc(rect, ang(redline), ang(maxRpm) - ang(redline), false, arc)
        if (rpm > 0) {
            arc.color = if (rpm >= redline) hot else acc
            cv.drawArc(rect, start, (ang(rpm.toFloat()) - start).coerceAtLeast(1f), false, arc)
        }

        // marcações a cada 1000 rpm, números a cada 2000
        tick.strokeWidth = s * 0.008f
        txt.textSize = s * 0.07f
        txt.typeface = Typeface.DEFAULT
        txt.color = dim
        for (k in 0..12) {
            val a = Math.toRadians(ang(k * 1000f).toDouble())
            val r0 = r - stroke * 0.9f
            val r1 = r - stroke * (if (k % 2 == 0) 1.6f else 1.3f)
            tick.color = if (k * 1000 >= redline) hot else dim
            cv.drawLine(
                cx + r0 * cos(a).toFloat(), cy + r0 * sin(a).toFloat(),
                cx + r1 * cos(a).toFloat(), cy + r1 * sin(a).toFloat(), tick
            )
            if (k % 2 == 0) {
                val rt = r - stroke * 2.5f
                cv.drawText("$k", cx + rt * cos(a).toFloat(), cy + rt * sin(a).toFloat() + txt.textSize / 3, txt)
            }
        }

        // marcha
        txt.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        txt.textSize = s * 0.40f
        txt.color = if (live) ink else dim
        cv.drawText(gear, cx, cy + txt.textSize * 0.36f, txt)

        // rpm
        txt.typeface = Typeface.DEFAULT
        txt.textSize = s * 0.085f
        txt.color = if (rpm >= redline) hot else dim
        cv.drawText(if (live) "$rpm rpm" else "– rpm", cx, cy + s * 0.33f, txt)
    }
}
