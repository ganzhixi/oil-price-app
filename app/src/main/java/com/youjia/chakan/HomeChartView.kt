package com.youjia.chakan

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.TrendPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 首页走势图：画面正中的竖线固定不动，默认对准今天；左右拖动移动曲线，松手后吸附到最近的调价点。
 * [reset] 回到今天，由界面在离开时调用。
 */
class HomeChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    /** day 为执行日（窗口日次日），与 TrendPoint 一致。 */
    private class Node(val day: Long, val price: Double, val isToday: Boolean = false, val predicted: Boolean = false)

    /** 位置变化时回调，参数为是否停在今天。 */
    var onPositionChanged: ((atLatest: Boolean) -> Unit)? = null

    /** 拖动期间为 true，供外层下拉刷新避让。 */
    var isDragging = false
        private set

    /** 画面正中对应的日期（epochDay，可为小数）。 */
    var centerDay = 0.0
        private set
    val isAtLatest: Boolean get() = abs(centerDay - today) < 0.01

    private var today = 0L
    private var nodes: List<Node> = emptyList()
    private var slopes = DoubleArray(0)
    private var predicted: Node? = null
    private var predictedUntil = 0L

    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private fun c(id: Int) = ContextCompat.getColor(context, id)
    private val pxPerDay = 3f * dp

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c(R.color.chartLine); style = Paint.Style.STROKE; strokeWidth = 2.2f * dp
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val dash = Paint(line).apply {
        color = c(R.color.predict); strokeWidth = 2f * dp; strokeCap = Paint.Cap.BUTT
        pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
    }
    private val fill = Paint().apply { color = c(R.color.chartFill) }
    private val axis = Paint().apply { color = c(R.color.divider); strokeWidth = dp }
    private val marker = Paint().apply { color = c(R.color.ink); alpha = 90; strokeWidth = dp }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val axisText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(R.color.chartAxis); textSize = 12f * sp; textAlign = Paint.Align.CENTER }
    private val predictText = Paint(axisText).apply { color = c(R.color.predict); textAlign = Paint.Align.LEFT }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c(R.color.ink) }
    private val pillText = Paint(axisText).apply { color = c(R.color.onInk); isFakeBoldText = true }
    private val curve = Path()
    private val area = Path()
    private val dashPath = Path()

    private val labelH get() = pillText.textSize + 10f * dp
    private val plotTop get() = labelH + 12f * dp
    private val baseY get() = height - axisText.textSize - 10f * dp

    /**
     * @param keepPosition 数据刷新时为 true，用户正在看的位置不变；切换省份或油号时为 false。
     */
    fun setData(points: List<TrendPoint>, predictedPoint: TrendPoint?, predictedUntil: Long, today: Long, keepPosition: Boolean) {
        val stay = keepPosition && nodes.isNotEmpty() && !isAtLatest
        val list = points.map { Node(it.day, it.price, isToday = it.day == today) }.toMutableList()
        if (list.none { it.isToday }) {
            val i = list.indexOfLast { it.day < today }
            if (i >= 0) list.add(i + 1, Node(today, list[i].price, isToday = true))
        }
        this.today = today
        nodes = list
        slopes = monotoneSlopes(list)
        predicted = predictedPoint?.takeIf { p -> list.isNotEmpty() && p.day > list.last().day }
            ?.let { Node(it.day, it.price, predicted = true) }
        this.predictedUntil = predictedUntil
        if (stay) moveTo(centerDay) else reset()
        invalidate()
    }

    /** 立即回到今天。 */
    fun reset() {
        settle?.cancel()
        isDragging = false
        moveTo(today.toDouble())
    }

    fun animateToLatest() = animateTo(today.toDouble())

    /** 画面正中所指的内容，例如“今天”“11月26日 8.02”“12月24日 预计 7.83”。 */
    fun centerLabel(): String {
        val n = nearest(centerDay) ?: return ""
        if (n.isToday) return "今天"
        val (y, m, d) = Dates.fromEpochDay(n.day - 1)
        val year = if (y == Dates.fromEpochDay(today).first) "" else "${y}年"
        return "$year${m}月${d}日 " + (if (n.predicted) "预计 " else "") + price(n.price)
    }

    private fun price(v: Double) = String.format(Locale.US, "%.2f", v)
    private fun stops() = nodes + listOfNotNull(predicted)
    private fun nearest(day: Double) = stops().minByOrNull { abs(it.day - day) }

    private fun moveTo(day: Double) {
        val s = stops()
        centerDay = if (s.isEmpty()) today.toDouble() else day.coerceIn(s.first().day.toDouble(), s.last().day.toDouble())
        onPositionChanged?.invoke(isAtLatest)
        invalidate()
    }

    private fun monotoneSlopes(p: List<Node>): DoubleArray {
        val n = p.size
        val t = DoubleArray(n)
        if (n < 2) return t
        val m = DoubleArray(n - 1) { (p[it + 1].price - p[it].price) / (p[it + 1].day - p[it].day) }
        t[0] = m[0]; t[n - 1] = m[n - 2]
        for (i in 1 until n - 1) t[i] = if (m[i - 1] * m[i] <= 0) 0.0 else (m[i - 1] + m[i]) / 2
        for (i in 0 until n - 1) {
            if (m[i] == 0.0) { t[i] = 0.0; t[i + 1] = 0.0; continue }
            val a = t[i] / m[i]; val b = t[i + 1] / m[i]; val s = a * a + b * b
            if (s > 9) { val k = 3 / sqrt(s); t[i] = k * a * m[i]; t[i + 1] = k * b * m[i] }
        }
        return t
    }

    /** 曲线在某天的高度，与绘制用的三次曲线一致。 */
    private fun curveAt(day: Double): Double {
        val p = predicted
        if (day >= nodes.last().day) {
            if (p == null) return nodes.last().price
            val f = ((day - nodes.last().day) / (p.day - nodes.last().day)).coerceIn(0.0, 1.0)
            return nodes.last().price + (p.price - nodes.last().price) * f
        }
        val i = nodes.indexOfLast { it.day <= day }
        if (i < 0) return nodes.first().price
        val a = nodes[i]; val b = nodes[i + 1]
        val h = (b.day - a.day).toDouble(); val u = (day - a.day) / h
        return a.price * (1 + 2 * u) * (1 - u) * (1 - u) + slopes[i] * h * u * (1 - u) * (1 - u) +
            b.price * u * u * (3 - 2 * u) + slopes[i + 1] * h * u * u * (u - 1)
    }

    override fun onDraw(cv: Canvas) {
        if (nodes.isEmpty() || width == 0) return
        val half = width / 2f
        val left = centerDay - half / pxPerDay; val right = centerDay + half / pxPerDay
        fun x(day: Double) = half + ((day - centerDay) * pxPerDay).toFloat()

        // 纵轴跟随可见区间：含两端截断处，拖动时连续变化不会跳
        val seen = stops().filter { it.day >= left && it.day <= right }.map { it.price } +
            curveAt(maxOf(left, nodes.first().day.toDouble())) + curveAt(right)
        var lo = seen.min(); var hi = seen.max()
        if (hi - lo < MIN_SPAN) { val mid = (hi + lo) / 2; lo = mid - MIN_SPAN / 2; hi = mid + MIN_SPAN / 2 }
        val top = plotTop; val bottom = baseY - 14f * dp
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()

        cv.drawLine(0f, baseY, width.toFloat(), baseY, axis)
        drawMonths(cv, left, right, ::x)

        val from = nodes.indexOfLast { it.day <= left }.coerceAtLeast(0)
        val to = nodes.indexOfFirst { it.day >= right }.let { if (it < 0) nodes.size - 1 else it }
        if (from < to) {
            curve.reset()
            curve.moveTo(x(nodes[from].day.toDouble()), y(nodes[from].price))
            for (i in from until to) {
                val a = nodes[i]; val b = nodes[i + 1]; val h = (b.day - a.day) / 3.0
                curve.cubicTo(x(a.day + h), y(a.price + slopes[i] * h), x(b.day - h), y(b.price - slopes[i + 1] * h),
                    x(b.day.toDouble()), y(b.price))
            }
            area.set(curve)
            area.lineTo(x(nodes[to].day.toDouble()), baseY); area.lineTo(x(nodes[from].day.toDouble()), baseY); area.close()
            cv.drawPath(area, fill)
            cv.drawPath(curve, line)
        }
        val center = nearest(centerDay)
        predicted?.let { p ->
            val px = x(p.day.toDouble()); val py = y(p.price); val last = nodes.last()
            val end = x(maxOf(predictedUntil, p.day).toDouble())
            dashPath.reset()
            dashPath.moveTo(x(last.day.toDouble()), y(last.price)); dashPath.lineTo(px, py); dashPath.lineTo(end, py)
            cv.drawPath(dashPath, dash)
            if (center?.predicted != true) cv.drawText("预计 ${price(p.price)}", end + 6f * dp, py + predictText.textSize * 0.36f, predictText)
        }

        cv.drawLine(half, labelH, half, baseY, marker)
        val cy = y(curveAt(centerDay))
        dot.color = c(R.color.bg); cv.drawCircle(half, cy, 8f * dp, dot)
        dot.color = c(if (center?.predicted == true) R.color.predict else R.color.ink); cv.drawCircle(half, cy, 5.5f * dp, dot)

        val label = centerLabel()
        val w = pillText.measureText(label) + 20f * dp
        cv.drawRoundRect(half - w / 2, 0f, half + w / 2, labelH, labelH / 2, labelH / 2, pill)
        cv.drawText(label, half, labelH / 2 + pillText.textSize * 0.36f, pillText)
    }

    private fun drawMonths(cv: Canvas, left: Double, right: Double, x: (Double) -> Float) {
        var (year, month, _) = Dates.fromEpochDay(left.toLong())
        while (true) {
            val day = Dates.toEpochDay(year, month, 1)
            if (day > right + 15) return
            cv.drawText(if (month == 1) "${year}年" else "${month}月", x(day.toDouble()), height - 4f * dp, axisText)
            if (month == 12) { month = 1; year++ } else month++
        }
    }

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val maxFling = ViewConfiguration.get(ctx).scaledMaximumFlingVelocity.toFloat()
    private var settle: ValueAnimator? = null
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var caughtMoving = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (nodes.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                caughtMoving = settle?.isRunning == true
                settle?.cancel()
                downX = e.x; downY = e.y; lastX = e.x
                tracker = VelocityTracker.obtain().also { it.addMovement(e) }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(e)
                val dx = abs(e.x - downX)
                if (!isDragging && dx > slop && dx > abs(e.y - downY)) {
                    isDragging = true
                    lastX = e.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (isDragging) { moveTo(centerDay - (e.x - lastX) / pxPerDay); lastX = e.x }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = e.actionMasked == MotionEvent.ACTION_UP
                if (isDragging || caughtMoving) {
                    val v = if (up && isDragging) tracker?.run { computeCurrentVelocity(1000, maxFling); xVelocity } ?: 0f else 0f
                    nearest(centerDay - v * FLING_SECONDS / pxPerDay)?.let { animateTo(it.day.toDouble()) }
                } else if (up && abs(e.x - downX) <= slop && abs(e.y - downY) <= slop) performClick()
                isDragging = false
                tracker?.recycle(); tracker = null
            }
        }
        return true
    }

    private fun animateTo(day: Double) {
        settle?.cancel()
        val from = centerDay
        settle = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (220 + abs(day - from) * pxPerDay / dp * 0.35).toLong().coerceAtMost(650)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { moveTo(from + (day - from) * it.animatedFraction) }
            start()
        }
    }

    override fun onDetachedFromWindow() { settle?.cancel(); super.onDetachedFromWindow() }

    private companion object {
        /** 纵轴最小跨度（元），避免价格平稳时把小波动放大。 */
        const val MIN_SPAN = 0.6
        const val FLING_SECONDS = 0.3f
    }
}
