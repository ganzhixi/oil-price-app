package com.youjia.chakan.data

/** 31 个大陆省级行政区。shortName 与东方财富 CITYNAME 一致，code 为国家行政区划代码（汽车之家使用）。 */
data class Province(val shortName: String, val fullName: String, val code: Int)

object Provinces {
    val ALL: List<Province> = listOf(
        Province("北京", "北京市", 110000),
        Province("天津", "天津市", 120000),
        Province("河北", "河北省", 130000),
        Province("山西", "山西省", 140000),
        Province("内蒙古", "内蒙古自治区", 150000),
        Province("辽宁", "辽宁省", 210000),
        Province("吉林", "吉林省", 220000),
        Province("黑龙江", "黑龙江省", 230000),
        Province("上海", "上海市", 310000),
        Province("江苏", "江苏省", 320000),
        Province("浙江", "浙江省", 330000),
        Province("安徽", "安徽省", 340000),
        Province("福建", "福建省", 350000),
        Province("江西", "江西省", 360000),
        Province("山东", "山东省", 370000),
        Province("河南", "河南省", 410000),
        Province("湖北", "湖北省", 420000),
        Province("湖南", "湖南省", 430000),
        Province("广东", "广东省", 440000),
        Province("广西", "广西壮族自治区", 450000),
        Province("海南", "海南省", 460000),
        Province("重庆", "重庆市", 500000),
        Province("四川", "四川省", 510000),
        Province("贵州", "贵州省", 520000),
        Province("云南", "云南省", 530000),
        Province("西藏", "西藏自治区", 540000),
        Province("陕西", "陕西省", 610000),
        Province("甘肃", "甘肃省", 620000),
        Province("青海", "青海省", 630000),
        Province("宁夏", "宁夏回族自治区", 640000),
        Province("新疆", "新疆维吾尔自治区", 650000),
    )

    fun byShortName(name: String?): Province? = ALL.firstOrNull { it.shortName == name }
}
