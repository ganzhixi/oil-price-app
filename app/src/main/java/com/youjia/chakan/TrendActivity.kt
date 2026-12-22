package com.youjia.chakan

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.youjia.chakan.data.Dates
import com.youjia.chakan.data.Grade
import com.youjia.chakan.data.HistoryRepository
import com.youjia.chakan.data.OilInfo
import com.youjia.chakan.data.PointKind
import com.youjia.chakan.data.Province
import com.youjia.chakan.data.ProvinceHistory
import com.youjia.chakan.data.Provinces
import com.youjia.chakan.data.Trend
import com.youjia.chakan.data.TrendPoint
import java.util.concurrent.Executors

class TrendActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PROVINCE = "province"
        const val EXTRA_GRADE = "grade"
        const val CACHE_PREFIX = "hist2_"
        fun intent(ctx: Context, p: Province, g: Grade): Intent =
            Intent(ctx, TrendActivity::class.java).putExtra(EXTRA_PROVINCE, p.shortName).putExtra(EXTRA_GRADE, g.key)
    }

    enum class Range(val label: String, val years: Int?) { Y1("近1年", 1), Y3("近3年", 3), ALL("全部", null) }

    private val prefs by lazy { getSharedPreferences("youjia", Context.MODE_PRIVATE) }
    private val repo = HistoryRepository()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var province: Province
    private lateinit var grade: Grade
    private var history: ProvinceHistory? = null
    private var allSeries: List<TrendPoint> = emptyList()
    private var predictedPoint: TrendPoint? = null
    private var predictedNote: String? = null
    var shown: List<TrendPoint> = emptyList()
        private set
    var range = Range.Y1
        private set

    private lateinit var banner: TextView
    private lateinit var content: View
    private lateinit var empty: TextView
    lateinit var chart: TrendChartView
        private set
    private lateinit var counts: TextView
    private lateinit var rangeBar: LinearLayout
    private lateinit var detail: LinearLayout
    private lateinit var detailKind: TextView
    private lateinit var detailPrice: TextView
    private lateinit var footer: TextView

    private fun col(id: Int) = ContextCompat.getColor(this, id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trend)
        SystemBars.setup(this, findViewById(R.id.scroll))
        province = Provinces.byShortName(intent.getStringExtra(EXTRA_PROVINCE)) ?: Provinces.ALL[0]
        grade = Grade.of(intent.getStringExtra(EXTRA_GRADE))
        val pname = if (province.fullName.length <= 4) province.fullName else province.shortName
        title = "$pname · ${grade.label} 价格走势"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        banner = findViewById(R.id.banner); content = findViewById(R.id.content); empty = findViewById(R.id.empty)
        chart = findViewById(R.id.chart); counts = findViewById(R.id.counts); rangeBar = findViewById(R.id.rangeBar)
        detail = findViewById(R.id.detail); detailKind = findViewById(R.id.detailKind); detailPrice = findViewById(R.id.detailPrice); footer = findViewById(R.id.footer)
        chart.onSelect = { showDetail(it) }

        if (grade == Grade.P98) {
            showEmpty("暂无 98 号历史数据\n\n98 号汽油不在国家发改委公布的最高零售限价范围内，目前没有可靠的免费历史数据来源。\n首页仍会显示 98 号的当前参考价。")
            return
        }
        history = prefs.getString(CACHE_PREFIX + province.shortName, null)?.let { ProvinceHistory.fromJson(it) }
        history?.let { render(it) } ?: showLoading()
        load()
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
    override fun onDestroy() { super.onDestroy(); io.shutdownNow() }

    private fun isOnline(): Boolean = try {
        @Suppress("DEPRECATION")
        (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.isConnected == true
    } catch (e: Exception) { true }

    private fun load() {
        if (!isOnline()) { onFailed(true); return }
        io.execute {
            val r = runCatching { repo.load(province) }
            main.post {
                if (isFinishing) return@post
                r.onSuccess { h ->
                    prefs.edit().putString(CACHE_PREFIX + province.shortName, h.toJson()).apply()
                    banner.visibility = View.GONE
                    history = h; render(h)
                }.onFailure { onFailed(!isOnline()) }
            }
        }
    }

    private fun onFailed(offline: Boolean) {
        val cached = history
        val msg = if (offline) "网络好像断了，请检查网络后再试" else "暂时获取不到历史油价，请稍后再试"
        if (cached == null) { showEmpty("$msg\n\n还没有保存过${province.fullName}的历史油价，联网后打开一次即可离线查看。"); return }
        banner.text = "$msg\n当前显示的是 ${Formatter.fetchTime(cached.fetchedAt)} 获取的数据"
        banner.visibility = View.VISIBLE
    }

    private fun showLoading() { content.visibility = View.GONE; empty.visibility = View.VISIBLE; empty.text = "正在加载历史油价…" }
    private fun showEmpty(text: String) { content.visibility = View.GONE; empty.visibility = View.VISIBLE; empty.text = text }

    private fun render(h: ProvinceHistory) {
        val today = Dates.todayChina()
        val tl = Trend.timeline(h, grade, today)
        allSeries = tl.points
        if (allSeries.size < 2) {
            showEmpty("暂无 ${grade.key} 号${if (grade == Grade.P0) "柴油" else "汽油"}历史数据\n\n${province.fullName}未公布该品种的价格。")
            return
        }
        // 下一窗口预计点：来自首页缓存的机构预测
        predictedPoint = null; predictedNote = null
        val info = prefs.getString("cache_${province.shortName}", null)?.let { OilInfo.fromJson(it) }
        val win = Dates.parse(info?.nextWindow) ?: tl.nextWindow
        val fs = info?.forecasts.orEmpty().filter { f -> Dates.parse(f.windowDate)?.let { it == win } ?: true }
        if (win != null && win >= today && fs.isNotEmpty()) {
            val moving = fs.filter { !it.stalled && it.perTon != null }
            val avg = if (moving.isEmpty()) null else Math.round(moving.map { it.perTon!! }.average()).toInt()
            predictedPoint = Trend.predicted(allSeries.last(), win, avg, moving.isEmpty(), grade)
            predictedNote = TrendText.forecastLines(fs)
        }
        content.visibility = View.VISIBLE; empty.visibility = View.GONE
        buildRangeBar()
        applyRange(range)
        val (y, m, d) = Dates.fromEpochDay(allSeries.first().day)
        val stalls = allSeries.count { it.synthesized }
        footer.text = "历史数据最早至 ${y}年${m}月${d}日，共 ${allSeries.size} 个调价节点（含 $stalls 个按“10个工作日”规则推算的搁浅窗口）\n" +
            "数据来源：东方财富（各省最高零售限价、全国调价幅度）" + (if (predictedPoint != null) "；预计点来自金联创/卓创资讯" else "") +
            "\n数据更新于 ${Formatter.fetchTime(h.fetchedAt)}"
    }

    private fun availableRanges(): List<Range> {
        val today = Dates.todayChina()
        val r = ArrayList<Range>(); var lastCount = -1
        for (x in Range.values()) {
            val c = Trend.range(allSeries, x.years, today).size
            if (c >= 2 && c != lastCount) { r.add(x); lastCount = c }
        }
        return r.ifEmpty { listOf(Range.ALL) }
    }

    private fun buildRangeBar() {
        rangeBar.removeAllViews()
        val ranges = availableRanges()
        if (range !in ranges) range = ranges.first()
        for (x in ranges) {
            val tv = TextView(this)
            tv.text = x.label; tv.textSize = 14f; tv.gravity = Gravity.CENTER
            tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            tv.tag = x
            tv.setOnClickListener { applyRange(x) }
            rangeBar.addView(tv)
        }
    }

    fun applyRange(r: Range) {
        range = r
        for (i in 0 until rangeBar.childCount) {
            val tv = rangeBar.getChildAt(i) as TextView
            val on = tv.tag == r
            tv.background = ContextCompat.getDrawable(this, if (on) R.drawable.chip_on else R.drawable.chip_off)
            tv.setTextColor(col(if (on) R.color.onInk else R.color.textSecondary))
            tv.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        val today = Dates.todayChina()
        val real = Trend.range(allSeries, r.years, today)
        shown = real + listOfNotNull(predictedPoint)
        Trend.stats(real)?.let { s ->
            tile(R.id.tileNow, "当前", s.current.price, Dates.fromEpochDay(s.current.day).let { "${it.second}.${it.third} 起" })
            tile(R.id.tileMax, "区间最高", s.max.price, TrendText.ymd(s.max.day).replace("年", ".").replace("月", ".").removeSuffix("日"))
            tile(R.id.tileMin, "区间最低", s.min.price, TrendText.ymd(s.min.day).replace("年", ".").replace("月", ".").removeSuffix("日"))
            val sb = SpannableStringBuilder()
            fun part(dot: String, text: String, c: Int) {
                if (sb.isNotEmpty()) sb.append("   ")
                val st = sb.length; sb.append(dot); sb.setSpan(ForegroundColorSpan(c), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append(Formatter.unbroken("\u00A0$text"))
            }
            part("●", "上调 ${s.ups}", col(R.color.up))
            part("●", "下调 ${s.downs}", col(R.color.down))
            part("○", "搁浅 ${s.stalls}", col(R.color.stall))
            if (s.flats > 0) part("●", "持平 ${s.flats}", col(R.color.chartLine))
            if (predictedPoint != null) part("○", "预计", col(R.color.predict))
            counts.text = sb
        }
        chart.setData(shown)
    }

    private fun tile(id: Int, label: String, v: Double, sub: String) {
        val t = findViewById<View>(id)
        t.findViewById<TextView>(R.id.sLabel).text = label
        t.findViewById<TextView>(R.id.sValue).text = TrendText.f2(v)
        t.findViewById<TextView>(R.id.sSub).text = sub
    }

    private fun row(label: String, value: CharSequence) {
        val v = layoutInflater.inflate(R.layout.item_detail, detail, false)
        val l = v.findViewById<TextView>(R.id.dLabel)
        l.text = label
        // 标签列宽随字体缩放：至少 92dp，并容纳最长标签（“全国调价幅度”），避免大字体下标签折行
        l.layoutParams.width = maxOf((92 * resources.displayMetrics.density).toInt(),
            (l.paint.measureText("全国调价幅度") + 12 * resources.displayMetrics.density).toInt())
        v.findViewById<TextView>(R.id.dValue).text = value
        detail.addView(v)
    }

    private fun colored(text: String, c: Int): CharSequence =
        SpannableStringBuilder(text).apply { setSpan(ForegroundColorSpan(c), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    private fun bigPrice(p: TrendPoint): CharSequence {
        val sb = SpannableStringBuilder(if (p.kind == PointKind.PREDICTED) "约 " else "")
        val start = sb.length
        sb.append(TrendText.f2(p.price))
        for (span in listOf(RelativeSizeSpan(2.6f), TypefaceSpan("sans-serif-condensed-medium"), ForegroundColorSpan(col(R.color.textPrimary))))
            sb.setSpan(span, start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb.append(" 元/升")
    }

    fun selectIndex(i: Int) { chart.setData(shown, i) }

    private fun showDetail(i: Int) {
        val p = shown.getOrNull(i) ?: return
        val today = Dates.todayChina()
        detail.removeAllViews()
        detailKind.text = TrendText.kindLabel(p)
        val (bg, fg) = when (p.kind) {
            PointKind.UP -> R.drawable.chip_up to R.color.up
            PointKind.DOWN -> R.drawable.chip_down to R.color.down
            PointKind.PREDICTED -> R.drawable.chip_predict to R.color.predict
            else -> R.drawable.chip_stall to R.color.stall
        }
        detailKind.setBackgroundResource(bg); detailKind.setTextColor(col(fg))

        detailPrice.text = bigPrice(p)
        if (p.kind == PointKind.PREDICTED) {
            row("调价窗口", "${TrendText.windowDate(p)}（${TrendText.countdown(p, today)}）")
            row("机构预测", predictedNote ?: Formatter.NA)
            val (ct, dir) = TrendText.change(p)
            row("预计变化", if (dir == 0) "持平" else colored(ct, col(if (dir > 0) R.color.up else R.color.down)))
            row("说明", "按机构预测的元/吨幅度折算，仅供参考，以国家发改委公告为准")
            return
        }
        row("调价日期", TrendText.adjustDate(p))
        val (ct, dir) = TrendText.change(p)
        row("较上次", if (dir == 0) ct else colored(ct, col(if (dir > 0) R.color.up else R.color.down)))
        row(if (p.kind == PointKind.STALLED) "本次窗口" else "全国调价幅度", TrendText.national(p))
        row("持续", TrendText.duration(p, today))
        p.note?.let { row("说明", it) }
    }
}
