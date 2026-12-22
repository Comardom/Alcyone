package com.comardom.alcyone.data

import com.nlf.calendar.Solar
import kotlin.math.abs

private val months = listOf("", "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "腊")
private val festivals = mapOf(
    101 to "春节", 115 to "元宵节", 202 to "龙抬头", 303 to "上巳节",
    505 to "端午节", 707 to "七夕", 715 to "中元节", 815 to "中秋节",
    909 to "重阳节", 1001 to "寒衣节", 1015 to "下元节", 1208 to "腊八节",
)
private val labels = LinkedHashMap<Int, String>(512, .75f, true)

@Synchronized
internal fun lunarLabel(date: Int): String = labels.getOrPut(date) {
    if (labels.size >= 512) labels.remove(labels.keys.first())
    val lunar = Solar.fromYmd(date / 10000, date / 100 % 100, date % 100).lunar
    val festival = festivals[lunar.month * 100 + lunar.day]
    when {
        lunar.jieQi.isNotEmpty() -> lunar.jieQi
        festival != null -> festival
        lunar.month == 12 && "除夕" in lunar.festivals -> "除夕"
        lunar.day == 1 -> (if (lunar.month < 0) "闰" else "") + months[abs(lunar.month)] + "月"
        else -> lunar.dayInChinese
    }
}
