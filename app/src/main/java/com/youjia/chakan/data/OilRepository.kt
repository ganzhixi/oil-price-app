package com.youjia.chakan.data

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 数据来源（均为免费公开、无需密钥的国内站点）：
 *  - 主：东方财富数据中心 datacenter-web.eastmoney.com（89/92/95/0 号、执行日期、全国调价幅度）
 *  - 副：汽车之家 www.autohome.com.cn/oil/（92/95/98/0 号、执行日期；东方财富失败时整体兜底）
 *  - 预测：金联创 oil.315i.com、卓创资讯 energy.sci99.com（下次调价窗口、预计涨跌）
 */
class OilRepository(private val fetch: (url: String, referer: String?) -> String = { u, r -> Http.getWithFallback(u, r) }) {

    companion object {
        private const val EM = "https://datacenter-web.eastmoney.com/api/data/v1/get"
        private const val EM_REF = "https://data.eastmoney.com/cjsj/oil_default.html"

        fun eastmoneyProvinceUrl(p: Province): String =
            "$EM?reportName=RPTA_WEB_YJ_JH&columns=ALL&sortColumns=DIM_DATE&sortTypes=-1&pageNumber=1&pageSize=3&source=WEB" +
                "&filter=" + URLEncoder.encode("(CITYNAME=\"${p.shortName}\")", "UTF-8")

        const val EASTMONEY_NATIONAL_URL =
            "$EM?reportName=RPTA_WEB_YJ_BD&columns=ALL&sortColumns=DIM_DATE&sortTypes=-1&pageNumber=1&pageSize=2&source=WEB"

        fun autohomeUrl(p: Province) = "https://www.autohome.com.cn/oil/${p.code}.html"
        const val AUTOHOME_ALL_URL = "https://www.autohome.com.cn/oil/"
        const val JLC_URL = "https://oil.315i.com/chengpy.html"
        const val SCI99_URL = "https://energy.sci99.com/product/refined_oil"
    }

    private val pool = Executors.newFixedThreadPool(5)

    private fun <T> safe(block: () -> T?): Callable<Result<T?>> = Callable { runCatching(block) }

    fun fetchEastmoney(p: Province): PriceRecord? =
        EastmoneyParser.parseProvince(fetch(eastmoneyProvinceUrl(p), EM_REF), p.shortName)

    fun fetchNational(): NationalAdjust? = EastmoneyParser.parseNational(fetch(EASTMONEY_NATIONAL_URL, EM_REF))

    fun fetchAutohome(p: Province): PriceRecord? {
        val r = runCatching { AutohomeParser.parseProvincePage(fetch(autohomeUrl(p), AUTOHOME_ALL_URL), p) }.getOrNull()
        if (r != null) return r
        return AutohomeParser.parseProvincePage(fetch(AUTOHOME_ALL_URL, null), p)
    }

    fun fetchJlc(today: Long): Forecast? = ForecastParser.parse315i(fetch(JLC_URL, null), today)
    fun fetchSci99(today: Long): Forecast? = ForecastParser.parseSci99(fetch(SCI99_URL, null), today)

    /** 抓取并合并。价格来源全部失败时抛出 IOException。 */
    fun load(p: Province, now: Long = System.currentTimeMillis()): OilInfo {
        val today = Dates.todayChina(now)
        val fEm = pool.submit(safe { fetchEastmoney(p) })
        val fAh = pool.submit(safe { fetchAutohome(p) })
        val fNat = pool.submit(safe { fetchNational() })
        val fJlc = pool.submit(safe { fetchJlc(today) })
        val fZc = pool.submit(safe { fetchSci99(today) })
        fun <T> Result<T?>.v(): T? = getOrNull()
        val em = fEm.get(40, TimeUnit.SECONDS).v()
        val ah = fAh.get(40, TimeUnit.SECONDS).v()
        val nat = runCatching { fNat.get(40, TimeUnit.SECONDS).v() }.getOrNull()
        val jlc = runCatching { fJlc.get(40, TimeUnit.SECONDS).v() }.getOrNull()
        val zc = runCatching { fZc.get(40, TimeUnit.SECONDS).v() }.getOrNull()
        if (em == null && ah == null) throw IOException("价格数据获取失败")
        return merge(p, em, ah, nat, listOfNotNull(jlc, zc), today, now)
    }

    fun shutdown() = pool.shutdownNow()
}

/** 合并规则（纯函数，便于单测）。 */
fun merge(p: Province, em: PriceRecord?, ah: PriceRecord?, nat: NationalAdjust?, forecastsRaw: List<Forecast>, today: Long, now: Long): OilInfo {
    val emDay = Dates.parse(em?.effectiveDate)
    val ahDay = Dates.parse(ah?.effectiveDate)
    fun near(a: Double?, b: Double?) = a != null && b != null && Math.abs(a - b) < 0.005
    // 两个来源的 92 号与 0 号价格相同 → 视为同一轮价格（汽车之家偶尔会把日期标成非调价日）
    val samePrices = em != null && ah != null && near(em.p92, ah.p92) && near(em.p0, ah.p0)
    val sources = ArrayList<String>()
    val main: PriceRecord
    val other: PriceRecord?
    if (em != null && (samePrices || ahDay == null || emDay == null || emDay >= ahDay)) { main = em; other = ah }
    else { main = ah!!; other = em }
    sources.add(main.source)
    // 另一来源仅在同一轮价格时用于补齐缺失品种
    val sameRound = other != null && (samePrices || Dates.parse(other.effectiveDate) == null ||
        Dates.parse(other.effectiveDate) == Dates.parse(main.effectiveDate))
    val o = if (sameRound) other else null
    var p98 = main.p98 ?: o?.p98
    val p95 = main.p95 ?: o?.p95
    // 98 号不受国家限价，第三方数据偶有错误：低于 95 号或比 95 号高出 3 元以上视为异常
    if (p98 != null && p95 != null && (p98 <= p95 || p98 - p95 > 3.0)) p98 = null
    val p89 = main.p89 ?: o?.p89
    if (o != null && ((main.p98 == null && p98 != null) || (main.p89 == null && p89 != null))) sources.add(o.source)
    val effective = main.effectiveDate ?: o?.effectiveDate

    // 全国调价幅度：执行日期需与本省一致
    val natOk = nat?.takeIf { effective == null || it.effectiveDate == effective }

    // 预测：丢弃窗口已过的
    val forecasts = forecastsRaw.filter { f -> Dates.parse(f.windowDate)?.let { it >= today } ?: true }
    val computed = Dates.parse(effective)?.let { AdjustCalendar.nextWindow(it, today) }
    val fromForecast = forecasts.mapNotNull { Dates.parse(it.windowDate) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    val next = fromForecast ?: computed
    if (forecasts.isNotEmpty()) sources.addAll(forecasts.map { it.agency })

    return OilInfo(
        province = p.shortName, effectiveDate = effective,
        p89 = p89, p92 = main.p92 ?: o?.p92, p95 = p95, p98 = p98, p0 = main.p0 ?: o?.p0,
        chg92 = em?.takeIf { it.effectiveDate == effective }?.chg92, chg0 = em?.takeIf { it.effectiveDate == effective }?.chg0,
        nationalGasolinePerTon = natOk?.gasolinePerTon, nationalDieselPerTon = natOk?.dieselPerTon,
        nextWindow = next?.let { Dates.format(it) }, nextWindowEstimated = fromForecast == null && computed != null,
        forecasts = forecasts, sources = sources.distinct(), fetchedAt = now,
    )
}
