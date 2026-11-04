package com.youjia.chakan

import com.youjia.chakan.data.*
import org.junit.Assert.*
import org.junit.Test

/** 首页角标必须反映最近一次调价窗口，而不是东方财富上一次真正变价记录。 */
class WindowChangeTest {
    private fun fx(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText(Charsets.UTF_8)
    private fun d(y: Int, m: Int, dd: Int) = Dates.toEpochDay(y, m, dd)

    private fun beijing(): ProvinceHistory {
        val nat = HistoryParser.parseNational(fx("em_hist_national.json"))
        val pts = HistoryParser.attachNational(HistoryParser.parseProvince(fx("em_hist_beijing.json"), "北京"), nat)
        return ProvinceHistory("北京", pts, 0L, nat.entries.sortedBy { it.key }.map {
            NationalPoint(Dates.format(it.key), it.value.first, it.value.second)
        })
    }

    /** 构造一份“浙江”风格的 OilInfo：最近真正变价是 9月25日执行、↑0.32，但 10月15日窗口已搁浅。 */
    private fun zhejiangInfo(chg92: Double = 0.32, chg0: Double = 0.33) = OilInfo(
        province = "浙江",
        effectiveDate = "2026-09-25",
        p89 = 7.95, p92 = 8.58, p95 = 9.12, p98 = 11.62, p0 = 8.28,
        chg92 = chg92, chg0 = chg0,
        nationalGasolinePerTon = 395, nationalDieselPerTon = 380,
        nextWindow = "2026-10-29", nextWindowEstimated = true,
        forecasts = emptyList(), sources = listOf("东方财富"), fetchedAt = 0L,
    )

    @Test fun afterStallWindow_historyShowsPing() {
        val today = d(2026, 10, 22)
        val h = beijing()
        // 北京 92：走势图已确认 10-15 搁浅
        val r = WindowChange.forGrade(h, Grade.P92, zhejiangInfo().copy(province = "北京", p92 = 8.61), today)!!
        assertEquals(PointKind.STALLED, r.kind)
        assertEquals(0.0, r.change!!, 0.0001)
        assertEquals(d(2026, 10, 15), r.windowDay)
        assertEquals("持平", Formatter.change(r.change))
        assertTrue(r.fromHistory)
        // 柴油同样搁浅
        val diesel = WindowChange.forGrade(h, Grade.P0, zhejiangInfo().copy(province = "北京"), today)!!
        assertEquals(PointKind.STALLED, diesel.kind)
        assertEquals(0.0, diesel.change!!, 0.0001)
        // 说明文案
        assertEquals(d(2026, 10, 15), WindowChange.latestStallWindow(h, zhejiangInfo().copy(province = "北京"), today))
    }

    @Test fun afterStallWindow_fallbackWithoutHistoryAlsoShowsPing() {
        val today = d(2026, 10, 22)
        val info = zhejiangInfo()
        // 无历史时：不能继续用东方财富的 ↑0.32
        val r = WindowChange.forGrade(null, Grade.P92, info, today)!!
        assertEquals(PointKind.STALLED, r.kind)
        assertEquals(0.0, r.change!!, 0.0001)
        assertEquals(d(2026, 10, 15), r.windowDay)
        assertEquals("持平", Formatter.change(r.change))
        assertFalse(r.fromHistory)
        val d0 = WindowChange.forGrade(null, Grade.P0, info, today)!!
        assertEquals(PointKind.STALLED, d0.kind)
        assertEquals(0.0, d0.change!!, 0.0001)
    }

    @Test fun rightAfterRealUpWindow_showsUpDelta() {
        // 9月25日刚执行上调，今天是 9月26日——此时还没有后续搁浅窗口
        val today = d(2026, 9, 26)
        val info = zhejiangInfo()
        val r = WindowChange.forGrade(null, Grade.P92, info, today)!!
        assertEquals(PointKind.UP, r.kind)
        assertEquals(0.32, r.change!!, 0.0001)
        assertEquals("↑0.32", Formatter.change(r.change))
        assertNull(WindowChange.latestStallWindow(null, info, today))

        val h = beijing()
        val fromHist = WindowChange.forGrade(h, Grade.P92, info.copy(province = "北京", p92 = 8.61), today)!!
        assertEquals(PointKind.UP, fromHist.kind)
        assertTrue(fromHist.change!! > 0.2)
    }

    @Test fun rightAfterRealDownWindow_showsDownDelta() {
        val today = d(2026, 9, 26)
        val info = zhejiangInfo(chg92 = -0.15, chg0 = -0.12)
        val r = WindowChange.forGrade(null, Grade.P92, info, today)!!
        assertEquals(PointKind.DOWN, r.kind)
        assertEquals(-0.15, r.change!!, 0.0001)
        assertEquals("↓0.15", Formatter.change(r.change))
    }

    @Test fun grade98_noBadge() {
        assertNull(WindowChange.forGrade(beijing(), Grade.P98, zhejiangInfo(), d(2026, 10, 22)))
    }

    @Test fun formatterChangeZeroIsPing() {
        assertEquals("持平", Formatter.change(0.0))
        assertEquals("持平", Formatter.change(0.00001))
        assertEquals("↑0.32", Formatter.change(0.32))
    }
}
