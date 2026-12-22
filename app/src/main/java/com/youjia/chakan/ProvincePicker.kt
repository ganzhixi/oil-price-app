package com.youjia.chakan

import android.content.res.Configuration
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.youjia.chakan.data.Province
import com.youjia.chakan.data.Provinces

/** 底部弹出的省份选择，按地区分组。 */
object ProvincePicker {
    val REGIONS: List<Pair<String, List<String>>> = listOf(
        "华北" to listOf("北京", "天津", "河北", "山西", "内蒙古"),
        "东北" to listOf("辽宁", "吉林", "黑龙江"),
        "华东" to listOf("上海", "江苏", "浙江", "安徽", "福建", "江西", "山东"),
        "中南" to listOf("河南", "湖北", "湖南", "广东", "广西", "海南"),
        "西南" to listOf("重庆", "四川", "贵州", "云南", "西藏"),
        "西北" to listOf("陕西", "甘肃", "青海", "宁夏", "新疆"),
    )

    fun show(a: AppCompatActivity, current: Province, onPick: (Province) -> Unit): AppCompatDialog {
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        fun col(id: Int) = ContextCompat.getColor(a, id)
        val dialog = AppCompatDialog(a, R.style.BottomSheet)

        val sheet = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(20), px(18), px(20))
        }
        sheet.addView(TextView(a).apply {
            text = "选择省份"; textSize = 20f; setTextColor(col(R.color.textPrimary))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        })

        fun cell(name: String) = TextView(a).apply {
            val on = name == current.shortName
            text = name; textSize = 15f; gravity = Gravity.CENTER; maxLines = 1
            isSelected = on
            setTextColor(col(if (on) R.color.onInk else R.color.textPrimary))
            setBackgroundResource(if (on) R.drawable.chip_on else R.drawable.province_off)
            setOnClickListener { dialog.dismiss(); if (!on) onPick(Provinces.byShortName(name)!!) }
        }

        // 大字体或小屏放不下 5 列时改为 4 列
        val gap = px(6)
        val inner = a.resources.displayMetrics.widthPixels - px(36)
        val widest = cell("内蒙古").paint.measureText("内蒙古") + px(10)
        val columns = if ((inner - gap * 4) / 5 >= widest) 5 else 4

        for ((region, names) in REGIONS) {
            sheet.addView(TextView(a).apply {
                text = region; textSize = 13f; setTextColor(col(R.color.textSecondary)); setPadding(0, px(14), 0, 0)
            })
            for (row in names.chunked(columns)) {
                val line = LinearLayout(a)
                for (i in 0 until columns) {
                    val v = row.getOrNull(i)?.let { cell(it) } ?: Space(a)
                    line.addView(v, LinearLayout.LayoutParams(0, px(44), 1f).apply { if (i > 0) leftMargin = gap })
                }
                sheet.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = gap })
            }
        }

        val scroll = ScrollView(a).apply {
            id = R.id.provinceSheet
            setBackgroundResource(R.drawable.sheet_bg); clipToOutline = true; overScrollMode = ScrollView.OVER_SCROLL_NEVER
            addView(sheet)
        }
        dialog.setContentView(scroll)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            // Android 8 以下导航栏图标只有白色，保留系统默认的深色导航栏
            if (Build.VERSION.SDK_INT >= 26) {
                WindowCompat.setDecorFitsSystemWindows(this, false)
                @Suppress("DEPRECATION")
                navigationBarColor = android.graphics.Color.TRANSPARENT
                val night = a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                WindowCompat.getInsetsController(this, decorView).isAppearanceLightNavigationBars = !night
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            sheet.setPadding(px(18), px(20), px(18), px(20) + bars.bottom)
            insets
        }
        dialog.show()
        return dialog
    }
}
