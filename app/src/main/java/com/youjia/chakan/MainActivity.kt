package com.youjia.chakan

import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.youjia.chakan.data.AdjustCalendar
import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.Grade
import com.youjia.chakan.data.HistoryRepository
import com.youjia.chakan.data.OilInfo
import com.youjia.chakan.data.OilRepository
import com.youjia.chakan.data.PointKind
import com.youjia.chakan.data.Province
import com.youjia.chakan.data.ProvinceHistory
import com.youjia.chakan.data.Provinces
import com.youjia.chakan.data.Trend
import com.youjia.chakan.data.WindowChange
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("youjia", Context.MODE_PRIVATE) }
    private val repo = OilRepository()
    private val histRepo = HistoryRepository()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0

    private lateinit var current: Province
    private var grade = Grade.P92
    /** 走势图当前显示的省份和油号；相同则刷新数据时保留用户拖动到的位置。 */
    private var chartKey: String? = null
    private var picker: AppCompatDialog? = null

    private lateinit var provinceView: TextView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var banner: TextView
    private lateinit var title: TextView
    private lateinit var updated: TextView
    private lateinit var price: TextView
    private lateinit var unit: View
    private lateinit var chartArea: View
    lateinit var chart: HomeChartView
        private set
    private lateinit var chartAction: TextView
    private lateinit var chartEmpty: TextView
    private lateinit var grades: LinearLayout
    private lateinit var windowCard: View
    private lateinit var ticks: LinearLayout
    private lateinit var recentArea: View
    private lateinit var recentRows: LinearLayout
    private lateinit var openTrend: View
    private lateinit var footer: TextView

    private fun col(id: Int) = ContextCompat.getColor(this, id)
    private fun text(id: Int): TextView = findViewById(id)
    private fun TextView.show(value: CharSequence?) { text = value; visibility = if (value == null) View.GONE else View.VISIBLE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        SystemBars.setup(this, findViewById(R.id.scroll))
        supportActionBar?.setDisplayShowTitleEnabled(false)
        provinceView = findViewById(R.id.province); swipe = findViewById(R.id.swipe)
        banner = findViewById(R.id.banner); title = findViewById(R.id.title); updated = findViewById(R.id.updated)
        price = findViewById(R.id.price); unit = findViewById(R.id.unit)
        chartArea = findViewById(R.id.chartArea); chart = findViewById(R.id.homeChart)
        chartAction = findViewById(R.id.chartAction); chartEmpty = findViewById(R.id.chartEmpty)
        grades = findViewById(R.id.grades); windowCard = findViewById(R.id.windowCard); ticks = findViewById(R.id.ticks)
        recentArea = findViewById(R.id.recentArea); recentRows = findViewById(R.id.recentRows)
        openTrend = findViewById(R.id.openTrend); footer = findViewById(R.id.footer)

        current = Provinces.byShortName(prefs.getString("province", null)) ?: Provinces.byShortName("北京")!!
        grade = Grade.of(prefs.getString("grade", null))

        provinceView.setOnClickListener {
            if (picker?.isShowing != true) picker = ProvincePicker.show(this, current, ::selectProvince)
        }
        chart.setOnClickListener { openTrend() }
        openTrend.setOnClickListener { openTrend() }
        chart.onPositionChanged = { atLatest ->
            chartAction.text = if (atLatest) "左右拖动" else "回到今天"
            chartAction.setTextColor(col(if (atLatest) R.color.textSecondary else R.color.textPrimary))
            chartAction.isClickable = !atLatest
        }
        chartAction.setOnClickListener { chart.animateToLatest() }
        buildTicks()

        swipe.setColorSchemeColors(col(R.color.textPrimary), col(R.color.predict))
        swipe.setProgressBackgroundColorSchemeColor(col(R.color.surfaceVariant))
        swipe.setOnRefreshListener { refresh() }
        swipe.setOnChildScrollUpCallback { _, child -> chart.isDragging || child?.canScrollVertically(-1) == true }

        showCached(current)
        refresh()
    }

    override fun onStop() {
        super.onStop()
        chart.reset()
    }

    override fun onDestroy() {
        super.onDestroy()
        picker?.dismiss()
        io.shutdownNow(); repo.shutdown()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_refresh) { refresh(); return true }
        return super.onOptionsItemSelected(item)
    }

    private fun openTrend() = startActivity(TrendActivity.intent(this, current, grade))

    private fun selectProvince(p: Province) {
        current = p
        prefs.edit().putString("province", p.shortName).apply()
        banner.visibility = View.GONE
        showCached(p)
        refresh()
    }

    private fun selectGrade(g: Grade) {
        if (g == grade) return
        grade = g
        prefs.edit().putString("grade", g.key).apply()
        showCached(current)
    }

    private fun cacheKey(p: Province) = "cache_${p.shortName}"
    /** 与 TrendActivity 共用的历史缓存键，保证首页与走势页同一套窗口合成。 */
    private fun histKey(p: Province) = TrendActivity.CACHE_PREFIX + p.shortName
    private fun loadHistory(p: Province): ProvinceHistory? =
        prefs.getString(histKey(p), null)?.let { ProvinceHistory.fromJson(it) }

    private fun showCached(p: Province): OilInfo? {
        val info = prefs.getString(cacheKey(p), null)?.let { OilInfo.fromJson(it) }
        provinceView.text = p.fullName
        provinceView.contentDescription = "${p.fullName}，点按切换省份"
        if (info != null) render(info) else renderEmpty()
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
        if (!isOnline()) {
            onFailed(p, gen, offline = true)
            return
        }
        io.execute {
            val result = runCatching { repo.load(p) }
            val hist = runCatching { histRepo.load(p) }.getOrNull()
            main.post {
                if (gen != generation || isFinishing) return@post
                if (hist != null) prefs.edit().putString(histKey(p), hist.toJson()).apply()
                result.onSuccess { info ->
                    prefs.edit().putString(cacheKey(p), info.toJson()).apply()
                    banner.visibility = View.GONE
                    render(info)
                    swipe.isRefreshing = false
                }.onFailure { onFailed(p, gen, offline = !isOnline()) }
            }
        }
    }

    private fun onFailed(p: Province, gen: Int, offline: Boolean) {
        if (gen != generation) return
        swipe.isRefreshing = false
        val cached = showCached(p)
        val reason = if (offline) "没有网络。" else "暂时获取不到最新油价。"
        banner.text = if (cached == null) "${reason}请稍后下拉刷新。"
        else "${reason}下面是 ${Formatter.fetchTime(cached.fetchedAt)} 的油价，${if (offline) "联网后" else "稍后可"}下拉刷新。"
        banner.visibility = View.VISIBLE
        if (cached == null) updated.text = ""
    }

    private fun renderEmpty() {
        title.text = grade.label
        updated.text = "正在获取油价"
        price.text = "--"; unit.visibility = View.GONE
        renderGrades(null)
        for (v in listOf(chartArea, chartEmpty, windowCard, recentArea)) v.visibility = View.GONE
        footer.text = ""
    }

    private fun render(info: OilInfo) {
        val today = Dates.todayChina()
        val history = loadHistory(current)
        val value = info.price(grade)
        val forecast = Formatter.forecastSummary(info, grade)
        title.text = grade.label
        updated.text = "${Formatter.fetchTime(info.fetchedAt)} 更新"
        price.text = Formatter.price(value); unit.visibility = if (value == null) View.GONE else View.VISIBLE
        renderGrades(info)
        renderChart(info, history, forecast, today)
        renderWindow(info, forecast, value, today)
        renderRecent(info, history, today)
        footer.text = "价格为最高零售限价，实际以加油站为准。预测仅供参考。\n来源：${info.sources.joinToString("、")}"
    }

    private fun renderGrades(info: OilInfo?) {
        grades.removeAllViews()
        for (g in listOf(Grade.P89, Grade.P92, Grade.P95, Grade.P98, Grade.P0)) {
            val on = g == grade
            val v = layoutInflater.inflate(R.layout.item_grade, grades, false)
            val label = v.findViewById<TextView>(R.id.gLabel); val value = v.findViewById<TextView>(R.id.gPrice)
            label.text = "${g.key}号"
            value.text = if (info == null) "--" else Formatter.price(info.price(g))
            label.setTextColor(col(if (on) R.color.onInk else R.color.textSecondary))
            value.setTextColor(col(if (on) R.color.onInk else R.color.textPrimary))
            if (on) v.setBackgroundResource(R.drawable.chip_on)
            v.isSelected = on
            v.contentDescription = "${g.label} ${value.text}"
            v.setOnClickListener { selectGrade(g) }
            grades.addView(v)
        }
    }

    private fun renderChart(info: OilInfo, history: ProvinceHistory?, forecast: Formatter.ForecastSummary?, today: Long) {
        val points = history?.let { Trend.timeline(it, grade, today).points }.orEmpty()
        val ready = points.size >= 2
        chartArea.visibility = if (ready) View.VISIBLE else View.GONE
        chartEmpty.show(when {
            ready -> null
            grade == Grade.P98 -> "98 号没有公开的历史价格，暂时无法显示走势。"
            history == null -> "走势数据还没有获取到，联网刷新后显示。"
            else -> "${current.fullName}没有${grade.label}的历史价格。"
        })
        if (!ready) { chartKey = null; return }
        val window = Dates.parse(info.nextWindow)?.takeIf { it >= today }
        val predicted = if (window != null && forecast != null)
            Trend.predicted(points.last(), window, forecast.perTon, forecast.dir == 0, grade) else null
        // 预计价格会一直执行到再下一个窗口
        val until = window?.let { AdjustCalendar.addWorkdays(it, 10) + 1 } ?: today
        val key = "${current.shortName}/${grade.key}"
        chart.setData(points, predicted, until, today, keepPosition = key == chartKey)
        chartKey = key
    }

    private fun buildTicks() {
        val gap = (4 * resources.displayMetrics.density).toInt()
        for (i in 0 until 10) ticks.addView(View(this).apply { setBackgroundResource(R.drawable.tick) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = gap })
    }

    private fun renderWindow(info: OilInfo, forecast: Formatter.ForecastSummary?, value: Double?, today: Long) {
        val window = Dates.parse(info.nextWindow)
        windowCard.visibility = if (window == null) View.GONE else View.VISIBLE
        if (window == null) return
        val passed = window < today
        val shown = forecast.takeIf { !passed }
        windowCard.setBackgroundResource(when (shown?.dir) {
            1 -> R.drawable.window_up; -1 -> R.drawable.window_down; else -> R.drawable.window_neutral
        })
        text(R.id.windowDate).text = "${Formatter.md(window)} 24时" +
            (if (passed) "调价窗口已过" else if (info.nextWindowEstimated) "调价（推算）" else "调价")
        text(R.id.windowCountdown).show(Formatter.countdown(info, today))

        val workday = AdjustCalendar.cycleWorkday(window, today)
        ticks.visibility = if (workday == null) View.GONE else View.VISIBLE
        for (i in 0 until ticks.childCount) ticks.getChildAt(i).alpha = if (i < (workday ?: 0)) 0.85f else 0.16f
        text(R.id.windowWorkday).show(workday?.let { "每 10 个工作日调价一次，已到第 $it 个" })

        text(R.id.forecastTitle).apply {
            show(if (passed) null else shown?.let { Formatter.forecastTitle(it) } ?: "暂无机构预测")
            setTextColor(col(when (shown?.dir) { 1 -> R.color.up; -1 -> R.color.down; else -> R.color.textPrimary }))
        }
        text(R.id.forecastEffect).show(if (passed) "刷新后显示下一次调价时间和预测。" else shown?.let { Formatter.forecastEffect(it, grade, value) })
        text(R.id.forecastAgencies).show(shown?.forecasts?.joinToString("      ") { Formatter.unbroken(Formatter.agencyForecast(it)) })
    }

    private class Recent(val windowDay: Long, val national: String, val change: Double?, val price: Double?)

    private fun renderRecent(info: OilInfo, history: ProvinceHistory?, today: Long) {
        // 98 号没有历史价格，借用 92 号的窗口日期和全国幅度，不显示涨跌和价格
        val source = if (grade == Grade.P98) Grade.P92 else grade
        val points = history?.let { Trend.timeline(it, source, today).points }.orEmpty()
        val rows = if (points.isNotEmpty()) points.takeLast(4).reversed().map { p ->
            val national = when {
                p.kind == PointKind.STALLED -> "搁浅，价格未变"
                else -> nationalText(if (grade == Grade.P0) p.nationalDiesel else p.nationalGasoline)
            }
            if (grade == Grade.P98) Recent(p.day - 1, national, null, null)
            else Recent(p.day - 1, national, p.change.takeIf { p.kind != PointKind.STALLED }, p.price)
        } else listOfNotNull(
            WindowChange.latestStallWindow(null, info, today)?.let { Recent(it, "搁浅，价格未变", null, info.price(grade)) },
            Dates.parse(info.effectiveDate)?.let {
                val national = if (grade == Grade.P0) info.nationalDieselPerTon else info.nationalGasolinePerTon
                Recent(it - 1, nationalText(national), if (grade == Grade.P92) info.chg92 else if (grade == Grade.P0) info.chg0 else null, info.price(grade))
            },
        )
        recentArea.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        openTrend.visibility = if (grade == Grade.P98) View.GONE else View.VISIBLE
        recentRows.removeAllViews()
        for (r in rows) {
            val v = layoutInflater.inflate(R.layout.item_recent, recentRows, false)
            v.findViewById<TextView>(R.id.rDate).text = Formatter.md(r.windowDay)
            v.findViewById<TextView>(R.id.rNational).text = r.national
            v.findViewById<TextView>(R.id.rChange).apply {
                show(Formatter.change(r.change))
                setTextColor(col(when { r.change == null -> R.color.stall; r.change > 0.0001 -> R.color.up; r.change < -0.0001 -> R.color.down; else -> R.color.stall }))
            }
            v.findViewById<TextView>(R.id.rPrice).show(r.price?.let { Formatter.price(it) })
            recentRows.addView(v)
        }
    }

    private fun nationalText(perTon: Int?): String =
        if (perTon == null) "" else "${if (grade == Grade.P0) "柴油" else "汽油"} ${Formatter.unbroken("${Formatter.perTon(perTon)} 元/吨")}"
}
