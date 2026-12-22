package com.youjia.chakan

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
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
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowNetworkInfo
import android.net.ConnectivityManager
import android.net.NetworkInfo

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h914dp-420dpi")
@Suppress("DEPRECATION")
class UiScreenshotTest {
    private val dir = (System.getProperty("screenshotDir") ?: "screenshots") + "/v1.6"
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    @Before fun check() = assumeTrue(System.getProperty("screenshots") == "true")
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun prefs() = ctx.getSharedPreferences("youjia", Context.MODE_PRIVATE)

    private fun fakeInsets(a: Activity) {
        val d = a.resources.displayMetrics.density
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (36 * d).toInt(), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * d).toInt()))
            .build()
        ViewCompat.dispatchApplyWindowInsets(a.findViewById(R.id.root), insets)
        a.findViewById<View>(R.id.root).requestLayout(); idle()
    }

    private fun shot(a: Activity, name: String, night: Boolean, sheet: View? = null) {
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (night) Color.BLACK else Color.WHITE)
        root.draw(c)
        if (sheet != null) {
            c.drawColor(Color.argb(115, 0, 0, 0))
            c.save(); c.translate(0f, (root.height - sheet.height).toFloat()); sheet.draw(c); c.restore()
        }
        val dens = a.resources.displayMetrics.density
        val top = 36 * dens; val bottom = 24 * dens
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (night) Color.WHITE else Color.DKGRAY
            textSize = 14 * dens; isFakeBoldText = true
        }
        c.drawText("17:34", 16 * dens, top / 2 + 5 * dens, p)
        val r = root.width - 16 * dens
        c.drawRoundRect(RectF(r - 22 * dens, top / 2 - 6 * dens, r, top / 2 + 6 * dens), 2 * dens, 2 * dens, p)
        p.color = if (night) Color.argb(220, 255, 255, 255) else Color.argb(180, 0, 0, 0)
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
                    a.findViewById<TextView>(R.id.updated).text.endsWith("更新")
            }
            if (done) break
            Thread.sleep(300)
        }
        idle(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    }

    private fun waitTrend(s: ActivityScenario<TrendActivity>) {
        val end = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < end) {
            idle()
            var done = false
            s.onActivity { a ->
                done = a.findViewById<TextView>(R.id.footer).text.startsWith("历史数据最早") ||
                    (a.findViewById<View>(R.id.empty).visibility == View.VISIBLE &&
                        !a.findViewById<TextView>(R.id.empty).text.startsWith("正在"))
            }
            if (done) break
            Thread.sleep(250)
        }
        idle()
    }

    private fun seedBeijing() {
        val p = Provinces.byShortName("北京")!!
        val info = OilRepository().load(p)
        val hist = HistoryRepository().load(p)
        prefs().edit()
            .putString("province", "北京")
            .putString("cache_北京", info.toJson())
            .putString(TrendActivity.CACHE_PREFIX + "北京", hist.toJson())
            .commit()
    }

    @Test fun s01_main_light() {
        seedBeijing()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            s.onActivity { a -> fakeInsets(a); shot(a, "01-main-beijing-light", false) }
            s.onActivity { a ->
                val sv = a.findViewById<ScrollView>(R.id.scroll)
                sv.scrollTo(0, sv.getChildAt(0).height)
            }; idle()
            s.onActivity { a -> fakeInsets(a); shot(a, "01b-main-beijing-scrolled", false) }
        }
    }

    @Test fun s02_main_dark() {
        seedBeijing()
        RuntimeEnvironment.setQualifiers("+night")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            s.onActivity { a -> fakeInsets(a); shot(a, "02-main-beijing-dark", true) }
        }
    }

    @Test fun s03_trend_light() {
        seedBeijing()
        val p = Provinces.byShortName("北京")!!
        ActivityScenario.launch<TrendActivity>(TrendActivity.intent(ctx, p, Grade.P92)).use { s ->
            waitTrend(s)
            s.onActivity { a ->
                fakeInsets(a)
                val stall = a.shown.indexOfLast { it.kind == PointKind.STALLED }
                if (stall >= 0) {
                    val chart = a.chart
                    val t = SystemClock.uptimeMillis()
                    fun ev(action: Int, i: Int) = MotionEvent.obtain(t, t, action, chart.xForIndex(i), chart.yForIndex(i), 0)
                    chart.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, chart.selected))
                    chart.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, stall))
                    chart.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, stall))
                }
                shot(a, "03-trend-beijing-92-light", false)
            }
        }
    }

    @Test fun s04_trend_dark() {
        seedBeijing()
        RuntimeEnvironment.setQualifiers("+night")
        val p = Provinces.byShortName("北京")!!
        ActivityScenario.launch<TrendActivity>(TrendActivity.intent(ctx, p, Grade.P92)).use { s ->
            waitTrend(s)
            s.onActivity { a -> fakeInsets(a); shot(a, "04-trend-beijing-92-dark", true) }
        }
    }

    @Test fun s05_offline() {
        seedBeijing()
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.DISCONNECTED, ConnectivityManager.TYPE_WIFI, 0, false, NetworkInfo.State.DISCONNECTED)
        )
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            idle(); Thread.sleep(800); idle()
            s.onActivity { a ->
                fakeInsets(a); shot(a, "05-main-offline-banner", false)
            }
        }
    }

    @Test fun s06_province_picker() {
        seedBeijing()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            s.onActivity { a -> fakeInsets(a); a.findViewById<View>(R.id.province).performClick() }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            s.onActivity { shot(it, "06-province-picker", false, org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) }
        }
    }

    @Test fun s08_chart_dragged() {
        seedBeijing()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            s.onActivity { a ->
                fakeInsets(a)
                val t = SystemClock.uptimeMillis(); val y = a.chart.height / 2f; val x = a.chart.width / 2f
                fun send(action: Int, dx: Float, at: Long) = a.chart.dispatchTouchEvent(MotionEvent.obtain(t, t + at, action, x + dx, y, 0))
                send(MotionEvent.ACTION_DOWN, 0f, 0)
                for (i in 1..10) send(MotionEvent.ACTION_MOVE, i * 45f, i * 40L)
                send(MotionEvent.ACTION_MOVE, 450f, 600); send(MotionEvent.ACTION_UP, 450f, 620)
            }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            s.onActivity { shot(it, "08-main-chart-dragged", false) }
        }
    }

    @Test fun s07_icon_preview() {
        val dens = 3f
        val w = (411 * dens).toInt(); val h = (640 * dens).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#F7F7F8"))
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111113"); textSize = 42f; isFakeBoldText = true }
        c.drawText("应用图标预览", 48f, 80f, title)
        val fg = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_fg)!!
        val bg = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_bg)!!
        val mono = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_mono)!!
        fun drawIcon(dBg: Drawable?, dFg: Drawable, x: Float, y: Float, size: Float, mask: String) {
            val left = x; val top = y; val right = x + size; val bottom = y + size
            c.save()
            when (mask) {
                "circle" -> c.clipPath(Path().apply { addCircle((left + right) / 2, (top + bottom) / 2, size / 2, Path.Direction.CW) })
                "squircle" -> c.clipPath(Path().apply { addRoundRect(RectF(left, top, right, bottom), size * 0.22f, size * 0.22f, Path.Direction.CW) })
                "rounded" -> c.clipPath(Path().apply { addRoundRect(RectF(left, top, right, bottom), size * 0.12f, size * 0.12f, Path.Direction.CW) })
            }
            dBg?.setBounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt()); dBg?.draw(c)
            dFg.setBounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt()); dFg.draw(c)
            c.restore()
            val lab = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#6B6B73"); textSize = 28f }
            c.drawText(mask, left, bottom + 40f, lab)
        }
        val size = 220f; var x = 48f; val y = 140f
        for (m in listOf("circle", "squircle", "rounded")) {
            drawIcon(bg, fg, x, y, size, m); x += size + 48f
        }
        // full + dark wallpaper
        drawIcon(bg, fg, 48f, 440f, 280f, "full")
        c.drawRoundRect(RectF(380f, 440f, 660f, 720f), 24f, 24f, Paint().apply { color = Color.parseColor("#0A0A0A") })
        drawIcon(bg, fg, 410f, 470f, 220f, "dark")
        // mono
        c.drawRoundRect(RectF(48f, 800f, 268f, 1020f), 24f, 24f, Paint().apply { color = Color.parseColor("#111113") })
        mono.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        drawIcon(null, mono, 48f, 800f, 220f, "mono")
        bmp.captureRoboImage("$dir/07-icon-preview.png")
    }
}
