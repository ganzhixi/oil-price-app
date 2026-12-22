package com.youjia.chakan

import android.content.Context
import android.net.ConnectivityManager
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.youjia.chakan.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 首页交互（离线，使用 fixtures 历史数据）：走势图默认居中、拖动、离开后复位，油号切换。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h914dp-420dpi")
class HomeScreenTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = ctx.getSharedPreferences("youjia", Context.MODE_PRIVATE)
    private val today = Dates.todayChina()
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
    private fun fx(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText(Charsets.UTF_8)

    @Before fun seed() {
        val nat = HistoryParser.parseNational(fx("em_hist_national.json"))
        val pts = HistoryParser.attachNational(HistoryParser.parseProvince(fx("em_hist_beijing.json"), "北京"), nat)
        val hist = ProvinceHistory("北京", pts, 0L, nat.entries.sortedBy { it.key }.map {
            NationalPoint(Dates.format(it.key), it.value.first, it.value.second) })
        val window = Dates.format(today + 1)
        val info = OilInfo("北京", "2026-09-25", 8.06, 8.61, 9.16, 10.63, 8.36, 0.32, 0.33, 395, 380, window, false,
            listOf(Forecast("金联创", -260, false, null, window, null, 8), Forecast("卓创资讯", -255, false, null, window, null, 8)),
            listOf("东方财富"), System.currentTimeMillis())
        prefs.edit().putString("province", "北京").putString("cache_北京", info.toJson())
            .putString(TrendActivity.CACHE_PREFIX + "北京", hist.toJson()).commit()
        @Suppress("DEPRECATION")
        shadowOf(ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).setActiveNetworkInfo(null)
    }

    private fun drag(v: View, dx: Float, dy: Float = 0f) {
        val t0 = SystemClock.uptimeMillis(); val x = v.width / 2f; val y = v.height / 2f
        fun send(action: Int, f: Float, t: Long) = MotionEvent.obtain(t0, t0 + t, action, x + dx * f, y + dy * f, 0)
            .let { v.dispatchTouchEvent(it); it.recycle() }
        send(MotionEvent.ACTION_DOWN, 0f, 0)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, i / 10f, i * 40L)
        send(MotionEvent.ACTION_MOVE, 1f, 600)
        send(MotionEvent.ACTION_UP, 1f, 620)
    }

    private fun home(block: (ActivityScenario<MainActivity>) -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use { idle(); block(it) }

    @Test fun chart_startsCenteredOnToday() = home { s ->
        s.onActivity { a ->
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.chartArea).visibility)
            assertEquals(today.toDouble(), a.chart.centerDay, 0.001)
            assertEquals("今天", a.chart.centerLabel())
        }
    }

    @Test fun chart_dragRight_showsEarlierAndSnapsToAdjustment() = home { s ->
        s.onActivity { drag(it.chart, 500f) }; idle()
        s.onActivity { a ->
            assertTrue(a.chart.centerDay < today - 20)
            assertEquals("应停在某个调价日上", Math.rint(a.chart.centerDay), a.chart.centerDay, 0.001)
            assertTrue(a.chart.centerLabel(), Regex("月\\d+日 \\d+\\.\\d\\d$").containsMatchIn(a.chart.centerLabel()))
            assertEquals("回到今天", a.findViewById<TextView>(R.id.chartAction).text)
            a.findViewById<View>(R.id.chartAction).performClick()
        }
        idle()
        s.onActivity { assertTrue(it.chart.isAtLatest) }
    }

    @Test fun chart_dragLeft_stopsAtPrediction() = home { s ->
        s.onActivity { drag(it.chart, -800f) }; idle()
        s.onActivity { a -> assertTrue(a.chart.centerLabel(), a.chart.centerLabel().contains("预计")) }
    }

    @Test fun chart_verticalDrag_doesNotMove() = home { s ->
        s.onActivity { drag(it.chart, 40f, 400f) }; idle()
        s.onActivity { assertTrue(it.chart.isAtLatest) }
    }

    @Test fun chart_resetsAfterLeavingScreen() = home { s ->
        s.onActivity { drag(it.chart, 500f) }; idle()
        s.onActivity { assertFalse(it.chart.isAtLatest) }
        s.moveToState(Lifecycle.State.CREATED); s.moveToState(Lifecycle.State.RESUMED); idle()
        s.onActivity { assertTrue(it.chart.isAtLatest); assertEquals("左右拖动", it.findViewById<TextView>(R.id.chartAction).text) }
    }

    @Test fun chart_tap_opensTrend() = home { s ->
        s.onActivity { a ->
            drag(a.chart, 0f)
            assertEquals(TrendActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        }
    }

    @Test fun grade_selectionIsRememberedAndResetsChart() {
        home { s ->
            s.onActivity { drag(it.chart, 500f) }; idle()
            s.onActivity { a -> a.findViewById<LinearLayout>(R.id.grades).getChildAt(4).performClick() }; idle()
            s.onActivity { a ->
                assertEquals("8.36", a.findViewById<TextView>(R.id.price).text)
                assertTrue(a.chart.isAtLatest)
            }
        }
        home { s -> s.onActivity { assertEquals("0号柴油", it.findViewById<TextView>(R.id.title).text) } }
    }

    @Test fun grade98_hidesChart() = home { s ->
        s.onActivity { a ->
            a.findViewById<LinearLayout>(R.id.grades).getChildAt(3).performClick()
            assertEquals("10.63", a.findViewById<TextView>(R.id.price).text)
            assertEquals(View.GONE, a.findViewById<View>(R.id.chartArea).visibility)
            assertTrue(a.findViewById<TextView>(R.id.chartEmpty).text.contains("98"))
        }
    }

    @Test fun provincePicker_coversAllProvinces() =
        assertEquals(Provinces.ALL.map { it.shortName }.sorted(), ProvincePicker.REGIONS.flatMap { it.second }.sorted())

    private fun info(vararg f: Forecast) = OilInfo("北京", null, null, 8.02, null, null, 7.74, null, null, null, null,
        "2026-12-24", false, f.toList(), emptyList(), 0L)
    private fun f(perTon: Int?, stalled: Boolean = false, window: String? = "2026-12-24") = Forecast("甲", perTon, stalled, null, window, null, null)

    @Test fun forecast_text() {
        val down = Formatter.forecastSummary(info(f(-260), f(-255)), Grade.P92)!!
        assertEquals("预计下调 0.19 元/升", Formatter.forecastTitle(down))
        assertEquals("92号约 8.02 → 7.83，加满 50 升约省 9.5 元", Formatter.forecastEffect(down, Grade.P92, 8.02))
        val up = Formatter.forecastSummary(info(f(205), f(200)), Grade.P92)!!
        assertEquals("预计上调 0.15 元/升", Formatter.forecastTitle(up))
        assertTrue(Formatter.forecastEffect(up, Grade.P92, 8.02)!!.contains("多花"))
        val stall = Formatter.forecastSummary(info(f(-20, stalled = true)), Grade.P92)!!
        assertEquals("预计本轮不调价", Formatter.forecastTitle(stall))
        assertNull("过期窗口的预测不使用", Formatter.forecastSummary(info(f(-260, window = "2026-12-10")), Grade.P92))
    }

    @Test fun cycleWorkday() {
        val w = Dates.toEpochDay(2026, 12, 24)
        assertEquals(8, AdjustCalendar.cycleWorkday(w, Dates.toEpochDay(2026, 12, 22)))
        assertEquals(10, AdjustCalendar.cycleWorkday(w, w))
        assertEquals(1, AdjustCalendar.cycleWorkday(w, Dates.toEpochDay(2026, 12, 11)))
        assertNull(AdjustCalendar.cycleWorkday(w, w + 1))
    }
}
