package com.youjia.chakan.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

enum class Grade(val label: String, val key: String) {
    P89("89号汽油", "89"), P92("92号汽油", "92"), P95("95号汽油", "95"), P98("98号汽油", "98"), P0("0号柴油", "0");

    companion object { fun of(key: String?) = values().firstOrNull { it.key == key } ?: P92 }
}

/** 某省某次调价后的价格（元/升）及当次全国调价幅度（元/吨）。 */
data class HistoryPoint(
    val effectiveDate: String,          // 执行日期 yyyy-MM-dd（窗口日次日）
    val p89: Double?, val p92: Double?, val p95: Double?, val p0: Double?,
    val nationalGasoline: Int?, val nationalDiesel: Int?,
) {
    val day: Long get() = Dates.parse(effectiveDate)!!
    fun price(g: Grade): Double? = when (g) { Grade.P89 -> p89; Grade.P92 -> p92; Grade.P95 -> p95; Grade.P0 -> p0; Grade.P98 -> null }
    fun nationalFor(g: Grade): Int? = if (g == Grade.P0) nationalDiesel else nationalGasoline
}

data class NationalPoint(val effectiveDate: String, val gasoline: Int?, val diesel: Int?) {
    val day: Long get() = Dates.parse(effectiveDate)!!
}

data class ProvinceHistory(
    val province: String,
    val points: List<HistoryPoint>,
    val fetchedAt: Long,
    val national: List<NationalPoint> = emptyList(),
) {
    fun toJson(): String {
        val arr = JSONArray()
        points.forEach { p ->
            arr.put(JSONArray().put(p.effectiveDate).put(p.p89 ?: JSONObject.NULL).put(p.p92 ?: JSONObject.NULL)
                .put(p.p95 ?: JSONObject.NULL).put(p.p0 ?: JSONObject.NULL)
                .put(p.nationalGasoline ?: JSONObject.NULL).put(p.nationalDiesel ?: JSONObject.NULL))
        }
        val nat = JSONArray()
        national.forEach { n -> nat.put(JSONArray().put(n.effectiveDate).put(n.gasoline ?: JSONObject.NULL).put(n.diesel ?: JSONObject.NULL)) }
        return JSONObject().put("province", province).put("fetchedAt", fetchedAt).put("points", arr).put("national", nat).toString()
    }

    companion object {
        private fun JSONArray.d(i: Int): Double? = if (isNull(i)) null else optDouble(i).takeIf { !it.isNaN() }
        private fun JSONArray.n(i: Int): Int? = if (isNull(i)) null else optInt(i)
        fun fromJson(s: String): ProvinceHistory? = try {
            val o = JSONObject(s)
            val arr = o.getJSONArray("points")
            val pts = (0 until arr.length()).map { i ->
                val a = arr.getJSONArray(i)
                HistoryPoint(a.getString(0), a.d(1), a.d(2), a.d(3), a.d(4), a.n(5), a.n(6))
            }
            val na = o.optJSONArray("national") ?: JSONArray()
            val nat = (0 until na.length()).map { i -> val a = na.getJSONArray(i); NationalPoint(a.getString(0), a.n(1), a.n(2)) }
            ProvinceHistory(o.getString("province"), pts, o.optLong("fetchedAt"), nat)
        } catch (e: Exception) { null }
    }
}

object HistoryParser {
    private fun r2(v: Double?): Double? = v?.takeIf { !it.isNaN() && it > 0.5 && it < 50 }?.let { Math.round(it * 100) / 100.0 }
    private fun JSONObject.dbl(k: String): Double? = if (has(k) && !isNull(k)) opt(k).let { (it as? Number)?.toDouble() ?: it.toString().toDoubleOrNull() } else null

    /** RPTA_WEB_YJ_JH 某省全部记录 → 按日期升序，去重。 */
    fun parseProvince(json: String, province: String): List<HistoryPoint> {
        val data = JSONObject(json).optJSONObject("result")?.optJSONArray("data") ?: return emptyList()
        val map = sortedMapOf<Long, HistoryPoint>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val name = o.optString("CITYNAME").trim()
            if (name != province && !name.startsWith(province)) continue
            val day = Dates.parse(o.optString("DIM_DATE")) ?: continue
            val p = HistoryPoint(Dates.format(day), r2(o.dbl("V89")), r2(o.dbl("V92")), r2(o.dbl("V95")), r2(o.dbl("V0")), null, null)
            if (p.p89 == null && p.p92 == null && p.p95 == null && p.p0 == null) continue
            map[day] = p
        }
        return map.values.toList()
    }

    /** RPTA_WEB_YJ_BD 全国调价幅度：执行日期 → (汽油, 柴油) 元/吨 */
    fun parseNational(json: String): Map<Long, Pair<Int?, Int?>> {
        val data = JSONObject(json).optJSONObject("result")?.optJSONArray("data") ?: return emptyMap()
        val m = HashMap<Long, Pair<Int?, Int?>>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val day = Dates.parse(o.optString("DIM_DATE")) ?: continue
            m[day] = o.dbl("QY_FD")?.toInt() to o.dbl("CY_FD")?.toInt()
        }
        return m
    }

    /** 两张表的日期偶尔相差 1 天（早年数据），按 ±2 天内最近日期匹配。 */
    fun attachNational(points: List<HistoryPoint>, nat: Map<Long, Pair<Int?, Int?>>): List<HistoryPoint> = points.map { p ->
        val d = p.day
        val hit = (0..2).asSequence().flatMap { sequenceOf(d + it, d - it) }.firstOrNull { nat.containsKey(it) }
        if (hit == null) p else p.copy(nationalGasoline = nat[hit]!!.first, nationalDiesel = nat[hit]!!.second)
    }
}

class HistoryRepository(private val fetch: (url: String, referer: String?) -> String = { u, r -> Http.getWithFallback(u, r) }) {
    companion object {
        private const val EM = "https://datacenter-web.eastmoney.com/api/data/v1/get"
        private const val REF = "https://data.eastmoney.com/cjsj/oil_default.html"
        fun provinceUrl(p: Province, page: Int) =
            "$EM?reportName=RPTA_WEB_YJ_JH&columns=ALL&sortColumns=DIM_DATE&sortTypes=-1&pageSize=500&pageNumber=$page&source=WEB" +
                "&filter=" + URLEncoder.encode("(CITYNAME=\"${p.shortName}\")", "UTF-8")
        fun nationalUrl(page: Int) =
            "$EM?reportName=RPTA_WEB_YJ_BD&columns=ALL&sortColumns=DIM_DATE&sortTypes=-1&pageSize=500&pageNumber=$page&source=WEB"
    }

    private fun pages(first: String): Int = runCatching { JSONObject(first).optJSONObject("result")?.optInt("pages") ?: 1 }.getOrDefault(1)

    fun load(p: Province, now: Long = System.currentTimeMillis()): ProvinceHistory {
        val first = fetch(provinceUrl(p, 1), REF)
        val pts = ArrayList(HistoryParser.parseProvince(first, p.shortName))
        for (pg in 2..minOf(pages(first), 5)) pts.addAll(HistoryParser.parseProvince(fetch(provinceUrl(p, pg), REF), p.shortName))
        if (pts.isEmpty()) throw IOException("没有历史数据")
        val sorted = pts.associateBy { it.effectiveDate }.values.sortedBy { it.effectiveDate }
        val nat = runCatching {
            val f = fetch(nationalUrl(1), REF)
            val m = HashMap(HistoryParser.parseNational(f))
            for (pg in 2..minOf(pages(f), 5)) m.putAll(HistoryParser.parseNational(fetch(nationalUrl(pg), REF)))
            m
        }.getOrDefault(HashMap())
        val natList = nat.entries.sortedBy { it.key }.map { NationalPoint(Dates.format(it.key), it.value.first, it.value.second) }
        return ProvinceHistory(p.shortName, HistoryParser.attachNational(sorted, nat), now, natList)
    }
}

enum class PointKind { UP, DOWN, FLAT, STALLED, PREDICTED }

/** 走势图上的一个调价窗口（day = 执行日，即窗口日次日）。 */
data class TrendPoint(
    val day: Long,
    val price: Double,
    val change: Double?,
    val kind: PointKind,
    val nationalGasoline: Int? = null,
    val nationalDiesel: Int? = null,
    val nextDay: Long? = null,
    val synthesized: Boolean = false,   // 东方财富无记录、按 10 个工作日推算出的搁浅窗口
    val estimated: Boolean = false,     // 全国有调价但缺本省记录，价格按全国幅度估算
    val note: String? = null,
)

data class Timeline(val points: List<TrendPoint>, val nextWindow: Long?, val mismatches: List<String>)

data class TrendStats(val current: TrendPoint, val max: TrendPoint, val min: TrendPoint, val ups: Int, val downs: Int, val stalls: Int, val flats: Int)

object Trend {
    /** 2013 年 3 月 27 日起实行“10 个工作日”调价机制。 */
    val MECH_START: Long = Dates.toEpochDay(2013, 3, 27)
    private const val GASOLINE_L_PER_TON = 1351.0
    private const val DIESEL_L_PER_TON = 1190.0

    private val floorPeriods = listOf(
        Triple(Dates.toEpochDay(2016, 1, 13), Dates.toEpochDay(2016, 4, 13), "国际油价低于 40 美元/桶调控下限（地板价），不作调整"),
        Triple(Dates.toEpochDay(2020, 3, 17), Dates.toEpochDay(2020, 6, 12), "国际油价低于 40 美元/桶调控下限（地板价），不作调整"),
    )

    private fun r2(v: Double) = Math.round(v * 100) / 100.0

    private class Real(var price: Double?, val gas: Int?, val diesel: Int?, var estimated: Boolean = false)

    /**
     * 生成某品种的完整调价时间线：
     *  1. 本省东方财富记录（日期按全国调价表 ±2 天对齐）；
     *  2. 全国有调价但本省缺记录的，按全国幅度估算价格；
     *  3. 2013-03-27 之后，相邻两次调价之间按 10 个工作日补出搁浅窗口（价格不变）。
     */
    fun timeline(h: ProvinceHistory, g: Grade, today: Long): Timeline {
        val natByDay = h.national.associateBy { it.day }
        val natDays = natByDay.keys.sorted()
        fun snap(d: Long): Long = (0..2).asSequence().flatMap { sequenceOf(d + it, d - it) }.firstOrNull { natByDay.containsKey(it) } ?: d
        val prov = h.points.filter { it.price(g) != null }.sortedBy { it.effectiveDate }
        if (prov.isEmpty()) return Timeline(emptyList(), null, emptyList())

        val real = java.util.TreeMap<Long, Real>()
        for (p in prov) {
            val d = snap(p.day)
            val n = natByDay[d]
            real[d] = Real(p.price(g), n?.gasoline ?: p.nationalGasoline, n?.diesel ?: p.nationalDiesel)
        }
        val firstDay = real.firstKey()
        for (d in natDays) if (d > firstDay && !real.containsKey(d)) {
            val n = natByDay[d]!!
            if (n.gasoline == null && n.diesel == null) continue
            real[d] = Real(null, n.gasoline, n.diesel, estimated = true)
        }
        // 估算缺失价格：按全国幅度折算，再把与下一个已知价格的差额平摊
        val keys = real.keys.toList()
        val perL = if (g == Grade.P0) DIESEL_L_PER_TON else GASOLINE_L_PER_TON
        fun delta(r: Real): Double = ((if (g == Grade.P0) r.diesel else r.gas) ?: 0) / perL
        var i = 0
        while (i < keys.size) {
            if (real[keys[i]]!!.price != null) { i++; continue }
            val a = i - 1
            var b = i
            while (b < keys.size && real[keys[b]]!!.price == null) b++
            val aPrice = real[keys[a]]!!.price!!
            val steps = (a + 1..minOf(b, keys.size - 1)).map { delta(real[keys[it]]!!) }
            val residual = if (b < keys.size) real[keys[b]]!!.price!! - aPrice - steps.sum() else 0.0
            val n = steps.size
            var acc = 0.0
            for (k in a + 1 until b) {
                acc += steps[k - a - 1]
                real[keys[k]]!!.price = r2(aPrice + acc + residual * (k - a) / n)
            }
            i = b
        }

        // 搁浅窗口补全
        data class Raw(val day: Long, val price: Double, val gas: Int?, val diesel: Int?, val synth: Boolean, val est: Boolean)
        val raws = ArrayList<Raw>()
        val mismatches = ArrayList<String>()
        var nextWindow: Long? = null
        val offSchedule = HashSet<Long>()
        var w: Long? = null          // 当前调价日程上最近的窗口日
        fun synthUntil(limit: Long, price: Double) {   // 补出 limit 之前（不含）的窗口
            var cur = w ?: return
            var guard = 0
            while (guard++ < 400) {
                val n = AdjustCalendar.addWorkdays(cur, 10)
                if (n >= limit) break
                raws.add(Raw(n + 1, price, null, null, true, false))
                cur = n
            }
            w = cur
        }
        for (d in keys) {
            val r = real[d]!!
            if (d >= MECH_START) {
                val win = d - 1
                if (w == null) w = win.let { var x = it; while (!AdjustCalendar.isWorkday(x)) x--; x }
                else {
                    synthUntil(win, raws.last().price)
                    val n = AdjustCalendar.addWorkdays(w!!, 10)
                    when {
                        n == win -> w = win
                        natByDay.containsKey(d) -> { mismatches.add("${Dates.format(d)} 不在推算窗口上（推算为 ${Dates.format(n + 1)}）"); w = win }
                        else -> offSchedule.add(d)   // 本省非窗口日调价（如增值税率调整），不改变调价日程
                    }
                }
            }
            raws.add(Raw(d, r.price!!, r.gas, r.diesel, false, r.estimated))
        }
        if (w != null) {
            synthUntil(today, raws.last().price)
            nextWindow = AdjustCalendar.addWorkdays(w!!, 10)
        }
        val pts = raws.mapIndexed { k, x ->
            val prev = if (k > 0) raws[k - 1].price else null
            val ch = prev?.let { r2(x.price - it) }
            val kind = when {
                ch == null -> PointKind.FLAT
                ch > 0.001 -> PointKind.UP
                ch < -0.001 -> PointKind.DOWN
                x.synth -> PointKind.STALLED
                else -> PointKind.FLAT
            }
            val note = when {
                x.synth -> floorPeriods.firstOrNull { x.day - 1 >= it.first && x.day - 1 <= it.second }?.third
                x.est -> "东方财富缺少本省该次调价记录，价格按全国调价幅度估算"
                x.day in offSchedule -> "非调价窗口日的价格调整（如增值税税率调整）"
                else -> null
            }
            TrendPoint(x.day, x.price, ch, kind, x.gas, x.diesel, raws.getOrNull(k + 1)?.day, x.synth, x.est, note)
        }
        return Timeline(pts, nextWindow, mismatches)
    }

    /** 下一窗口的预计点（虚线空心）。perTon 为机构预测平均值（元/吨）。 */
    fun predicted(last: TrendPoint, windowDay: Long, perTon: Int?, stalled: Boolean, g: Grade): TrendPoint {
        val perL = if (g == Grade.P0) DIESEL_L_PER_TON else GASOLINE_L_PER_TON
        val d = if (stalled || perTon == null) 0.0 else r2(perTon / perL)
        return TrendPoint(windowDay + 1, r2(last.price + d), d, PointKind.PREDICTED)
    }

    /** 时间线上最近一个已发生的调价窗口（不含预计点）。用于首页角标。 */
    fun latest(h: ProvinceHistory, g: Grade, today: Long): TrendPoint? =
        timeline(h, g, today).points.lastOrNull { it.kind != PointKind.PREDICTED }

    fun range(all: List<TrendPoint>, years: Int?, today: Long): List<TrendPoint> {
        if (years == null) return all
        val (y, m, d) = Dates.fromEpochDay(today)
        val start = Dates.toEpochDay(y - years, m, minOf(d, 28))
        return all.filter { it.day >= start }
    }

    fun stats(pts: List<TrendPoint>): TrendStats? {
        val p = pts.filter { it.kind != PointKind.PREDICTED }
        if (p.isEmpty()) return null
        return TrendStats(p.last(), p.maxByOrNull { it.price }!!, p.minByOrNull { it.price }!!,
            p.count { it.kind == PointKind.UP }, p.count { it.kind == PointKind.DOWN },
            p.count { it.kind == PointKind.STALLED }, p.count { it.kind == PointKind.FLAT && it.change != null })
    }
}
