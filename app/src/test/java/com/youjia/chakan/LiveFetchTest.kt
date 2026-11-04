package com.youjia.chakan

import com.youjia.chakan.data.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 联网测试：./gradlew testReleaseUnitTest -DliveTests=true */
class LiveFetchTest {
    private val live = System.getProperty("liveTests") == "true"

    @Test fun liveProvinces() {
        assumeTrue("liveTests disabled", live)
        val repo = OilRepository()
        val today = Dates.todayChina()
        for (name in listOf("北京", "广东", "新疆", "西藏", "海南", "浙江")) {
            val p = Provinces.byShortName(name)!!
            val em = runCatching { repo.fetchEastmoney(p) }
            val ah = runCatching { repo.fetchAutohome(p) }
            println("[$name] 东方财富: ${em.getOrElse { "ERROR $it" }}")
            println("[$name] 汽车之家: ${ah.getOrElse { "ERROR $it" }}")
            assertNotNull("eastmoney $name", em.getOrNull()?.p92)
            assertNotNull("autohome $name", ah.getOrNull()?.p92)
            val info = repo.load(p)
            println("[$name] 合并: 89=${Formatter.price(info.p89)} 92=${Formatter.price(info.p92)} 95=${Formatter.price(info.p95)} " +
                "98=${Formatter.price(info.p98)} 0=${Formatter.price(info.p0)} | 最近调价=${Formatter.lastAdjust(info)} | " +
                "全国=${Formatter.nationalAdjust(info)} | 下次窗口=${Formatter.nextWindow(info, today)} | 来源=${info.sources}")
            println("[$name] 预测:\n" + Formatter.forecasts(info))
            assertNotNull(info.p92); assertNotNull(info.p95); assertNotNull(info.p0); assertNotNull(info.effectiveDate)
            assertNotNull(info.nextWindow)
        }
        val jlc = repo.fetchJlc(today); val zc = repo.fetchSci99(today)
        println("金联创: $jlc\n卓创: $zc")
        assertTrue("at least one forecast source", jlc != null || zc != null)
        repo.shutdown()
    }
}
