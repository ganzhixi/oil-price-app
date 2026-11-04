package com.youjia.chakan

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
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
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

/** 真实界面截图（Robolectric 原生渲染 + 实时数据）：./gradlew testDebugUnitTest --tests '*ScreenshotTest*' -Dscreenshots=true */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h914dp-420dpi")
@Suppress("DEPRECATION")
class ScreenshotTest {
    private val dir = (System.getProperty("screenshotDir") ?: "screenshots") + "/v1.2"
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun check() = assumeTrue(System.getProperty("screenshots") == "true")

    private fun prefs() = ctx.getSharedPreferences("youjia", Context.MODE_PRIVATE)
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitMain(s: ActivityScenario<MainActivity>) {
        val end = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < end) {
            idle()
            var done = false
            s.onActivity { a -> done = !a.findViewById<SwipeRefreshLayout>(R.id.swipe).isRefreshing &&
                a.findViewById<TextView>(R.id.footer).text.startsWith("数据更新于") }
            if (done) break
            Thread.sleep(250)
        }
        idle(); Thread.sleep(500); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    }

    private fun waitTrend(s: ActivityScenario<TrendActivity>) {
        val end = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < end) {
            idle()
            var done = false
            s.onActivity { a -> done = a.findViewById<TextView>(R.id.footer).text.startsWith("历史数据最早") ||
                (a.findViewById<View>(R.id.empty).visibility == View.VISIBLE && !a.findViewById<TextView>(R.id.empty).text.startsWith("正在")) }
            if (done) break
            Thread.sleep(250)
        }
        idle()
    }

    private fun seedMainCache() {
        val info = OilRepository().load(Provinces.byShortName("北京")!!)
        prefs().edit().putString("province", "北京").putString("cache_北京", info.toJson()).commit()
    }

    private fun trend(g: Grade, p: String = "北京") =
        ActivityScenario.launch<TrendActivity>(TrendActivity.intent(ctx, Provinces.byShortName(p)!!, g))

    private fun scrollBottom(s: ActivityScenario<MainActivity>): Boolean {
        var scrolled = false
        s.onActivity { a ->
            val sv = a.findViewById<ScrollView>(R.id.scroll)
            scrolled = sv.getChildAt(0).height > sv.height
            sv.scrollTo(0, sv.getChildAt(0).height)
        }
        idle(); return scrolled
    }

    private fun touch(a: TrendActivity, idx: Int) {
        val chart = a.chart
        val t = SystemClock.uptimeMillis()
        fun ev(action: Int, i: Int) = MotionEvent.obtain(t, t, action, chart.xForIndex(i), chart.yForIndex(i), 0)
        chart.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, chart.selected))
        chart.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, (chart.selected + idx) / 2))
        chart.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, idx))
        chart.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, idx))
    }

    @Test fun s1_main() {
        prefs().edit().putString("province", "北京").commit()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            captureScreenRoboImage("$dir/01-main-beijing.png")
            if (scrollBottom(s)) captureScreenRoboImage("$dir/01b-main-beijing-scrolled.png")
        }
    }

    @Test fun s2_mainDark() {
        RuntimeEnvironment.setQualifiers("+night")
        prefs().edit().putString("province", "北京").commit()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            captureScreenRoboImage("$dir/02-main-beijing-dark.png")
        }
    }

    @Test fun s3_trendStalled() {
        seedMainCache()
        trend(Grade.P92).use { s ->
            waitTrend(s)
            // 默认选中最新的实际节点（10月15日窗口搁浅）
            s.onActivity { a -> println("selected=${a.chart.selected} kind=${a.shown[a.chart.selected].kind} size=${a.shown.size}") }
            captureScreenRoboImage("$dir/03-trend-bj92-1y-stalled-selected.png")
        }
    }

    @Test fun s4_trendUp() {
        seedMainCache()
        trend(Grade.P92).use { s ->
            waitTrend(s)
            s.onActivity { a ->
                val idx = a.shown.indices.filter { a.shown[it].kind == PointKind.UP }.let { it[it.size / 2] }
                touch(a, idx)
                println("up selected=${a.chart.selected} ${a.shown[a.chart.selected]}")
            }
            idle()
            captureScreenRoboImage("$dir/04-trend-bj92-up-selected.png")
        }
    }

    @Test fun s5_trendAll() {
        seedMainCache()
        trend(Grade.P92).use { s ->
            waitTrend(s)
            s.onActivity { a -> a.applyRange(TrendActivity.Range.ALL) }
            idle()
            s.onActivity { a ->
                val idx = a.shown.indices.first { a.shown[it].synthesized && a.shown[it].note?.contains("地板价") == true && a.shown[it].day > 18000 }
                touch(a, idx)
            }
            idle()
            captureScreenRoboImage("$dir/05-trend-bj92-all.png")
        }
    }

    @Test fun s6_trendDark() {
        RuntimeEnvironment.setQualifiers("+night")
        seedMainCache()
        trend(Grade.P0).use { s ->
            waitTrend(s)
            s.onActivity { a -> a.applyRange(TrendActivity.Range.Y3) }
            idle()
            captureScreenRoboImage("$dir/06-trend-bj-diesel-3y-dark.png")
        }
    }

    @Test fun s7_picker() {
        prefs().edit().putString("province", "北京").commit()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            s.onActivity { a -> a.findViewById<Spinner>(R.id.spinner).performClick() }
            idle()
            captureScreenRoboImage("$dir/07-province-picker.png")
        }
    }

    @Test fun s8_offline() {
        val info = OilRepository().load(Provinces.byShortName("北京")!!, System.currentTimeMillis() - 3 * 3600_000L)
        prefs().edit().putString("province", "北京").putString("cache_北京", info.toJson()).commit()
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.DISCONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, NetworkInfo.State.DISCONNECTED))
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            waitMain(s)
            captureScreenRoboImage("$dir/08-main-offline-cached.png")
        }
    }

    @Test fun s9_trend98() {
        trend(Grade.P98).use { s -> waitTrend(s); captureScreenRoboImage("$dir/09-trend-98-no-history.png") }
    }

    // ---------- 图标预览 ----------
    private fun squircle(r: RectF): Path {
        val p = Path(); val cx = r.centerX(); val cy = r.centerY(); val a = r.width() / 2
        for (i in 0..360) {
            val t = Math.toRadians(i.toDouble())
            val c = Math.cos(t); val s = Math.sin(t)
            val x = cx + a * Math.signum(c) * Math.pow(Math.abs(c), 2.0 / 5)
            val y = cy + a * Math.signum(s) * Math.pow(Math.abs(s), 2.0 / 5)
            if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
        }
        p.close(); return p
    }

    private fun maskPath(kind: Int, r: RectF): Path = Path().apply {
        val rad = r.width() / 2
        when (kind) {
            0 -> addCircle(r.centerX(), r.centerY(), rad, Path.Direction.CW)
            1 -> addPath(squircle(r))
            2 -> addRoundRect(r, rad * 0.44f, rad * 0.44f, Path.Direction.CW)
            else -> addRoundRect(r, floatArrayOf(rad, rad, rad, rad, rad * 0.25f, rad * 0.25f, rad, rad), Path.Direction.CW)
        }
    }

    private fun drawLayers(cv: Canvas, layers: List<Drawable>, r: RectF) {
        // 自适应图标图层为 108dp，可见区域为中间 72dp
        val full = r.width() * 108f / 72f
        val l = (r.centerX() - full / 2).toInt(); val t = (r.centerY() - full / 2).toInt()
        for (d in layers) { d.setBounds(l, t, l + full.toInt(), t + full.toInt()); d.draw(cv) }
    }

    @Test fun s10_iconPreview() {
        val bg = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_bg)!!
        val fg = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_fg)!!
        val mono = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_mono)!!.mutate()
        val W = 1500; val H = 1020
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.parseColor("#F2F5F7"))
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B262C"); textSize = 30f; textAlign = Paint.Align.CENTER }
        val small = Paint(text).apply { textSize = 24f; color = Color.parseColor("#5F6C77") }
        cv.drawText("油价查看 · 启动器图标预览", W / 2f, 60f, Paint(text).apply { textSize = 40f; isFakeBoldText = true })
        val labels = listOf("圆形", "超椭圆", "圆角方形", "水滴形")
        val size = 240f
        for (k in 0..3) {
            val cx = 150f + k * 250f
            val r = RectF(cx - size / 2, 110f, cx + size / 2, 110f + size)
            cv.save(); cv.clipPath(maskPath(k, r)); drawLayers(cv, listOf(bg, fg), r); cv.restore()
            cv.drawText(labels[k], cx, r.bottom + 40f, text)
        }
        // 完整图层 + 安全区
        run {
            val r = RectF(1270f - 160f, 90f, 1270f + 160f, 90f + 320f)
            bg.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); bg.draw(cv)
            fg.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); fg.draw(cv)
            val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.parseColor("#FFB020") }
            cv.drawCircle(r.centerX(), r.centerY(), r.width() * 33f / 108f, guide)
            cv.drawText("完整图层（黄圈为安全区）", r.centerX(), r.bottom + 30f, small)
        }
        // 第二行：桌面效果（浅色/深色壁纸、小尺寸）与主题图标
        val y2 = 520f
        val wall = listOf(Color.parseColor("#DCE7EC"), Color.parseColor("#1E2A30"))
        for ((i, wc) in wall.withIndex()) {
            val x0 = 60f + i * 380f
            val p = Paint().apply { color = wc }
            cv.drawRoundRect(RectF(x0, y2, x0 + 340f, y2 + 340f), 28f, 28f, p)
            val r = RectF(x0 + 90f, y2 + 60f, x0 + 250f, y2 + 220f)
            cv.save(); cv.clipPath(maskPath(0, r)); drawLayers(cv, listOf(bg, fg), r); cv.restore()
            cv.drawText("油价查看", x0 + 170f, y2 + 262f, Paint(text).apply { color = if (i == 0) Color.parseColor("#1B262C") else Color.WHITE; textSize = 28f })
            // 小尺寸（48dp@1x 约 48px）
            val rs = RectF(x0 + 146f, y2 + 282f, x0 + 194f, y2 + 330f)
            cv.save(); cv.clipPath(maskPath(0, rs)); drawLayers(cv, listOf(bg, fg), rs); cv.restore()
        }
        cv.drawText("浅色 / 深色壁纸（下方为 48px 小尺寸）", 420f, y2 + 385f, small)
        // 主题图标（Android 13+ monochrome）
        val themes = listOf(Color.parseColor("#D6E8EE") to Color.parseColor("#0E4F5E"), Color.parseColor("#2C3A40") to Color.parseColor("#BFE3EC"))
        for ((i, pair) in themes.withIndex()) {
            val cx = 980f + i * 260f
            val r = RectF(cx - 100f, y2 + 40f, cx + 100f, y2 + 240f)
            cv.save(); cv.clipPath(maskPath(0, r))
            cv.drawColor(pair.first)
            mono.colorFilter = PorterDuffColorFilter(pair.second, PorterDuff.Mode.SRC_IN)
            drawLayers(cv, listOf(mono), r)
            cv.restore()
        }
        cv.drawText("主题图标（单色图层）", 1110f, y2 + 290f, small)
        bmp.captureRoboImage("$dir/10-icon-preview.png")
    }
}
