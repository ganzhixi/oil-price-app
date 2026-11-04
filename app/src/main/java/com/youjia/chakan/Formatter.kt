package com.youjia.chakan

import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.Forecast
import com.youjia.chakan.data.OilInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 文本格式化（纯 Kotlin，可单测）。 */
object Formatter {
    const val NA = "暂无"
    private const val GASOLINE_L_PER_TON = 1351.0  // 汽油约 0.74 kg/L
    private const val DIESEL_L_PER_TON = 1190.0    // 柴油约 0.84 kg/L

    fun price(v: Double?): String = v?.let { String.format(Locale.US, "%.2f", it) } ?: NA

    fun change(v: Double?): String? = when {
        v == null -> null
        v > 0.0001 -> String.format(Locale.US, "↑%.2f", v)
        v < -0.0001 -> String.format(Locale.US, "↓%.2f", -v)
        else -> "持平"
    }

    private fun md(day: Long): String { val (_, m, d) = Dates.fromEpochDay(day); return "${m}月${d}日" }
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

    /** 首页大卡片：窗口日期（不含年份） */
    fun heroWindow(info: OilInfo): String {
        val w = Dates.parse(info.nextWindow) ?: return NA
        return "${md(w)} 24时"
    }

    fun countdown(info: OilInfo, today: Long): String? {
        val w = Dates.parse(info.nextWindow) ?: return null
        val left = w - today
        val base = when { left == 0L -> "今晚调价"; left > 0 -> "还有 ${left} 天"; else -> return null }
        return if (info.nextWindowEstimated) "$base · 推算" else base
    }

    /** 机构预测汇总：文字 + 方向（1 上调，-1 下调，0 搁浅），无预测返回 null。 */
    fun heroForecast(info: OilInfo): Pair<String, Int>? {
        val fs = info.forecasts
        if (fs.isEmpty()) return null
        val moving = fs.filter { !it.stalled && it.perTon != null }
        if (moving.isEmpty()) return "预计本轮搁浅（不调整）" to 0
        val ups = moving.filter { it.perTon!! > 0 }; val downs = moving.filter { it.perTon!! < 0 }
        val group = if (ups.size >= downs.size) ups else downs
        val dir = if (group === ups) 1 else -1
        val vals = group.map { Math.abs(it.perTon!!) }.sorted()
        val ton = if (vals.first() == vals.last()) "${vals.first()}" else "${vals.first()}~${vals.last()}"
        val perL = vals.average() / GASOLINE_L_PER_TON
        return String.format(Locale.US, "%s %s 元/吨 · 92号约%s%.2f 元/升",
            if (dir > 0) "预计上调" else "预计下调", ton, if (dir > 0) "+" else "-", perL) to dir
    }
}
