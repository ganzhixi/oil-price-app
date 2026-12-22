package com.youjia.chakan

import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.Forecast
import com.youjia.chakan.data.Grade
import com.youjia.chakan.data.OilInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 文本格式化（纯 Kotlin，可单测）。 */
object Formatter {
    const val NA = "暂无"
    private const val GASOLINE_L_PER_TON = 1351.0  // 汽油约 0.74 kg/L
    private const val DIESEL_L_PER_TON = 1190.0    // 柴油约 0.84 kg/L
    private const val TANK_LITERS = 50

    fun price(v: Double?): String = v?.let { String.format(Locale.US, "%.2f", it) } ?: NA

    fun change(v: Double?): String? = when {
        v == null -> null
        v > 0.0001 -> String.format(Locale.US, "↑%.2f", v)
        v < -0.0001 -> String.format(Locale.US, "↓%.2f", -v)
        else -> "持平"
    }

    fun md(day: Long): String { val (_, m, d) = Dates.fromEpochDay(day); return "${m}月${d}日" }
    private fun ymd(day: Long): String { val (y, m, d) = Dates.fromEpochDay(day); return "${y}年${m}月${d}日" }

    /** 执行日 2026-09-25 → “2026年9月24日24时（9月25日起执行）” */
    fun lastAdjust(info: OilInfo): String {
        val eff = Dates.parse(info.effectiveDate) ?: return NA
        return "${ymd(eff - 1)}24时（${md(eff)}起执行）"
    }

    fun nationalAdjust(info: OilInfo): String? {
        val g = info.nationalGasolinePerTon; val d = info.nationalDieselPerTon
        if (g == null && d == null) return null
        fun f(x: Int?) = when { x == null -> NA; x > 0 -> "上调${x}元/吨"; x < 0 -> "下调${-x}元/吨"; else -> "不变" }
        return "汽油${f(g)}，柴油${f(d)}"
    }

    fun nextWindow(info: OilInfo, today: Long): String {
        val w = Dates.parse(info.nextWindow) ?: return NA
        val left = w - today
        val tail = when {
            left == 0L -> "（今晚）"
            left > 0 -> "（还有${left}天）"
            else -> "（已过）"
        }
        val est = if (info.nextWindowEstimated) "，按10个工作日推算" else ""
        return "${ymd(w)}24时$tail".let { if (est.isEmpty()) it else it.dropLast(1) + est + "）" }
    }

    fun forecastLine(f: Forecast): String {
        val sb = StringBuilder(f.agency).append("：")
        val t = f.perTon
        when {
            f.stalled -> sb.append("预计搁浅（不调整）").also { if (t != null && t != 0) sb.append("，测算${if (t > 0) "+" else ""}${t}元/吨") }
            t != null -> {
                sb.append(if (t > 0) "预计上调" else "预计下调").append(Math.abs(t)).append("元/吨")
                sb.append(String.format(Locale.US, "（约合汽油%.2f元/升、柴油%.2f元/升）",
                    Math.abs(t) / GASOLINE_L_PER_TON, Math.abs(t) / DIESEL_L_PER_TON))
            }
            else -> sb.append(NA)
        }
        val extra = ArrayList<String>()
        f.changeRate?.let { extra.add("原油变化率$it") }
        f.workday?.let { extra.add("第${it}个工作日") }
        f.updated?.let { u -> Dates.parse(u)?.let { extra.add("${md(it)}更新") } }
        if (extra.isNotEmpty()) sb.append("\n").append(extra.joinToString("，"))
        return sb.toString()
    }

    fun forecasts(info: OilInfo): String =
        if (info.forecasts.isEmpty()) NA else info.forecasts.joinToString("\n\n") { forecastLine(it) }

    fun fetchTime(ms: Long): String = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).apply { timeZone = Dates.CHINA }.format(Date(ms))

    fun countdown(info: OilInfo, today: Long): String? {
        val left = (Dates.parse(info.nextWindow) ?: return null) - today
        return when { left == 0L -> "今晚"; left > 0 -> "还有 $left 天"; else -> null }
    }

    /** 机构预测汇总。dir：1 上调，-1 下调，0 搁浅；perTon、perLiter 带正负号，搁浅时为 0。 */
    data class ForecastSummary(val dir: Int, val perTon: Int, val perLiter: Double, val forecasts: List<Forecast>)

    /** 只汇总针对下一个窗口的预测；机构方向不一致时取多数一方的平均值。没有预测返回 null。 */
    fun forecastSummary(info: OilInfo, grade: Grade): ForecastSummary? {
        val window = Dates.parse(info.nextWindow)
        val fs = info.forecasts.filter { f -> (f.stalled || f.perTon != null) && (Dates.parse(f.windowDate)?.let { it == window } ?: true) }
        if (fs.isEmpty()) return null
        val moving = fs.filter { !it.stalled && it.perTon != 0 }
        if (moving.isEmpty()) return ForecastSummary(0, 0, 0.0, fs)
        val (ups, downs) = moving.partition { it.perTon!! > 0 }
        val group = if (ups.size >= downs.size) ups else downs
        val avg = group.map { it.perTon!! }.average()
        val perLiter = avg / (if (grade == Grade.P0) DIESEL_L_PER_TON else GASOLINE_L_PER_TON)
        return ForecastSummary(if (avg > 0) 1 else -1, Math.round(avg).toInt(), perLiter, fs)
    }

    fun forecastTitle(s: ForecastSummary): String = when {
        s.dir > 0 -> String.format(Locale.US, "预计上调 %.2f 元/升", s.perLiter)
        s.dir < 0 -> String.format(Locale.US, "预计下调 %.2f 元/升", -s.perLiter)
        else -> "预计本轮不调价"
    }

    /** “92号约 8.02 → 7.83，加满 50 升约省 9.5 元” */
    fun forecastEffect(s: ForecastSummary, grade: Grade, price: Double?): String? {
        if (price == null) return null
        if (s.dir == 0) return "${grade.key}号预计维持 ${price(price)}"
        return String.format(Locale.US, "%s号约 %.2f → %.2f，加满 %d 升约%s %.1f 元", grade.key, price, price + s.perLiter,
            TANK_LITERS, if (s.dir > 0) "多花" else "省", Math.abs(s.perLiter) * TANK_LITERS)
    }

    /** 禁止在这段文字中间换行。 */
    fun unbroken(s: String): String = s.replace(' ', '\u00A0').toList().joinToString("\u2060")

    fun perTon(v: Int): String = (if (v > 0) "+" else if (v < 0) "−" else "") + Math.abs(v)

    fun agencyForecast(f: Forecast): String = f.agency + " " + if (f.stalled || f.perTon == null || f.perTon == 0) "搁浅" else "${perTon(f.perTon)} 元/吨"
}
