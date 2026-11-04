package com.youjia.chakan

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.widget.ScrollView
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
import com.youjia.chakan.data.Provinces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.3：模拟真机系统栏（状态栏 + 手势导航条）inset，检查顶部工具栏不再遮挡内容、底部不被手势条遮挡。
 * 布局断言测试始终运行（离线缓存数据即可）；截图需 -Dscreenshots=true。
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class InsetsBase {
    protected val dir = (System.getProperty("screenshotDir") ?: "screenshots") + "/v1.3"
    protected val ctx: Context get() = ApplicationProvider.getApplicationContext()
    protected abstract val tag: String
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun shots() = System.getProperty("screenshots") == "true"
    private fun live() = shots() || System.getProperty("liveTests") == "true"

    protected val topDp = 36
    protected val bottomDp = 24

    /** 模拟系统分发的 insets：状态栏在上、手势导航条在下。 */
    protected fun fakeInsets(a: Activity) {
        val d = a.resources.displayMetrics.density
        val top = (topDp * d).toInt(); val bottom = (bottomDp * d).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottom))
            .build()
        ViewCompat.dispatchApplyWindowInsets(a.findViewById(R.id.root), insets)
        a.findViewById<View>(R.id.root).requestLayout()
    }

    private fun waitFor(s: ActivityScenario<out Activity>, done: (Activity) -> Boolean) {
        val end = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < end) {
            idle(); var ok = false
            s.onActivity { ok = done(it) }
            if (ok) break
            Thread.sleep(250)
        }
        idle(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
    }

    protected fun main(): ActivityScenario<MainActivity> {
        ctx.getSharedPreferences("youjia", Context.MODE_PRIVATE).edit().putString("province", "北京").commit()
        val s = ActivityScenario.launch(MainActivity::class.java)
        if (live()) waitFor(s) { a -> !a.findViewById<SwipeRefreshLayout>(R.id.swipe).isRefreshing &&
            a.findViewById<TextView>(R.id.footer).text.startsWith("数据更新于") }
        else idle()
        s.onActivity { fakeInsets(it) }; idle()
        return s
    }

    protected fun trend(g: Grade = Grade.P92): ActivityScenario<TrendActivity> {
        val s = ActivityScenario.launch<TrendActivity>(TrendActivity.intent(ctx, Provinces.byShortName("北京")!!, g))
        if (live()) waitFor(s) { a -> a.findViewById<TextView>(R.id.footer).text.startsWith("历史数据最早") } else idle()
        s.onActivity { fakeInsets(it) }; idle()
        return s
    }

    private fun Activity.screenTop(id: Int): Int { val l = IntArray(2); findViewById<View>(id).getLocationInWindow(l); return l[1] }
    private fun Activity.screenBottom(id: Int) = screenTop(id) + findViewById<View>(id).height

    /** 截取整个窗口，并在 inset 区域画出模拟的状态栏图标与手势条，便于肉眼核对。 */
    protected fun shot(a: Activity, name: String, night: Boolean) {
        if (!shots()) return
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (night) Color.BLACK else Color.WHITE)
        root.draw(c)
        val d = a.resources.displayMetrics.density
        val top = topDp * d; val bottom = bottomDp * d
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 14 * d; isFakeBoldText = true }
        c.drawText("10:32", 16 * d, top / 2 + 5 * d, p)
        val r = root.width - 16 * d
        c.drawRoundRect(RectF(r - 22 * d, top / 2 - 6 * d, r, top / 2 + 6 * d), 2 * d, 2 * d, p)
        for (i in 0 until 4) c.drawRect(r - 50 * d + i * 5 * d, top / 2 + 6 * d - (i + 1) * 3 * d, r - 47 * d + i * 5 * d, top / 2 + 6 * d, p)
        p.color = if (night) Color.argb(220, 255, 255, 255) else Color.argb(200, 0, 0, 0)
        val cy = root.height - bottom / 2
        c.drawRoundRect(RectF(root.width / 2f - 54 * d, cy - 2.5f * d, root.width / 2f + 54 * d, cy + 2.5f * d), 3 * d, 3 * d, p)
        bmp.captureRoboImage("$dir/$tag-$name.png")
    }

    protected fun assertLayout(a: Activity, firstContent: Int) {
        val d = a.resources.displayMetrics.density
        val appBar = a.findViewById<View>(R.id.appBar)
        assertEquals("工具栏上内边距 = 状态栏高度", (topDp * d).toInt(), appBar.paddingTop)
        assertTrue("标题栏位于状态栏下方", a.screenTop(R.id.toolbar) >= (topDp * d).toInt())
        assertTrue("内容顶部(${a.screenTop(firstContent)}) 应在工具栏底部(${a.screenBottom(R.id.appBar)})之下",
            a.screenTop(firstContent) >= a.screenBottom(R.id.appBar))
        assertTrue("滚动区域顶部不与工具栏重叠", a.screenTop(R.id.scroll) >= a.screenBottom(R.id.appBar))
        val sv = a.findViewById<ScrollView>(R.id.scroll)
        assertTrue("底部内边距包含手势条高度", sv.paddingBottom >= (bottomDp * d).toInt())
        assertTrue("滚动区域延伸到窗口底部", a.screenBottom(R.id.scroll) == a.window.decorView.height)
    }

    @Test fun layout_main_noOverlap() {
        main().use { s -> s.onActivity { a -> assertLayout(a, R.id.heroSub) } }
    }

    @Test fun layout_trend_noOverlap() {
        trend().use { s -> s.onActivity { a ->
            assertLayout(a, R.id.rangeBar); assertLayout(a, R.id.tileNow)
            assertTrue((a as TrendActivity).supportActionBar?.title.toString().contains("价格走势"))
        } }
    }

    @Test fun s_light() {
        assumeTrue(shots())
        main().use { s -> s.onActivity { shot(it, "main-light", false) }
            s.onActivity { a -> a.findViewById<ScrollView>(R.id.scroll).let { it.scrollTo(0, it.getChildAt(0).height) } }; idle()
            s.onActivity { shot(it, "main-light-bottom", false) } }
        trend().use { s -> s.onActivity { shot(it, "trend-light", false) } }
    }

    @Test fun s_dark() {
        assumeTrue(shots())
        RuntimeEnvironment.setQualifiers("+night")
        main().use { s -> s.onActivity { shot(it, "main-dark", true) } }
        trend().use { s -> s.onActivity { shot(it, "trend-dark", true) } }
    }
}

@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h914dp-420dpi")
class InsetsSdk35Test : InsetsBase() { override val tag = "sdk35" }

@Config(sdk = [30], qualifiers = "zh-rCN-w411dp-h914dp-420dpi")
class InsetsSdk30Test : InsetsBase() { override val tag = "sdk30" }

/** 小屏（360dp）+ 字体 1.3 倍。 */
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
class InsetsSmallFontTest : InsetsBase() {
    override val tag = "small360-font1.3"
    @org.junit.Before fun font() = RuntimeEnvironment.setFontScale(1.3f)
    @Test fun s_trend_alldetail() {
        assumeTrue(System.getProperty("screenshots") == "true")
        trend(Grade.P92).use { s -> s.onActivity { it.findViewById<ScrollView>(R.id.scroll).let { v -> v.scrollTo(0, 99999) } }
            shadowOf(Looper.getMainLooper()).idle()
            s.onActivity { shot(it, "trend-light-bottom", false) } }
    }
}
