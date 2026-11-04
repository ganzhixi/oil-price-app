package com.youjia.chakan

import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 统一的 edge-to-edge 处理（Android 5–15）。
 * v1.5：顶栏改为浅/深自适应（近白 / 真黑），状态栏图标用 SystemBarStyle.auto 跟随主题。
 */
object SystemBars {
    fun setup(activity: AppCompatActivity, scrollContent: View) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM),
        )
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        activity.setSupportActionBar(toolbar)
        apply(activity.findViewById(R.id.root), activity.findViewById(R.id.appBar), scrollContent)
    }

    fun apply(root: View, appBar: View, scrollContent: View) {
        val base = intArrayOf(scrollContent.paddingLeft, scrollContent.paddingTop, scrollContent.paddingRight, scrollContent.paddingBottom)
        if (scrollContent is ViewGroup) scrollContent.clipToPadding = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            appBar.setPadding(bars.left, bars.top, bars.right, 0)
            scrollContent.setPadding(base[0] + bars.left, base[1], base[2] + bars.right, base[3] + bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    private val LIGHT_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
    private val DARK_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)
}
