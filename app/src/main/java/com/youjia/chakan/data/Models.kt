package com.youjia.chakan.data

import org.json.JSONObject

/** 某个来源给出的某省价格（元/升），缺失为 null。effectiveDate 为本轮价格执行日期 yyyy-MM-dd。 */
data class PriceRecord(
    val source: String,
    val province: String,
    val effectiveDate: String?,
    val p89: Double? = null,
    val p92: Double? = null,
    val p95: Double? = null,
    val p98: Double? = null,
    val p0: Double? = null,
    /** 本轮较上轮的变化（元/升），仅东方财富提供 */
    val chg92: Double? = null,
    val chg0: Double? = null,
)

/** 全国最近一次调价幅度（元/吨）。 */
data class NationalAdjust(val effectiveDate: String, val gasolinePerTon: Int?, val dieselPerTon: Int?)

/** 机构对下一轮调价的预测。perTon>0 上调，<0 下调，0 搁浅/不调。 */
data class Forecast(
    val agency: String,
    val perTon: Int?,
    val stalled: Boolean,
    val changeRate: String?,
    val windowDate: String?,   // yyyy-MM-dd
    val updated: String?,      // 例如 "10月21日" / "2026-10-21"
    val workday: Int?,
)

/** 页面展示用的合并结果，可序列化缓存。 */
data class OilInfo(
    val province: String,
    val effectiveDate: String?,
    val p89: Double?, val p92: Double?, val p95: Double?, val p98: Double?, val p0: Double?,
    val chg92: Double?, val chg0: Double?,
    val nationalGasolinePerTon: Int?, val nationalDieselPerTon: Int?,
    val nextWindow: String?,          // yyyy-MM-dd（当日24时）
    val nextWindowEstimated: Boolean, // true=本地按10个工作日推算
    val forecasts: List<Forecast>,
    val sources: List<String>,
    val fetchedAt: Long,
) {
    fun price(g: Grade): Double? = when (g) { Grade.P89 -> p89; Grade.P92 -> p92; Grade.P95 -> p95; Grade.P98 -> p98; Grade.P0 -> p0 }

    fun toJson(): String {
        val o = JSONObject()
        o.put("province", province); o.putOpt("effectiveDate", effectiveDate)
        o.putOpt("p89", p89); o.putOpt("p92", p92); o.putOpt("p95", p95); o.putOpt("p98", p98); o.putOpt("p0", p0)
        o.putOpt("chg92", chg92); o.putOpt("chg0", chg0)
        o.putOpt("ngt", nationalGasolinePerTon); o.putOpt("ndt", nationalDieselPerTon)
        o.putOpt("nextWindow", nextWindow); o.put("nextWindowEstimated", nextWindowEstimated)
        val arr = org.json.JSONArray()
        forecasts.forEach { f ->
            arr.put(JSONObject().put("agency", f.agency).putOpt("perTon", f.perTon).put("stalled", f.stalled)
                .putOpt("changeRate", f.changeRate).putOpt("windowDate", f.windowDate)
                .putOpt("updated", f.updated).putOpt("workday", f.workday))
        }
        o.put("forecasts", arr)
        o.put("sources", org.json.JSONArray(sources))
        o.put("fetchedAt", fetchedAt)
        return o.toString()
    }

    companion object {
        private fun JSONObject.d(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null
        private fun JSONObject.i(k: String): Int? = if (has(k) && !isNull(k)) optInt(k) else null
        private fun JSONObject.s(k: String): String? = if (has(k) && !isNull(k)) optString(k) else null

        fun fromJson(s: String): OilInfo? = try {
            val o = JSONObject(s)
            val fa = o.optJSONArray("forecasts")
            val fl = ArrayList<Forecast>()
            if (fa != null) for (i in 0 until fa.length()) {
                val f = fa.getJSONObject(i)
                fl.add(Forecast(f.optString("agency"), f.i("perTon"), f.optBoolean("stalled"), f.s("changeRate"),
                    f.s("windowDate"), f.s("updated"), f.i("workday")))
            }
            val sa = o.optJSONArray("sources")
            val sl = ArrayList<String>()
            if (sa != null) for (i in 0 until sa.length()) sl.add(sa.getString(i))
            OilInfo(o.getString("province"), o.s("effectiveDate"),
                o.d("p89"), o.d("p92"), o.d("p95"), o.d("p98"), o.d("p0"), o.d("chg92"), o.d("chg0"),
                o.i("ngt"), o.i("ndt"), o.s("nextWindow"), o.optBoolean("nextWindowEstimated"),
                fl, sl, o.optLong("fetchedAt"))
        } catch (e: Exception) { null }
    }
}
