package com.youjia.chakan

import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.Grade
import com.youjia.chakan.data.OilInfo
import com.youjia.chakan.data.OilRepository
import com.youjia.chakan.data.WindowChange
import com.youjia.chakan.data.ProvinceHistory
import com.youjia.chakan.data.PointKind
import com.youjia.chakan.data.HistoryRepository
import com.youjia.chakan.data.Province
import com.youjia.chakan.data.Provinces
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("youjia", Context.MODE_PRIVATE) }
    private val repo = OilRepository()
    private val histRepo = HistoryRepository()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0
    private var loading = false

    private lateinit var spinner: Spinner
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var banner: TextView
    private lateinit var title: TextView
    private lateinit var priceRows: LinearLayout
    private lateinit var lastAdjust: TextView
    private lateinit var national: TextView
    private lateinit var nextWindow: TextView
    private lateinit var forecast: TextView
    private lateinit var footer: TextView
    private lateinit var heroSub: TextView
    private lateinit var heroWindow: TextView
    private lateinit var heroCountdown: TextView
    private lateinit var heroForecast: TextView
    private lateinit var stallNote: TextView

    private fun col(id: Int) = ContextCompat.getColor(this, id)

    private fun detailRow(id: Int, label: String): TextView {
        val v = findViewById<View>(id)
        v.findViewById<TextView>(R.id.dLabel).text = label
        return v.findViewById(R.id.dValue)
    }

    private val current: Province
        get() = Provinces.ALL[spinner.selectedItemPosition.coerceAtLeast(0)]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        SystemBars.setup(this, findViewById(R.id.scroll))
        spinner = findViewById(R.id.spinner)
        swipe = findViewById(R.id.swipe)
        banner = findViewById(R.id.banner)
        title = findViewById(R.id.title)
        priceRows = findViewById(R.id.priceRows)
        lastAdjust = detailRow(R.id.rowLast, "最近调价")
        national = detailRow(R.id.rowNational, "全国调价幅度")
        nextWindow = detailRow(R.id.rowWindow, "下次调价窗口")
        forecast = detailRow(R.id.rowForecast, "机构预测")
        footer = findViewById(R.id.footer)
        heroSub = findViewById(R.id.heroSub); heroWindow = findViewById(R.id.heroWindow)
        heroCountdown = findViewById(R.id.heroCountdown); heroForecast = findViewById(R.id.heroForecast)
        stallNote = findViewById(R.id.stallNote)
        val names = Provinces.ALL.map { it.fullName }
        val adapter = object : ArrayAdapter<String>(this, R.layout.spinner_item_hero, names) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View =
                super.getView(position, convertView, parent).also { (it as TextView).text = "${names[position]}  ▾" }
        }
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item)
        spinner.adapter = adapter
        val saved = Provinces.byShortName(prefs.getString("province", null))
        spinner.setSelection(Provinces.ALL.indexOf(saved ?: Provinces.byShortName("北京")!!).coerceAtLeast(0), false)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val p = Provinces.ALL[position]
                if (p.shortName != prefs.getString("province", null)) {
                    prefs.edit().putString("province", p.shortName).apply()
                    showCached(p)
                    refresh()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        if (saved == null) prefs.edit().putString("province", current.shortName).apply()

        swipe.setColorSchemeColors(col(R.color.textPrimary), col(R.color.accent))
        swipe.setProgressBackgroundColorSchemeColor(col(R.color.surface))
        swipe.setOnRefreshListener { refresh() }

        showCached(current)
        refresh()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_refresh) { swipe.isRefreshing = true; refresh(); return true }
        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow(); repo.shutdown()
    }

    private fun cacheKey(p: Province) = "cache_${p.shortName}"
    /** 与 TrendActivity 共用的历史缓存键，保证首页角标与走势图同一套窗口合成。 */
    private fun histKey(p: Province) = TrendActivity.CACHE_PREFIX + p.shortName
    private fun loadHistory(p: Province): ProvinceHistory? =
        prefs.getString(histKey(p), null)?.let { ProvinceHistory.fromJson(it) }

    private fun showCached(p: Province): OilInfo? {
        val info = prefs.getString(cacheKey(p), null)?.let { OilInfo.fromJson(it) }
        if (info != null) render(p, info) else renderEmpty(p)
        return info
    }

    private fun isOnline(): Boolean = try {
        @Suppress("DEPRECATION")
        (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.isConnected == true
    } catch (e: Exception) { true }

    private fun refresh() {
        val p = current
        val gen = ++generation
        swipe.isRefreshing = true
        loading = true
        if (!isOnline()) {
            onFailed(p, gen, offline = true)
            return
        }
        io.execute {
            val result = runCatching { repo.load(p) }
            // 同步拉历史，供首页角标复用走势图的窗口合成（搁浅也算一次）
            val hist = runCatching { histRepo.load(p) }.getOrNull()
            main.post {
                if (gen != generation || isFinishing) return@post
                if (hist != null) prefs.edit().putString(histKey(p), hist.toJson()).apply()
                result.onSuccess { info ->
                    prefs.edit().putString(cacheKey(p), info.toJson()).apply()
                    banner.visibility = View.GONE
                    render(p, info)
                    swipe.isRefreshing = false
                    loading = false
                }.onFailure { onFailed(p, gen, offline = !isOnline()) }
            }
        }
    }

    private fun onFailed(p: Province, gen: Int, offline: Boolean) {
        if (gen != generation) return
        swipe.isRefreshing = false
        loading = false
        val cached = showCached(p)
        val msg = StringBuilder(if (offline) "网络好像断了，请检查网络后再试" else "暂时获取不到最新油价，请稍后下拉重试")
        if (cached != null) msg.append("\n当前显示的是 ").append(Formatter.fetchTime(cached.fetchedAt)).append(" 获取的数据")
        banner.text = msg
        banner.visibility = View.VISIBLE
    }

    private fun renderEmpty(p: Province) {
        title.text = "今日油价"
        fillPrices(null)
        heroSub.text = "正在获取最新油价…"
        heroWindow.text = Formatter.NA; heroCountdown.visibility = View.GONE; heroForecast.visibility = View.GONE
        lastAdjust.text = Formatter.NA; national.text = Formatter.NA
        nextWindow.text = Formatter.NA; forecast.text = Formatter.NA
        stallNote.visibility = View.GONE
        footer.text = "正在获取数据…"
    }

    private fun render(p: Province, info: OilInfo) {
        val today = Dates.todayChina()
        title.text = "今日油价"
        fillPrices(info)
        heroSub.text = "最近调价 " + Formatter.lastAdjust(info).substringBefore("（")
        heroWindow.text = Formatter.heroWindow(info)
        val cd = Formatter.countdown(info, today)
        heroCountdown.text = cd; heroCountdown.visibility = if (cd == null) View.GONE else View.VISIBLE
        val hf = Formatter.heroForecast(info)
        if (hf == null) heroForecast.visibility = View.GONE else {
            heroForecast.visibility = View.VISIBLE
            heroForecast.text = (if (hf.second > 0) "▲ " else if (hf.second < 0) "▼ " else "■ ") + hf.first
        }
        lastAdjust.text = Formatter.lastAdjust(info)
        national.text = Formatter.nationalAdjust(info) ?: Formatter.NA
        nextWindow.text = Formatter.nextWindow(info, today)
        forecast.text = Formatter.forecasts(info)
        footer.text = "数据更新于 ${Formatter.fetchTime(info.fetchedAt)}\n数据来源：${info.sources.joinToString("、")}\n" +
            "价格为各地发改委公布的最高零售限价，实际以加油站为准；调价预测仅供参考，以国家发改委公告为准。\n点击油价可查看历次调价走势。"
    }

    private fun fillPrices(info: OilInfo?) {
        priceRows.removeAllViews()
        val today = Dates.todayChina()
        val history = if (info != null) loadHistory(Provinces.byShortName(info.province) ?: current) else null
        val grades = listOf(
            Grade.P89 to info?.p89,
            Grade.P92 to info?.p92,
            Grade.P95 to info?.p95,
            Grade.P98 to info?.p98,
            Grade.P0 to info?.p0,
        )
        for ((grade, v) in grades) {
            val row = layoutInflater.inflate(R.layout.item_price, priceRows, false)
            row.findViewById<TextView>(R.id.label).text = grade.label
            row.setOnClickListener { startActivity(TrendActivity.intent(this, current, grade)) }
            val pv = row.findViewById<TextView>(R.id.value)
            if (v != null) { pv.text = Formatter.price(v); pv.setTextColor(col(R.color.textPrimary)); pv.textSize = 26f }
            else { pv.text = Formatter.NA; pv.setTextColor(col(R.color.textTertiary)); pv.textSize = 18f }
            val c = row.findViewById<TextView>(R.id.change)
            val delta = if (info != null && v != null) WindowChange.forGrade(history, grade, info, today) else null
            val ct = Formatter.change(delta?.change)
            if (ct != null && delta != null) {
                c.text = ct
                val kind = delta.kind
                val (tc, bg) = when (kind) {
                    PointKind.UP -> R.color.up to R.drawable.chip_up
                    PointKind.DOWN -> R.color.down to R.drawable.chip_down
                    else -> R.color.stall to R.drawable.chip_stall
                }
                c.setTextColor(col(tc))
                c.setBackgroundResource(bg)
                c.visibility = View.VISIBLE
            } else c.visibility = View.GONE
            priceRows.addView(row)
        }
        // 最近窗口搁浅时给一句说明，避免和“最近调价（真正变价日）”打架
        if (info != null) {
            val stall = WindowChange.latestStallWindow(history, info, today)
            if (stall != null) {
                val (_, m, d) = Dates.fromEpochDay(stall)
                stallNote.text = "最近一次调价窗口（${m}月${d}日）搁浅，价格未变"
                stallNote.visibility = View.VISIBLE
            } else stallNote.visibility = View.GONE
        } else stallNote.visibility = View.GONE
    }
}
