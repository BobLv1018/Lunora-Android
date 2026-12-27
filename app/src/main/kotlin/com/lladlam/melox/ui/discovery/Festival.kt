package com.lladlam.melox.ui.discovery

import java.time.LocalDate

internal enum class FestivalStyle { Winter, Fireworks, Lantern, Petals, Stars }

internal data class Festival(val emoji: String, val wish: String, val style: FestivalStyle) {
    val title get() = "$emoji $wish"
}

// First day of the lunar year, MMDD, from the Hong Kong Observatory annual
// Gregorian-Lunar conversion calendars (2024..2036). Older ICU versions can
// disagree by one day on a new moon near midnight, notably February 2027.
// https://www.hko.gov.hk/en/gts/time/conversion.htm
private val springStarts = intArrayOf(210, 129, 217, 206, 126, 213, 203, 123, 211, 131, 219, 208, 128)

// The device selects the civil day. Convert its noon in China, so travelling
// across a time zone never moves a lunar festival to the previous day.
internal fun festivalOn(day: LocalDate): Festival? {
    springStarts.getOrNull(day.year - 2024)?.let { start ->
        val offset = (day.toEpochDay() - LocalDate.of(day.year, start / 100, start % 100).toEpochDay()).toInt()
        if (offset in -2..16) return festivalForDates(day, 101 + offset, offset == -1)
    }
    val lunar = android.icu.util.ChineseCalendar(android.icu.util.TimeZone.getTimeZone("Asia/Shanghai"))
    lunar.timeInMillis = day.toEpochDay() * 86_400_000L + 4 * 3_600_000L
    fun key(): Int = if (lunar.get(android.icu.util.Calendar.IS_LEAP_MONTH) != 0) 0
        else (lunar.get(android.icu.util.Calendar.MONTH) + 1) * 100 + lunar.get(android.icu.util.Calendar.DAY_OF_MONTH)
    val today = key()
    lunar.add(android.icu.util.Calendar.DAY_OF_MONTH, 1)
    val eve = key() == 101
    return festivalForDates(day, today, eve)
}

internal fun festivalForDates(day: LocalDate, lunar: Int, eve: Boolean): Festival? {
    val lights = FestivalStyle.Lantern
    val fireworks = FestivalStyle.Fireworks
    val petals = FestivalStyle.Petals
    val stars = FestivalStyle.Stars
    if (eve) return Festival("🧨", "除夕安康，阖家团圆", fireworks)
    when (lunar) {
        101 -> return Festival("🧧", "春节快乐，万事胜意", lights)
        102, 103, 104, 105, 106, 107 -> return Festival("🏮", "新春好，喜乐常在", lights)
        115 -> return Festival("🏮", "元宵快乐，灯火可亲", lights)
        505 -> return Festival("🐉", "端午安康", petals)
        707 -> return Festival("💫", "七夕快乐", stars)
        815 -> return Festival("🥮", "中秋快乐，月圆人安", stars)
        909 -> return Festival("🌼", "重阳安康", petals)
        1208 -> return Festival("🥣", "腊八好，岁暮温暖", lights)
        1223, 1224 -> return Festival("🧧", "小年快乐", lights)
    }
    return when (day.monthValue * 100 + day.dayOfMonth) {
        101 -> Festival("🎉", "元旦快乐，新年好", fireworks)
        214 -> Festival("💗", "情人节快乐", petals)
        308 -> Festival("🌷", "妇女节快乐", petals)
        312 -> Festival("🌱", "植树节快乐", petals)
        501 -> Festival("🌻", "劳动节快乐", petals)
        504 -> Festival("✨", "青年节快乐", stars)
        601 -> Festival("🎈", "儿童节快乐", fireworks)
        621 -> Festival("🎵", "世界音乐日快乐", stars)
        910 -> Festival("💐", "教师节快乐", petals)
        1001 -> Festival("🇨🇳", "国庆快乐", fireworks)
        1031 -> Festival("🎃", "万圣夜快乐", stars)
        1224 -> Festival("🎄", "平安夜，愿你岁岁平安", FestivalStyle.Winter)
        1225 -> Festival("🎁", "圣诞快乐", FestivalStyle.Winter)
        1231 -> Festival("🎆", "跨年夜快乐", fireworks)
        else -> when {
            day.dayOfWeek != java.time.DayOfWeek.SUNDAY -> null
            day.monthValue == 5 && day.dayOfMonth in 8..14 -> Festival("💐", "母亲节快乐", petals)
            day.monthValue == 6 && day.dayOfMonth in 15..21 -> Festival("🌻", "父亲节快乐", petals)
            else -> null
        }
    }
}
