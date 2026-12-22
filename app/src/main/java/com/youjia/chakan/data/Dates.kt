package com.youjia.chakan.data

import java.util.Calendar
import java.util.TimeZone

/** 不依赖 java.time（minSdk 21）的简单日期工具，日期以 epochDay（1970-01-01 起天数）表示。 */
object Dates {
    val CHINA: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    fun toEpochDay(y: Int, m: Int, d: Int): Long {
        val yy = if (m <= 2) y - 1 else y
        val era = Math.floorDiv(yy, 400)
        val yoe = yy - era * 400
        val mp = (m + 9) % 12
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era.toLong() * 146097 + doe - 719468
    }

    fun fromEpochDay(day: Long): Triple<Int, Int, Int> {
        val z = day + 719468
        val era = Math.floorDiv(z, 146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return Triple(y, m, d)
    }

    /** 1=周一 … 7=周日 */
    fun dayOfWeek(day: Long): Int = (Math.floorMod(day + 3, 7L) + 1).toInt()

    fun parse(s: String?): Long? {
        if (s == null) return null
        val m = Regex("(\\d{4})[-/年.](\\d{1,2})[-/月.](\\d{1,2})").find(s) ?: return null
        val (y, mo, d) = m.destructured
        return toEpochDay(y.toInt(), mo.toInt(), d.toInt())
    }

    fun format(day: Long): String {
        val (y, m, d) = fromEpochDay(day)
        return String.format("%04d-%02d-%02d", y, m, d)
    }

    fun todayChina(nowMillis: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance(CHINA)
        c.timeInMillis = nowMillis
        return toEpochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** 没有年份的“10月29日”：取离 today 最近的那一年。 */
    fun inferYear(month: Int, day: Int, today: Long): Long {
        val y = fromEpochDay(today).first
        return listOf(y - 1, y, y + 1).map { toEpochDay(it, month, day) }.minByOrNull { Math.abs(it - today) }!!
    }
}

/**
 * 成品油调价窗口：每 10 个工作日一次，窗口日 24 时执行。
 * 法定节假日与调休表（2009–2026，来源：国务院办公厅历年放假通知，经 chinese_calendar 数据整理）。
 * 每行：年份|落在周一至周五的放假日|落在周末的调休上班日。未收录年份仅按周末推算。
 */
object AdjustCalendar {
    private val holidays = HashSet<Long>()
    private val extraWorkdays = HashSet<Long>()
    val knownYears: Set<Int>

    private val DATA = arrayOf(
        "2009|0101,0102,0126,0127,0128,0129,0130,0406,0501,0528,0529,1001,1002,1005,1006,1007,1008|0104,0124,0201,0531,0927,1010",
        "2010|0101,0215,0216,0217,0218,0219,0405,0503,0614,0615,0616,0922,0923,0924,1001,1004,1005,1006,1007|0220,0221,0612,0613,0919,0925,0926,1009",
        "2011|0103,0202,0203,0204,0207,0208,0404,0405,0502,0606,0912,1003,1004,1005,1006,1007|0130,0212,0402,1008,1009,1231",
        "2012|0102,0103,0123,0124,0125,0126,0127,0402,0403,0404,0430,0501,0622,1001,1002,1003,1004,1005|0121,0129,0331,0401,0428,0929",
        "2013|0101,0102,0103,0211,0212,0213,0214,0215,0404,0405,0429,0430,0501,0610,0611,0612,0919,0920,1001,1002,1003,1004,1007|0105,0106,0216,0217,0407,0427,0428,0608,0609,0922,0929,1012",
        "2014|0101,0131,0203,0204,0205,0206,0407,0501,0502,0602,0908,1001,1002,1003,1006,1007|0126,0208,0504,0928,1011",
        "2015|0101,0102,0218,0219,0220,0223,0224,0406,0501,0622,0903,0904,1001,1002,1005,1006,1007|0104,0215,0228,0906,1010",
        "2016|0101,0208,0209,0210,0211,0212,0404,0502,0609,0610,0915,0916,1003,1004,1005,1006,1007|0206,0214,0612,0918,1008,1009",
        "2017|0102,0127,0130,0131,0201,0202,0403,0404,0501,0529,0530,1002,1003,1004,1005,1006|0122,0204,0401,0527,0930",
        "2018|0101,0215,0216,0219,0220,0221,0405,0406,0430,0501,0618,0924,1001,1002,1003,1004,1005,1231|0211,0224,0408,0428,0929,0930,1229",
        "2019|0101,0204,0205,0206,0207,0208,0405,0501,0502,0503,0607,0913,1001,1002,1003,1004,1007|0202,0203,0428,0505,0929,1012",
        "2020|0101,0124,0127,0128,0129,0130,0131,0406,0501,0504,0505,0625,0626,1001,1002,1005,1006,1007,1008|0119,0426,0509,0628,0927,1010",
        "2021|0101,0211,0212,0215,0216,0217,0405,0503,0504,0505,0614,0920,0921,1001,1004,1005,1006,1007|0207,0220,0425,0508,0918,0926,1009",
        "2022|0103,0131,0201,0202,0203,0204,0404,0405,0502,0503,0504,0603,0912,1003,1004,1005,1006,1007|0129,0130,0402,0424,0507,1008,1009",
        "2023|0102,0123,0124,0125,0126,0127,0405,0501,0502,0503,0622,0623,0929,1002,1003,1004,1005,1006|0128,0129,0423,0506,0625,1007,1008",
        "2024|0101,0212,0213,0214,0215,0216,0404,0405,0501,0502,0503,0610,0916,0917,1001,1002,1003,1004,1007|0204,0218,0407,0428,0511,0914,0929,1012",
        "2025|0101,0128,0129,0130,0131,0203,0204,0404,0501,0502,0505,0602,1001,1002,1003,1006,1007,1008|0126,0208,0427,0928,1011",
        "2026|0101,0102,0216,0217,0218,0219,0220,0223,0406,0501,0504,0505,0619,0925,1001,1002,1005,1006,1007|0104,0214,0228,0509,0920,1010",
    )

    init {
        val years = HashSet<Int>()
        for (line in DATA) {
            val parts = line.split("|")
            val y = parts[0].toInt(); years.add(y)
            fun each(s: String, f: (Long) -> Unit) = s.split(",").filter { it.length == 4 }
                .forEach { f(Dates.toEpochDay(y, it.substring(0, 2).toInt(), it.substring(2).toInt())) }
            each(parts[1]) { holidays.add(it) }
            each(parts[2]) { extraWorkdays.add(it) }
        }
        knownYears = years
    }

    fun isWorkday(day: Long): Boolean {
        if (day in extraWorkdays) return true
        if (day in holidays) return false
        return Dates.dayOfWeek(day) <= 5
    }

    fun addWorkdays(from: Long, n: Int): Long {
        var d = from; var c = 0
        while (c < n) { d++; if (isWorkday(d)) c++ }
        return d
    }

    /** 当前 10 个工作日周期已到第几个（1–10）；窗口已过或尚未进入该周期时返回 null。 */
    fun cycleWorkday(windowDay: Long, today: Long): Int? {
        if (today > windowDay) return null
        val remaining = (today + 1..windowDay).count { isWorkday(it) }
        return (10 - remaining).takeIf { it in 1..10 }
    }

    /** 上一个窗口日：满足 addWorkdays(prev, 10) == windowDay。 */
    fun prevWindow(windowDay: Long): Long {
        var d = windowDay; var c = 0
        while (c < 10) { d--; if (isWorkday(d)) c++ }
        return d
    }

    /**
     * 根据最近一次调价的执行日期（窗口日的次日）推算下一个窗口日（当日 24 时）。
     * 搁浅的窗口不会出现在调价记录里，但仍按 10 个工作日顺延，所以循环推进到今天之后。
     */
    fun nextWindow(lastEffectiveDate: Long, today: Long): Long {
        var w = lastEffectiveDate - 1
        while (!isWorkday(w)) w--   // 容错：执行日前一天应为工作日
        do { w = addWorkdays(w, 10) } while (w < today)
        return w
    }

    /**
     * 两次调价之间被跳过（搁浅）的窗口日。nextEffective 为下一次调价执行日，null 表示至今。
     * 仅在节假日表覆盖的年份推算；推算结果与实际调价日对不上时返回 null（未知）。
     */
    fun skippedWindows(effective: Long, nextEffective: Long?, today: Long): List<Long>? {
        var w = effective - 1
        while (!isWorkday(w)) w--
        val end = nextEffective?.let { it - 1 } ?: today
        val result = ArrayList<Long>()
        var guard = 0
        while (guard++ < 60) {
            if (Dates.fromEpochDay(w).first !in knownYears) return null
            w = addWorkdays(w, 10)
            if (Dates.fromEpochDay(w).first !in knownYears) return null
            if (nextEffective != null) {
                if (w == end) return result
                if (w > end) return null      // 与实际调价日不一致（临时调整/节假日表缺失）
                result.add(w)
            } else {
                if (w >= today) return result  // 今天的窗口尚未到 24 时
                result.add(w)
            }
        }
        return null
    }
}
