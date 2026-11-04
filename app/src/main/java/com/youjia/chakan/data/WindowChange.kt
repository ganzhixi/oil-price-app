package com.youjia.chakan.data

/**
 * 首页角标用的“最近一次调价窗口”变化。
 * 优先复用走势图同一套 Trend.timeline（含搁浅窗口合成）；
 * 尚无历史缓存时，用 AdjustCalendar.skippedWindows 判断最近窗口是否搁浅，
 * 避免继续展示东方财富上一次真正调价记录里的 ↑/↓。
 */
object WindowChange {
    data class Result(
        val change: Double?,
        val kind: PointKind,
        /** 窗口日（当日 24 时），不是执行日 */
        val windowDay: Long?,
        val fromHistory: Boolean,
    )

    fun forGrade(history: ProvinceHistory?, grade: Grade, info: OilInfo, today: Long): Result? {
        if (grade == Grade.P98) return null
        if (history != null) {
            val last = Trend.latest(history, grade, today) ?: return null
            // 无较上次数据的首个点不显示角标
            if (last.change == null) return null
            return Result(last.change, last.kind, last.day - 1, fromHistory = true)
        }
        return fallback(info, grade, today)
    }

    /** 任一品种上最近窗口是否搁浅（用于调价信息说明）。 */
    fun latestStallWindow(history: ProvinceHistory?, info: OilInfo, today: Long): Long? {
        val g = when {
            info.p92 != null -> Grade.P92
            info.p0 != null -> Grade.P0
            info.p95 != null -> Grade.P95
            info.p89 != null -> Grade.P89
            else -> return null
        }
        val r = forGrade(history, g, info, today) ?: return null
        return if (r.kind == PointKind.STALLED || (r.change != null && kotlin.math.abs(r.change) < 0.001)) r.windowDay else null
    }

    private fun fallback(info: OilInfo, grade: Grade, today: Long): Result? {
        val raw = when (grade) {
            Grade.P92 -> info.chg92
            Grade.P0 -> info.chg0
            else -> null
        } ?: return null
        val eff = Dates.parse(info.effectiveDate)
        if (eff != null) {
            val skipped = AdjustCalendar.skippedWindows(eff, null, today)
            if (!skipped.isNullOrEmpty()) {
                return Result(0.0, PointKind.STALLED, skipped.last(), fromHistory = false)
            }
        }
        val kind = when {
            raw > 0.001 -> PointKind.UP
            raw < -0.001 -> PointKind.DOWN
            else -> PointKind.FLAT
        }
        return Result(raw, kind, eff?.let { it - 1 }, fromHistory = false)
    }
}
