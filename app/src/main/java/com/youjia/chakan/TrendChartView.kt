package com.youjia.chakan

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.PointKind
import com.youjia.chakan.data.TrendPoint
import java.util.Locale

/**
 * 平滑走势图：每个调价窗口一个点，单调三次插值（不会在两点之间冲高/探底）。
 * 手指按住左右拖动时吸附到最近的点，回调 onSelect。路径只在数据或尺寸变化时重建。
 */
class TrendChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var onSelect: ((Int) -> Unit)? = null
    private var pts: List<TrendPoint> = emptyList()
    var selected: Int = -1
        private set

    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private fun c(id: Int) = ContextCompat.getColor(context, id)

    private val cLine = c(R.color.chartLine)
    private val cUp = c(R.color.up)
    private val cDown = c(R.color.down)
    private val cStall = c(R.color.stall)
    private val cPredict = c(R.color.predict)
    private val cSurface = c(R.color.surface)

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cLine; strokeWidth = 2.0f * dp; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val dashLine = Paint(line).apply { color = cPredict; strokeWidth = 1.8f * dp; pathEffect = DashPathEffect(floatArrayOf(6f * dp, 5f * dp), 0f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val grid = Paint().apply { color = c(R.color.chartGrid); strokeWidth = 1f * dp }
    private val axisText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(R.color.chartAxis); textSize = 11f * sp }
    private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f * dp }
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c(R.color.chartAxis); strokeWidth = 1f * dp; style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(4f * dp, 4f * dp), 0f)
    }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(R.color.bubbleBg) }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(R.color.bubbleText); textSize = 12f * sp; isFakeBoldText = true }

    private val padL get() = 42f * dp
    private val padR get() = 16f * dp
    private val padT get() = 40f * dp
    private val padB get() = 26f * dp

    private var yMin = 0.0; private var yMax = 1.0; private var yStep = 0.1
    private var xs = FloatArray(0); private var ys = FloatArray(0)
    private val curve = Path(); private val area = Path(); private val predictPath = Path()
    private var realCount = 0

    fun setData(points: List<TrendPoint>, select: Int = points.indexOfLast { it.kind != PointKind.PREDICTED }) {
        pts = points
        realCount = points.count { it.kind != PointKind.PREDICTED }
        selected = if (points.isEmpty()) -1 else select.coerceIn(0, points.size - 1)
        computeY(); rebuild(); invalidate()
        if (selected >= 0) onSelect?.invoke(selected)
    }

    private fun computeY() {
        if (pts.isEmpty()) return
        val lo = pts.minOf { it.price }; val hi = pts.maxOf { it.price }
        val span = maxOf(hi - lo, 0.2)
        val raw = span / 4
        yStep = listOf(0.05, 0.1, 0.2, 0.25, 0.5, 1.0, 2.0).firstOrNull { it >= raw } ?: 2.0
        yMin = Math.floor((lo - span * 0.06) / yStep) * yStep
        yMax = Math.ceil((hi + span * 0.06) / yStep) * yStep
        if (yMax - yMin < yStep * 2) yMax = yMin + yStep * 2
    }

    private fun firstDay() = pts.first().day
    private fun lastDay() = maxOf(pts.last().day, firstDay() + 1)

    private fun xOf(day: Long): Float {
        val w = width - padL - padR
        return padL + w * ((day - firstDay()).toFloat() / (lastDay() - firstDay()).toFloat())
    }

    private fun yOf(v: Double): Float {
        val h = height - padT - padB
        return (padT + h * (1 - (v - yMin) / (yMax - yMin))).toFloat()
    }

    fun xForIndex(i: Int): Float = xs[i]
    fun yForIndex(i: Int): Float = ys[i]

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fill.shader = LinearGradient(0f, padT, 0f, h - padB,
            c(R.color.chartFill), c(R.color.chartFill) and 0x00FFFFFF, Shader.TileMode.CLAMP)
        rebuild()
    }

    /** 单调三次（Fritsch–Carlson）插值生成平滑路径。 */
    private fun rebuild() {
        curve.reset(); area.reset(); predictPath.reset()
        if (pts.isEmpty() || width == 0) return
        xs = FloatArray(pts.size) { xOf(pts[it].day) }
        ys = FloatArray(pts.size) { yOf(pts[it].price) }
        val n = realCount
        if (n == 0) return
        val t = FloatArray(n)
        val m = FloatArray(maxOf(n - 1, 0)) { i -> val dx = xs[i + 1] - xs[i]; if (dx > 0f) (ys[i + 1] - ys[i]) / dx else 0f }
        if (n >= 2) {
            t[0] = m[0]; t[n - 1] = m[n - 2]
            for (i in 1 until n - 1) t[i] = if (m[i - 1] * m[i] <= 0f) 0f else (m[i - 1] + m[i]) / 2f
            for (i in 0 until n - 1) {
                if (m[i] == 0f) { t[i] = 0f; t[i + 1] = 0f; continue }
                val a = t[i] / m[i]; val b = t[i + 1] / m[i]
                val s = a * a + b * b
                if (s > 9f) { val tau = 3f / Math.sqrt(s.toDouble()).toFloat(); t[i] = tau * a * m[i]; t[i + 1] = tau * b * m[i] }
            }
        }
        curve.moveTo(xs[0], ys[0])
        for (i in 0 until n - 1) {
            val dx = (xs[i + 1] - xs[i]) / 3f
            curve.cubicTo(xs[i] + dx, ys[i] + t[i] * dx, xs[i + 1] - dx, ys[i + 1] - t[i + 1] * dx, xs[i + 1], ys[i + 1])
        }
        val baseY = (height - padB).toFloat()
        area.set(curve)
        area.lineTo(xs[n - 1], baseY); area.lineTo(xs[0], baseY); area.close()
        if (pts.size > n) { predictPath.moveTo(xs[n - 1], ys[n - 1]); predictPath.lineTo(xs[n], ys[n]) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize((240 * dp).toInt(), heightMeasureSpec))
    }

    private fun kindColor(k: PointKind) = when (k) {
        PointKind.UP -> cUp; PointKind.DOWN -> cDown; PointKind.STALLED -> cStall; PointKind.PREDICTED -> cPredict; PointKind.FLAT -> cLine
    }

    private fun drawMarker(cv: Canvas, i: Int, r: Float) {
        val p = pts[i]; val col = kindColor(p.kind)
        val hollow = p.kind == PointKind.STALLED || p.kind == PointKind.PREDICTED || p.estimated
        dotFill.color = cSurface
        cv.drawCircle(xs[i], ys[i], r + 1.5f * dp, dotFill)
        if (hollow) {
            dotStroke.color = col
            dotStroke.pathEffect = if (p.kind == PointKind.PREDICTED) DashPathEffect(floatArrayOf(2.5f * dp, 2f * dp), 0f) else null
            cv.drawCircle(xs[i], ys[i], r, dotStroke)
        } else { dotFill.color = col; cv.drawCircle(xs[i], ys[i], r, dotFill) }
    }

    override fun onDraw(cv: Canvas) {
        if (pts.isEmpty() || xs.size != pts.size) return
        val baseY = height - padB
        // 网格与 Y 轴
        var v = yMin
        while (v <= yMax + 1e-6) {
            val y = yOf(v)
            cv.drawLine(padL, y, width - padR, y, grid)
            val t = String.format(Locale.US, if (yStep < 1) "%.2f" else "%.1f", v)
            cv.drawText(t, padL - 6 * dp - axisText.measureText(t), y + 4 * dp, axisText)
            v += yStep
        }
        // X 轴日期
        val span = lastDay() - firstDay()
        // 标签个数随可用宽度变化（小屏/大字体时减少），并跳过与前一个重叠的标签
        val sample = axisText.measureText(if (span > 365 * 6) "2026" else "2026.10")
        val n = ((width - padL - padR) / (sample + 14 * dp)).toInt().coerceIn(2, 5)
        var lastRight = Float.NEGATIVE_INFINITY
        for (k in 0 until n) {
            val d = firstDay() + span * k / (n - 1)
            val (yy, mm, _) = Dates.fromEpochDay(d)
            val t = if (span > 365 * 6) "$yy" else "$yy.$mm"
            val tw = axisText.measureText(t)
            val tx = (xOf(d) - tw / 2).coerceIn(padL - 4 * dp, width - padR - tw)
            if (tx < lastRight + 8 * dp) continue
            cv.drawText(t, tx, height - 8 * dp, axisText)
            lastRight = tx + tw
        }
        cv.drawPath(area, fill)
        cv.drawPath(curve, line)
        if (!predictPath.isEmpty) cv.drawPath(predictPath, dashLine)
        // 点：密集时隐藏（预计点始终显示）
        if (pts.size <= 80) {
            val r = if (pts.size <= 40) 3.6f * dp else 2.6f * dp
            for (i in pts.indices) drawMarker(cv, i, r)
        } else if (pts.size > realCount) drawMarker(cv, pts.size - 1, 4.5f * dp)
        if (pts.size in (realCount + 1)..80) drawMarker(cv, pts.size - 1, 4.5f * dp)
        // 选中
        if (selected >= 0) {
            val p = pts[selected]
            val x = xs[selected]; val y = ys[selected]
            cv.drawLine(x, padT - 2 * dp, x, baseY, guide)
            drawMarker(cv, selected, 6f * dp)
            val label = "${Dates.fromEpochDay(p.day - 1).let { "${it.second}月${it.third}日" }} · ${String.format(Locale.US, "%.2f", p.price)}" +
                if (p.kind == PointKind.PREDICTED) "（预计）" else ""
            val tw = bubbleText.measureText(label)
            val bw = tw + 16 * dp; val bh = 24 * dp
            val bx = (x - bw / 2).coerceIn(padL - 6 * dp, width - padR - bw + 6 * dp)
            val by = 6 * dp
            cv.drawRoundRect(RectF(bx, by, bx + bw, by + bh), 12 * dp, 12 * dp, bubble)
            cv.drawText(label, bx + 8 * dp, by + bh / 2 + 4.3f * dp, bubbleText)
        }
    }

    private fun nearest(x: Float): Int {
        var lo = 0; var hi = xs.size - 1
        while (lo < hi) { val mid = (lo + hi) / 2; if (xs[mid] < x) lo = mid + 1 else hi = mid }
        return if (lo > 0 && Math.abs(xs[lo - 1] - x) <= Math.abs(xs[lo] - x)) lo - 1 else lo
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pts.isEmpty() || xs.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = nearest(e.x)
                if (i != selected) { selected = i; invalidate(); onSelect?.invoke(i) }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { parent?.requestDisallowInterceptTouchEvent(false); return true }
        }
        return super.onTouchEvent(e)
    }
}
