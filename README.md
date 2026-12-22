# 油价查看 (com.youjia.chakan)

Native Kotlin Android app, minSdk 21 / targetSdk 35. versionCode 7 / versionName 1.6.

## 安装包

当前可直接安装的版本是 [`dist/youjia-chakan-v1.5.apk`](dist/youjia-chakan-v1.5.apk)（versionName 1.5 / versionCode 6）。把该 APK 传到手机后安装即可。

`dist/` 里还保留较早的安装包：[`dist/youjia-chakan-v1.4.apk`](dist/youjia-chakan-v1.4.apk)。

## Build
    export ANDROID_HOME=/opt/android-sdk
    ./gradlew testReleaseUnitTest                    # offline parser tests (fixtures)
    ./gradlew testReleaseUnitTest -DliveTests=true   # + live fetch of 北京/广东/新疆/西藏/海南/浙江
    ./gradlew assembleRelease                        # signed with keystore/youjia-release.jks
Output: app/build/outputs/apk/release/app-release.apk -> copy to dist/.
Next version: bump versionCode/versionName in app/build.gradle.kts; KEEP keystore/ (see keystore/README.txt).

## Data sources (free, no API key, domestic)
- 东方财富 datacenter-web.eastmoney.com  RPTA_WEB_YJ_JH (89/92/95/0, execution date, per-L change), RPTA_WEB_YJ_BD (national 元/吨)
- 汽车之家 www.autohome.com.cn/oil/{行政区划代码}.html  (__NEXT_DATA__ JSON; table fallback) — 98# and full fallback
- 金联创 oil.315i.com/chengpy.html and 卓创资讯 energy.sci99.com/product/refined_oil — 调价窗口 + 预计涨跌
- Fallback window: computed locally (every 10 workdays, holiday table for 2025–2026 in AdjustCalendar)

## v1.1 (versionCode 2)
- Tap a price row → TrendActivity: per-adjustment step chart (custom TrendChartView, no chart library),
  近1年/近3年/全部, drag to select a cycle; detail panel (调价/执行日期, 价格, 较上次, 全国幅度, 持续, 期间搁浅).
- History: 东方财富 RPTA_WEB_YJ_JH (per province, pageSize 500) + RPTA_WEB_YJ_BD (national, matched ±2 days); cached per province ("hist_<省>").
- Screenshots: ./gradlew testDebugUnitTest --tests '*ScreenshotTest*' -Dscreenshots=true  → screenshots/

## v1.2（versionCode 3）

- 走势图改为平滑曲线（单调三次插值），曲线下渐变填充；每个调价窗口都是一个点：红=上调，绿=下调，灰色空心=搁浅，虚线橙圈=下一窗口预计。
- 自 2013-03-27 起按“10个工作日”规则（内置 2009–2026 节假日/调休表）推算全部窗口，与东方财富全国调价日期逐一校验，2013–2026 无偏差；搁浅窗口价格沿用上次。
- 东方财富缺少的本省调价按全国调价幅度（元/吨）估算，以空心点标出；非窗口日调价（如增值税调整）保留为额外点。
- 界面改版：顶部卡片（省份、下次窗口、倒计时、预测），只保留一个刷新按钮 + 下拉刷新，支持深色模式。
- 新应用图标（自适应图标 + 单色主题图标）。
- 截图：screenshots/v1.2/

## v1.3（versionCode 4）

- 修复 Android 15 上顶部标题栏遮挡内容、状态栏区域透出页面内容的问题：targetSdk 35 在 Android 15 上强制 edge-to-edge，而旧版使用窗口自带的 ActionBar，未处理系统栏 insets。现改为布局内 Toolbar + enableEdgeToEdge + WindowInsets（状态栏/刘海作为标题栏上内边距，导航栏/手势条作为滚动内容下内边距），Android 5–15 行为一致；状态栏图标在浅色/深色模式下均为白色（标题栏为深色）。
- 小屏/大字体：走势图横轴日期标签按宽度自动减少、避免重叠；详情标签列宽随字体缩放；首页“下次调价窗口”大字自动缩小不折行。
- 新增 InsetsScreenshotTest（SDK 35 / 30、360dp + 1.3 倍字体）布局断言与截图：screenshots/v1.3/

## v1.4（versionCode 5）

- 修复首页油价角标：在最近一次调价窗口搁浅时，不再显示上一次真正变价的 ↑/↓，改为灰色「持平」。角标与走势图共用同一套 10 个工作日窗口合成（Trend.timeline）；无历史缓存时用 AdjustCalendar.skippedWindows 兜底。
- 「最近调价」仍显示最近一次真正变价日；价格列表下增加一句说明「最近一次调价窗口（x月x日）搁浅，价格未变」。
- 截图：screenshots/v1.4/

## v1.5（versionCode 6）

- 整体 UI 按「清爽干净 / 接近 Grok 移动端」重做：浅色近白底（#F7F7F8）+ 白卡片细边框；深色真黑/炭灰（#0A0A0A）；去掉大块青绿英雄卡与厚重标题栏。
- 顶栏极简（标题 + 刷新），强调色改用克制琥珀/墨色；价格行字阶清晰，持平/涨跌为软色胶囊，右侧仅保留安静 ›。
- 顶部摘要改为安静卡片（省份选择 + 下次窗口/倒计时/预测同块）；走势页用轻量分段芯片 + 更细曲线与柔和网格。
- 状态栏/手势条 insets（v1.3）与底部留白保留；图标微调为炭灰底 + 白水滴 + 琥珀走势线。
- 数据逻辑未改（窗口合成、持平角标、数据源同 v1.4）。
- 截图：screenshots/v1.5/

## v1.6（versionCode 7）

- 首页重做：常用油号的价格放到最大，下方五个油号可切换并记住选择；去掉重复的「持平」角标和「调价信息」，改为最近四次调价记录。
- 首页走势图（HomeChartView）：默认把今天放在正中，左右拖动查看历史或预计价格，松手吸附到最近的调价点；离开界面（onStop）、切换省份或油号后回到今天。点按打开走势页。
- 下次调价卡片：按涨（红）/跌（绿）/搁浅（灰）着色，显示 10 个工作日进度、每升涨跌和加满 50 升的差额；只采用针对下一个窗口的机构预测。
- 省份选择改为按地区分组的底部弹层。
- 走势页保留原有结构，统一配色与字阶，次要文字对比度提高到 4.5:1 以上。
- 交互测试：HomeScreenTest；截图：screenshots/v1.6/
- 安装包需用离线保存的签名密钥打包后放入 dist/，目前 dist/ 中最新为 v1.5。
