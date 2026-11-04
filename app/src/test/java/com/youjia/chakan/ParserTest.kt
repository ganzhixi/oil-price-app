package com.youjia.chakan

import com.youjia.chakan.data.*
import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    private fun fx(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText(Charsets.UTF_8)
    private val today = Dates.toEpochDay(2026, 10, 21)
    private val xj = Provinces.byShortName("新疆")!!

    @Test fun provincesAre31() {
        assertEquals(31, Provinces.ALL.size)
        assertEquals(31, Provinces.ALL.map { it.code }.toSet().size)
    }

    @Test fun eastmoneyProvince() {
        val r = EastmoneyParser.parseProvince(fx("em_xinjiang.json"), "新疆")!!
        assertEquals("2026-09-25", r.effectiveDate)
        assertNotNull(r.p92); assertNotNull(r.p95); assertNotNull(r.p0)
        assertNull(r.p98)
    }

    @Test fun eastmoneyNational() {
        val n = EastmoneyParser.parseNational(fx("em_national.json"))!!
        assertEquals("2026-09-25", n.effectiveDate)
        assertEquals(395, n.gasolinePerTon); assertEquals(385, n.dieselPerTon)
    }

    @Test fun autohomeProvincePage() {
        val r = AutohomeParser.parseProvincePage(fx("autohome_650000.html"), xj)!!
        assertEquals("2026-09-25", r.effectiveDate)
        assertEquals(8.39, r.p92!!, 0.001); assertEquals(9.87, r.p98!!, 0.001); assertEquals(8.04, r.p0!!, 0.001)
    }

    @Test fun autohomeTableFallback() {
        val noJson = fx("autohome_all.html").replace(Regex("(?s)<script id=\"__NEXT_DATA__\".*?</script>"), "")
        val r = AutohomeParser.parseTable(noJson, Provinces.byShortName("北京")!!)!!
        assertEquals(8.61, r.p92!!, 0.001); assertEquals(10.67, r.p98!!, 0.001); assertEquals(8.36, r.p0!!, 0.001)
    }

    @Test fun jlcForecast() {
        val f = ForecastParser.parse315i(fx("jlc_315i.html"), today)!!
        assertEquals(310, f.perTon); assertFalse(f.stalled)
        assertEquals("5.48%", f.changeRate); assertEquals("2026-10-29", f.windowDate); assertEquals(4, f.workday)
    }

    @Test fun sci99Forecast() {
        val f = ForecastParser.parseSci99(fx("sci99.html"), today)!!
        assertEquals(305, f.perTon); assertEquals("6.88%", f.changeRate)
        assertEquals("2026-10-29", f.windowDate); assertEquals("2026-10-21", f.updated)
    }

    @Test fun forecastVariants() {
        val down = ForecastParser.parseSci99("<p>原油变化率：-3.10%</p><p>预测幅度：预计下调150元/吨</p><p>调价窗口：11月12日24时</p>", today)!!
        assertEquals(-150, down.perTon); assertEquals("2026-11-12", down.windowDate)
        val stall = ForecastParser.parse315i("据金联创测算，截至11月3日第二个工作日，变化率为0.32%，对应国内汽柴油零售价不足50元/吨，预计搁浅。", today)!!
        assertTrue(stall.stalled); assertEquals(2, stall.workday)
    }

    @Test fun adjustCalendar() {
        // 9月25日执行（窗口 9月24日24时）→ 10月15日（搁浅）→ 10月29日
        assertEquals(Dates.toEpochDay(2026, 10, 15), AdjustCalendar.nextWindow(Dates.toEpochDay(2026, 9, 25), Dates.toEpochDay(2026, 9, 30)))
        assertEquals(Dates.toEpochDay(2026, 10, 29), AdjustCalendar.nextWindow(Dates.toEpochDay(2026, 9, 25), today))
        assertEquals(Dates.toEpochDay(2026, 10, 29), AdjustCalendar.nextWindow(Dates.toEpochDay(2026, 9, 25), Dates.toEpochDay(2026, 10, 29)))
        assertEquals("2026-10-21", Dates.format(today)); assertEquals(3, Dates.dayOfWeek(today))
    }

    @Test fun mergeAndFormat() {
        val em = EastmoneyParser.parseProvince(fx("em_xinjiang.json"), "新疆")
        val ah = AutohomeParser.parseProvincePage(fx("autohome_650000.html"), xj)
        val nat = EastmoneyParser.parseNational(fx("em_national.json"))
        val fc = listOfNotNull(ForecastParser.parse315i(fx("jlc_315i.html"), today), ForecastParser.parseSci99(fx("sci99.html"), today))
        val info = merge(xj, em, ah, nat, fc, today, 0L)
        assertEquals(8.39, info.p92!!, 0.001); assertEquals(9.87, info.p98!!, 0.001)
        assertEquals("2026-10-29", info.nextWindow); assertFalse(info.nextWindowEstimated)
        val back = OilInfo.fromJson(info.toJson())!!
        assertEquals(info, back)
        assertEquals("2026年9月24日24时（9月25日起执行）", Formatter.lastAdjust(info))
        assertEquals("2026年10月29日24时（还有8天）", Formatter.nextWindow(info, today))
        println(Formatter.forecasts(info))
        // 只有汽车之家时：89 暂无
        val onlyAh = merge(xj, null, ah, null, emptyList(), today, 0L)
        assertNull(onlyAh.p89); assertEquals("暂无", Formatter.price(onlyAh.p89))
        assertTrue(onlyAh.nextWindowEstimated); assertEquals("2026-10-29", onlyAh.nextWindow)
    }

    @Test fun suspicious98Dropped() {
        val em = PriceRecord("东方财富", "海南", "2026-09-25", 8.96, 9.72, 10.33, null, 8.39)
        val ah = PriceRecord("汽车之家", "海南", "2026-09-25", null, 9.72, 10.33, 9.49, 8.39)
        assertNull(merge(Provinces.byShortName("海南")!!, em, ah, null, emptyList(), today, 0L).p98)
        val gdEm = PriceRecord("东方财富", "广东", "2026-09-25", 8.01, 8.63, 9.35, null, 8.31)
        val gdAh = PriceRecord("汽车之家", "广东", "2026-09-25", null, 8.63, 9.35, 13.5, 8.31)
        assertNull(merge(Provinces.byShortName("广东")!!, gdEm, gdAh, null, emptyList(), today, 0L).p98)
    }

    @Test fun autohomeOddDateSamePrices() {
        val em = PriceRecord("东方财富", "浙江", "2026-09-25", 7.95, 8.58, 9.12, null, 8.28)
        val ah = PriceRecord("汽车之家", "浙江", "2026-10-09", null, 8.58, 9.12, 11.62, 8.28)
        val nat = NationalAdjust("2026-09-25", 395, 385)
        val i = merge(Provinces.byShortName("浙江")!!, em, ah, nat, emptyList(), today, 0L)
        assertEquals("2026-09-25", i.effectiveDate); assertEquals(7.95, i.p89!!, 0.001); assertEquals(11.62, i.p98!!, 0.001)
        assertEquals(395, i.nationalGasolinePerTon); assertEquals(listOf("东方财富", "汽车之家"), i.sources)
        // 汽车之家确实更新而东方财富滞后时，采用汽车之家
        val ah2 = PriceRecord("汽车之家", "浙江", "2026-10-30", null, 8.80, 9.36, 10.9, 8.52)
        val j = merge(Provinces.byShortName("浙江")!!, em, ah2, nat, emptyList(), today, 0L)
        assertEquals("2026-10-30", j.effectiveDate); assertEquals(8.80, j.p92!!, 0.001); assertNull(j.p89); assertNull(j.nationalGasolinePerTon)
    }
}
