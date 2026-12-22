package com.youjia.chakan

import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.Forecast
import com.youjia.chakan.data.PointKind
import com.youjia.chakan.data.TrendPoint
import com.youjia.chakan.data.TrendStats
import java.util.Locale

/** 走势页文字（纯 Kotlin）。 */
object TrendText {
    fun ymd(day: Long): String { val (y, m, d) = Dates.fromEpochDay(day); return "${y}年${m}月${d}日" }
    fun md(day: Long): String { val (_, m, d) = Dates.fromEpochDay(day); return "${m}月${d}日" }
    fun f2(v: Double) = String.format(Locale.US, "%.2f", v)

    fun kindLabel(p: TrendPoint): String = when (p.kind) {
        PointKind.UP -> "上调"; PointKind.DOWN -> "下调"; PointKind.STALLED -> "搁浅"
        PointKind.PREDICTED -> "预计"; PointKind.FLAT -> if (p.change == null) "首条记录" else "持平"
    }

    /** 执行日 → “2026年9月24日24时”，下一行“9月25日起执行” */
    fun adjustDate(p: TrendPoint) = "${ymd(p.day - 1)}24时\n${md(p.day)}起执行"
    fun windowDate(p: TrendPoint) = "${ymd(p.day - 1)}24时"

    fun price(p: TrendPoint) = "${f2(p.price)} 元/升"

    /** 返回文字及方向（1 涨，-1 跌，0 持平/无） */
    fun change(p: TrendPoint): Pair<String, Int> {
        val c = p.change ?: return "—（最早一条记录）" to 0
        return when {
            c > 0.0001 -> "↑${f2(c)} 元/升" to 1
            c < -0.0001 -> "↓${f2(-c)} 元/升" to -1
            else -> "持平" to 0
        }
    }

    fun national(p: TrendPoint): String {
        if (p.kind == PointKind.STALLED) return "本次窗口搁浅，价格未调整"
        if (p.nationalGasoline == null && p.nationalDiesel == null) return Formatter.NA
        fun f(x: Int?) = when { x == null -> Formatter.NA; x > 0 -> "上调${x}元/吨"; x < 0 -> "下调${-x}元/吨"; else -> "不变" }
        return "汽油${f(p.nationalGasoline)}，柴油${f(p.nationalDiesel)}"
    }

    fun duration(p: TrendPoint, today: Long): String {
        val next = p.nextDay
        return if (next == null) "至今（已${maxOf(0L, today - p.day + 1)}天）"
        else "${next - p.day}天（${md(p.day)}—${ymd(next - 1)}）"
    }

    fun countdown(p: TrendPoint, today: Long): String {
        val left = (p.day - 1) - today
        return when { left == 0L -> "今晚24时"; left > 0 -> "还有${left}天"; else -> "" }
    }

    fun forecastLines(fs: List<Forecast>): String = fs.joinToString("\n") { f ->
        val t = f.perTon
        f.agency + "：" + when {
            f.stalled -> "预计搁浅"
            t != null && t > 0 -> "预计上调${t}元/吨"
            t != null && t < 0 -> "预计下调${-t}元/吨"
            else -> Formatter.NA
        }
    }

    fun summaryCounts(s: TrendStats): String =
        "上调 ${s.ups} 次 · 下调 ${s.downs} 次 · 搁浅 ${s.stalls} 次" + (if (s.flats > 0) " · 持平 ${s.flats} 次" else "")

    fun summary(s: TrendStats): String =
        "当前 ${f2(s.current.price)} 元/升\n" +
            "区间最高 ${f2(s.max.price)}（${ymd(s.max.day)}）\n" +
            "区间最低 ${f2(s.min.price)}（${ymd(s.min.day)}）\n" + summaryCounts(s)
}
