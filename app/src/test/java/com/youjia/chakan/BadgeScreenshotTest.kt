package com.youjia.chakan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.youjia.chakan.data.Grade
import com.youjia.chakan.data.HistoryRepository
import com.youjia.chakan.data.OilRepository
import com.youjia.chakan.data.PointKind
import com.youjia.chakan.data.Provinces
import com.youjia.chakan.data.Trend
import com.youjia.chakan.data.WindowChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** v1.4：搁浅窗口后首页角标应为「持平」。 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h914dp-420dpi")
class BadgeScreenshotTest {
    private val dir = (System.getProperty("screenshotDir") ?: "screenshots") + "/v1.4"
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    @Before fun check() = assumeTrue(System.getProperty("screenshots") == "true")
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun prefs() = ctx.getSharedPreferences("youjia", Context.MODE_PRIVATE)

    private fun fakeInsets(a: android.app.Activity) {
        val d = a.resources.displayMetrics.density
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (36 * d).toInt(), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * d).toInt()))
            .build()
        ViewCompat.dispatchApplyWindowInsets(a.findViewById(R.id.root), insets)
        a.findViewById<View>(R.id.root).requestLayout(); idle()
    }

    private fun shot(a: android.app.Activity, name: String) {
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE); root.draw(c)
        val dens = a.resources.displayMetrics.density
        val top = 36 * dens; val bottom = 24 * dens
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 14 * dens; isFakeBoldText = true }
        c.drawText("15:49", 16 * dens, top / 2 + 5 * dens, p)
        p.color = Color.argb(200, 0, 0, 0)
        val cy = root.height - bottom / 2
        c.drawRoundRect(RectF(root.width / 2f - 54 * dens, cy - 2.5f * dens, root.width / 2f + 54 * dens, cy + 2.5f * dens), 3 * dens, 3 * dens, p)
        bmp.captureRoboImage("$dir/$name.png")
    }

    private fun waitMain(s: ActivityScenario<MainActivity>) {
        val end = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < end) {
            idle()
            var done = false
            s.onActivity { a ->
                done = !a.findViewById<SwipeRefreshLayout>(R.id.swipe).isRefreshing &&
                    a.findViewById<TextView>(R.id.footer).text.startsWith("数据更新于")
            }
            if (done) break
            Thread.sleep(300)
        }
        idle(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    }

    @Test fun main_beijing_stall_badges() {
        // 预热历史缓存，确保角标走 Trend.timeline
        val p = Provinces.byShortName("北京")!!
        val hist = HistoryRepository().load(p)
        val info = OilRepository().load(p)
        prefs().edit()
            .putString("province", "北京")
            .putString("cache_北京", info.toJson())
            .putString(TrendActivity.CACHE_PREFIX + "北京", hist.toJson())
            .commit()
        val today = com.youjia.chakan.data.Dates.todayChina()
        val latest = Trend.latest(hist, Grade.P92, today)!!
        assertEquals(PointKind.STALLED, latest.kind)
        val badge = WindowChange.forGrade(hist, Grade.P92, info, today)!!
        assertEquals(PointKind.STALLED, badge.kind)
        assertEquals("持平", Formatter.change(badge.change))

        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            s.onActivity { a ->
                fakeInsets(a)
                // 从界面读角标文字
                val rows = a.findViewById<android.widget.LinearLayout>(R.id.priceRows)
                var foundPing = false
                for (i in 0 until rows.childCount) {
                    val ch = rows.getChildAt(i).findViewById<TextView>(R.id.change)
                    if (ch.visibility == View.VISIBLE && ch.text == "持平") foundPing = true
                }
                assertTrue("首页应显示持平角标，而不是旧的 ↑0.xx", foundPing)
                val note = a.findViewById<TextView>(R.id.stallNote)
                assertEquals(View.VISIBLE, note.visibility)
                assertTrue(note.text.contains("搁浅"))
                shot(a, "01-main-beijing-stall-badges")
            }
        }
    }

    @Test fun trend_beijing_confirms_stall() {
        val p = Provinces.byShortName("北京")!!
        prefs().edit().putString("province", "北京")
            .putString(TrendActivity.CACHE_PREFIX + "北京", HistoryRepository().load(p).toJson())
            .commit()
        ActivityScenario.launch<TrendActivity>(TrendActivity.intent(ctx, p, Grade.P92)).use { s ->
            val end = System.currentTimeMillis() + 90_000
            while (System.currentTimeMillis() < end) {
                idle()
                var done = false
                s.onActivity { a -> done = a.findViewById<TextView>(R.id.footer).text.startsWith("历史数据最早") }
                if (done) break
                Thread.sleep(250)
            }
            idle()
            s.onActivity { a ->
                fakeInsets(a)
                val last = a.shown.last { it.kind != PointKind.PREDICTED }
                assertEquals(PointKind.STALLED, last.kind)
                shot(a, "02-trend-beijing-92-stall-selected")
            }
        }
    }
}
