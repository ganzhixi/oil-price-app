package com.youjia.chakan.data

import org.json.JSONArray
import org.json.JSONObject

private fun Double?.valid(): Double? = this?.takeIf { !it.isNaN() && it > 0.5 && it < 50 }

private fun JSONObject.num(vararg keys: String): Double? {
    for (k in keys) {
        if (has(k) && !isNull(k)) {
            val v = opt(k)
            val d = when (v) { is Number -> v.toDouble(); is String -> v.trim().toDoubleOrNull(); else -> null }
            if (d != null && !d.isNaN()) return d
        }
    }
    return null
}

/** 东方财富数据中心 RPTA_WEB_YJ_JH（各省油价）。 */
object EastmoneyParser {
    fun parseProvince(json: String, province: String): PriceRecord? {
        val root = JSONObject(json)
        val data = root.optJSONObject("result")?.optJSONArray("data") ?: return null
        var best: JSONObject? = null
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val name = o.optString("CITYNAME").trim()
            if (name != province && !name.startsWith(province)) continue
            if (best == null || o.optString("DIM_DATE") > best.optString("DIM_DATE")) best = o
        }
        val b = best ?: return null
        return PriceRecord(
            source = "东方财富",
            province = province,
            effectiveDate = Dates.parse(b.optString("DIM_DATE"))?.let { Dates.format(it) },
            p89 = b.num("V89", "V90").valid(),
            p92 = b.num("V92", "V93").valid(),
            p95 = b.num("V95", "V97").valid(),
            p98 = b.num("V98").valid(),
            p0 = b.num("V0").valid(),
            chg92 = b.num("ZDE92", "ZDE93"),
            chg0 = b.num("ZDE0"),
        )
    }

    /** RPTA_WEB_YJ_BD：全国调价幅度（元/吨），取最新一条。 */
    fun parseNational(json: String): NationalAdjust? {
        val data = JSONObject(json).optJSONObject("result")?.optJSONArray("data") ?: return null
        var best: JSONObject? = null
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            if (best == null || o.optString("DIM_DATE") > best.optString("DIM_DATE")) best = o
        }
        val b = best ?: return null
        val date = Dates.parse(b.optString("DIM_DATE")) ?: return null
        return NationalAdjust(Dates.format(date), b.num("QY_FD")?.toInt(), b.num("CY_FD")?.toInt())
    }
}

/** 汽车之家 https://www.autohome.com.cn/oil/{code}.html （Next.js，__NEXT_DATA__ 内嵌 JSON）。 */
object AutohomeParser {
    fun parseProvincePage(html: String, province: Province): PriceRecord? {
        // 1) latestOilPriceInfo 对象
        Regex("\"latestOilPriceInfo\"\\s*:\\s*(\\{[^{}]*\\})").find(html)?.let { m ->
            val r = fromObj(JSONObject(m.groupValues[1]), province)
            if (r != null) return r
        }
        // 2) 任意包含该省 provinceId 的扁平对象，取 dateTime 最新者
        val candidates = Regex("\\{[^{}]*\"provinceId\"\\s*:\\s*\"?${province.code}\"?[^{}]*\\}").findAll(html)
            .mapNotNull { runCatching { JSONObject(it.value) }.getOrNull() }
            .filter { it.has("oilPrice92") || it.has("oilPrice95") }
            .toList()
        candidates.maxByOrNull { it.optString("dateTime") }?.let { fromObj(it, province)?.let { r -> return r } }
        // 3) HTML 表格兜底（全国页）
        return parseTable(html, province)
    }

    private fun fromObj(o: JSONObject, province: Province): PriceRecord? {
        val name = o.optString("provinceName")
        if (name.isNotEmpty() && !name.startsWith(province.shortName)) return null
        val rec = PriceRecord(
            source = "汽车之家", province = province.shortName,
            effectiveDate = Dates.parse(o.optString("dateTime"))?.let { Dates.format(it) },
            p89 = o.num("oilPrice89", "oilPrice90").valid(),
            p92 = o.num("oilPrice92").valid(), p95 = o.num("oilPrice95").valid(),
            p98 = o.num("oilPrice98").valid(), p0 = o.num("oilPrice0").valid(),
        )
        return rec.takeIf { it.p92 != null || it.p95 != null || it.p0 != null }
    }

    /** 表头里找出 92/95/98/0 的列序，再定位该省所在行。 */
    fun parseTable(html: String, province: Province): PriceRecord? {
        val text = html.replace(Regex("(?is)<script.*?</script>|<style.*?</style>"), " ")
        val rows = Regex("(?is)<tr[^>]*>(.*?)</tr>").findAll(text).map { row ->
            Regex("(?is)<t[dh][^>]*>(.*?)</t[dh]>").findAll(row.groupValues[1])
                .map { Html.strip(it.groupValues[1]).trim() }.toList()
        }.toList()
        val header = rows.firstOrNull { r -> r.any { it.contains("92") } && r.any { it.contains("柴油") } } ?: return null
        fun col(key: String) = header.indexOfFirst { it.contains(key) }
        val row = rows.firstOrNull { r -> r.isNotEmpty() && r[0].startsWith(province.shortName) } ?: return null
        fun v(key: String): Double? { val i = col(key); return if (i >= 0 && i < row.size) row[i].toDoubleOrNull().valid() else null }
        return PriceRecord("汽车之家", province.shortName, null,
            p89 = v("89") ?: v("90"), p92 = v("92"), p95 = v("95"), p98 = v("98"), p0 = v("0#") ?: v("0号"))
    }
}

object Html {
    fun strip(html: String): String = html
        .replace(Regex("(?is)<script.*?</script>|<style.*?</style>|<!--.*?-->"), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&middot;", "·").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")
        .replace(Regex("\\s+"), " ")
}

/** 金联创 / 卓创资讯 调价预测解析：在去标签后的纯文本上做宽松正则匹配。 */
object ForecastParser {
    private val cnNum = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10)
    private fun parseCnInt(s: String): Int? = s.toIntOrNull() ?: when {
        s == "十" -> 10
        s.length == 1 -> cnNum[s[0]]
        else -> null
    }

    private fun windowIn(text: String, today: Long): String? {
        val m = Regex("(?:调价窗口|窗口期|窗口)[^0-9]{0,8}(?:(\\d{4})\\s*年\\s*)?(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日").find(text) ?: return null
        val (y, mo, d) = m.destructured
        val day = if (y.isNotEmpty()) Dates.toEpochDay(y.toInt(), mo.toInt(), d.toInt()) else Dates.inferYear(mo.toInt(), d.toInt(), today)
        return Dates.format(day)
    }

    private fun core(agency: String, snippet: String, windowText: String, today: Long): Forecast? {
        val rate = Regex("变化率[^0-9\\-−]{0,6}([-−]?\\d+(?:\\.\\d+)?%)").find(snippet)?.groupValues?.get(1)?.replace('−', '-')
        val amt = Regex("(上调|下调|上涨|下跌|提高|降低)\\s*(?:约)?\\s*(\\d{1,4})\\s*元\\s*/?\\s*吨").find(snippet)
        val perTon = amt?.let { (if (it.groupValues[1] in setOf("上调", "上涨", "提高")) 1 else -1) * it.groupValues[2].toInt() }
        val stalled = (perTon != null && Math.abs(perTon) < 50) ||
            (perTon == null && Regex("搁浅|不作调整|不调整|持平").containsMatchIn(snippet))
        if (perTon == null && !stalled && rate == null) return null
        val wd = Regex("第\\s*([一二三四五六七八九十\\d]{1,2})\\s*个工作日").find(snippet)?.groupValues?.get(1)?.let { parseCnInt(it) }
        val upd = Regex("更新时间[:：]?\\s*(\\d{4}-\\d{1,2}-\\d{1,2})").find(snippet)?.groupValues?.get(1)
            ?: Regex("截至\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日").find(snippet)?.let { Dates.format(Dates.inferYear(it.groupValues[1].toInt(), it.groupValues[2].toInt(), today)) }
        return Forecast(agency, perTon, stalled, rate, windowIn(windowText, today), upd, wd)
    }

    /** 金联创 https://oil.315i.com/chengpy.html */
    fun parse315i(html: String, today: Long): Forecast? {
        val text = Html.strip(html)
        val m = Regex("据金联创测算[^。]{0,200}").find(text)
        val snippet = m?.value ?: run {
            val i = text.indexOf("变化率"); if (i < 0) return null
            text.substring(maxOf(0, i - 80), minOf(text.length, i + 120))
        }
        val wIdx = text.indexOf("窗口期")
        val windowText = if (wIdx >= 0) text.substring(wIdx, minOf(text.length, wIdx + 40)) else snippet
        return core("金联创", snippet, windowText, today)
    }

    /** 卓创资讯 https://energy.sci99.com/product/refined_oil */
    fun parseSci99(html: String, today: Long): Forecast? {
        val text = Html.strip(html)
        val start = text.indexOf("原油变化率").takeIf { it >= 0 } ?: text.indexOf("预测幅度").takeIf { it >= 0 } ?: return null
        val snippet = text.substring(start, minOf(text.length, start + 220))
        return core("卓创资讯", snippet, snippet, today)
    }
}
