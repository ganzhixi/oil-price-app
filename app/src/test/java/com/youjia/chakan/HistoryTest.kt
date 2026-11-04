package com.youjia.chakan

import com.youjia.chakan.data.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class HistoryTest {
    private fun fx(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText(Charsets.UTF_8)
    private val today = Dates.toEpochDay(2026, 10, 21)
    private fun d(y: Int, m: Int, dd: Int) = Dates.toEpochDay(y, m, dd)

    private fun beijing(): ProvinceHistory {
        val nat = HistoryParser.parseNational(fx("em_hist_national.json"))
        val pts = HistoryParser.attachNational(HistoryParser.parseProvince(fx("em_hist_beijing.json"), "北京"), nat)
        return ProvinceHistory("北京", pts, 0L, nat.entries.sortedBy { it.key }.map { NationalPoint(Dates.format(it.key), it.value.first, it.value.second) })
    }

    @Test fun parseBeijingHistory() {
        val h = beijing().points
        assertTrue(h.size > 250)
        assertEquals("2009-01-15", h.first().effectiveDate)
        assertEquals("2026-09-25", h.last().effectiveDate); assertEquals(8.61, h.last().p92!!, 0.001)
        assertEquals(395, h.last().nationalGasoline)
        assertTrue(h.zipWithNext().all { (a, b) -> a.effectiveDate < b.effectiveDate })
    }

    @Test fun holidayTable() {
        assertTrue((2009..2026).all { it in AdjustCalendar.knownYears })
        assertTrue(AdjustCalendar.isWorkday(d(2026, 10, 10)))   // 国庆调休上班（周六）
        assertFalse(AdjustCalendar.isWorkday(d(2026, 10, 5)))
        assertTrue(AdjustCalendar.isWorkday(d(2013, 1, 5)))
        assertFalse(AdjustCalendar.isWorkday(d(2015, 9, 3)))    // 抗战胜利纪念日
    }

    @Test fun everyWindowHasAPoint_2025_2026() {
        val tl = Trend.timeline(beijing(), Grade.P92, today)
        assertTrue("mismatches: ${tl.mismatches}", tl.mismatches.isEmpty())
        assertEquals(d(2026, 10, 29), tl.nextWindow)
        // 期望窗口：从 2025-01-02 窗口（1 月 3 日执行）起每 10 个工作日一个，直到今天之前
        val expected = ArrayList<Long>()
        var w = d(2025, 1, 2)
        while (w < today) { expected.add(w); w = AdjustCalendar.addWorkdays(w, 10) }
        val got = tl.points.map { it.day - 1 }.filter { it >= d(2025, 1, 2) }
        assertEquals(expected.map { Dates.format(it) }, got.map { Dates.format(it) })
        // 10 月 15 日窗口搁浅
        val oct15 = tl.points.single { it.day - 1 == d(2026, 10, 15) }
        assertEquals(PointKind.STALLED, oct15.kind); assertTrue(oct15.synthesized)
        assertEquals(8.61, oct15.price, 0.001); assertEquals(0.0, oct15.change!!, 0.0001)
        assertNull(oct15.nextDay)
        val sep = tl.points.single { it.day == d(2026, 9, 25) }
        assertEquals(PointKind.UP, sep.kind); assertEquals(d(2026, 10, 16), sep.nextDay)
        assertEquals("本次窗口搁浅，价格未调整", TrendText.national(oct15))
        assertEquals("至今（已6天）", TrendText.duration(oct15, today))
        assertEquals("21天（9月25日—2026年10月15日）".replace("21天", "${d(2026, 10, 16) - d(2026, 9, 25)}天"), TrendText.duration(sep, today))
        println("2025-2026 共 ${got.size} 个窗口，其中搁浅 ${tl.points.count { it.synthesized && it.day > d(2025, 1, 1) }} 个")
    }

    @Test fun estimatedAndFloorNotes() {
        val tl = Trend.timeline(beijing(), Grade.P92, today)
        val est = tl.points.single { it.day == d(2015, 4, 25) }
        assertTrue(est.estimated); assertEquals(PointKind.UP, est.kind)
        assertTrue(est.price > 6.22 && est.price < 6.67)
        val floor = tl.points.filter { it.synthesized && it.day in d(2016, 1, 14)..d(2016, 4, 13) }
        assertTrue(floor.isNotEmpty()); assertTrue(floor.all { it.note?.contains("地板价") == true })
        // 2013-03-27 之前只画真实调价
        assertTrue(tl.points.none { it.synthesized && it.day < Trend.MECH_START })
        println("北京 92 全部节点 ${tl.points.size}，推算搁浅 ${tl.points.count { it.synthesized }}，估算 ${tl.points.count { it.estimated }}")
    }

    @Test fun statsAndPredicted() {
        val tl = Trend.timeline(beijing(), Grade.P92, today)
        val y1 = Trend.range(tl.points, 1, today)
        val s = Trend.stats(y1)!!
        assertEquals(8.61, s.current.price, 0.001); assertEquals(PointKind.STALLED, s.current.kind)
        assertEquals(y1.size, s.ups + s.downs + s.stalls + s.flats + (if (y1.first().change == null) 1 else 0))
        assertTrue(s.stalls >= 2)
        println(TrendText.summary(s))
        val pr = Trend.predicted(tl.points.last(), d(2026, 10, 29), 308, false, Grade.P92)
        assertEquals(PointKind.PREDICTED, pr.kind); assertEquals(8.84, pr.price, 0.001); assertEquals(d(2026, 10, 30), pr.day)
        assertNull(Trend.stats(listOf(pr)))
    }

    @Test fun noHistoryFor98() = assertTrue(Trend.timeline(beijing(), Grade.P98, today).points.isEmpty())

    @Test fun cacheRoundTrip() {
        val h = beijing()
        assertEquals(h, ProvinceHistory.fromJson(h.toJson()))
    }

    @Test fun liveHistory() {
        assumeTrue(System.getProperty("liveTests") == "true")
        val repo = HistoryRepository()
        val now = Dates.todayChina()
        for (name in listOf("北京", "广东", "新疆", "西藏", "海南", "湖南")) {
            val h = repo.load(Provinces.byShortName(name)!!)
            for (g in listOf(Grade.P92, Grade.P0, Grade.P89)) {
                val tl = Trend.timeline(h, g, now)
                println("[$name ${g.label}] 节点 ${tl.points.size}（推算搁浅 ${tl.points.count { it.synthesized }}，估算 ${tl.points.count { it.estimated }}，非窗口日 ${tl.points.filter { it.note?.startsWith("非调价") == true }.map { Dates.format(it.day) }}），" +
                    "最早 ${tl.points.firstOrNull()?.let { Dates.format(it.day) }}，下次窗口 ${tl.nextWindow?.let { Dates.format(it) }}，不吻合 ${tl.mismatches}")
                assertTrue("$name ${g.label} mismatches ${tl.mismatches}", tl.mismatches.isEmpty())
                if (g != Grade.P89) assertTrue(tl.points.any { it.day - 1 == d(2026, 10, 15) && it.kind == PointKind.STALLED })
            }
            assertEquals(h.points.last().p92!!, OilRepository().fetchEastmoney(Provinces.byShortName(name)!!)!!.p92!!, 0.006)
        }
    }
}
