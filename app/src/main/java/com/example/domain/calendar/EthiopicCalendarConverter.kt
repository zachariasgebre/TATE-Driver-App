package com.example.domain.calendar

import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class EthiopicDate(
    val year: Int,
    val month: Int, // 1..13 (13 = Pagume)
    val day: Int,   // 1..30 (or 1..5/6 in Pagume)
)

data class GregorianDate(
    val year: Int,
    val month: Int, // 1..12
    val day: Int,   // 1..31
)

object EthiopicCalendarConverter {

    private const val ETHIOPIAN_EPOCH_JDN = 1723856

    private val ethiopicMonthsAmharic = listOf(
        "መስከረም", "ጥቅምት", "ኅዳር", "ታኅሣሥ", "ጥር", "የካቲት",
        "መጋቢት", "ሚያዝያ", "ግንቦት", "ሰኔ", "ሐምሌ", "ነሐሴ", "ጳጉሜ",
    )

    private val ethiopicMonthsEnglish = listOf(
        "Meskerem", "Tikimt", "Hidar", "Tahsas", "Tir", "Yekatit",
        "Megabit", "Miazia", "Ginbot", "Sene", "Hamle", "Nehase", "Pagume",
    )

    private val gregorianMonthsAmharic = listOf(
        "ጃንዋሪ", "ፌብሩዋሪ", "ማርች", "ኤፕሪል", "ሜይ", "ጁን",
        "ጁላይ", "ኦገስት", "ሴፕቴምበር", "ኦክቶበር", "ኖቬምበር", "ዲሴምበር",
    )

    private val gregorianMonthsEnglish = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    fun gregorianToJdn(year: Int, month: Int, day: Int): Int {
        val a = (14 - month) / 12
        val y = year + 4800 - a
        val m = month + 12 * a - 3
        return day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    }

    fun jdnToGregorian(jdn: Int): GregorianDate {
        val a = jdn + 32044
        val b = (4 * a + 3) / 146097
        val c = a - (146097 * b) / 4
        val d = (4 * c + 3) / 1461
        val e = c - (1461 * d) / 4
        val m = (5 * e + 2) / 153
        val day = e - (153 * m + 2) / 5 + 1
        val month = m + 3 - 12 * (m / 10)
        val year = 100 * b + d - 4800 + (m / 10)
        return GregorianDate(year, month, day)
    }

    fun ethiopicToJdn(ethYear: Int, ethMonth: Int, ethDay: Int): Int {
        return ETHIOPIAN_EPOCH_JDN + 365 * ethYear + ethYear / 4 + 30 * ethMonth + ethDay - 31
    }

    fun jdnToEthiopic(jdn: Int): EthiopicDate {
        val d = jdn - ETHIOPIAN_EPOCH_JDN
        val r = d % 1461
        val n = (r % 365) + 365 * (r / 1460)
        val year = 4 * (d / 1461) + (r / 365) - (r / 1460)
        val month = (n / 30) + 1
        val day = (n % 30) + 1
        return EthiopicDate(year, month, day)
    }

    fun gregorianToEthiopic(year: Int, month: Int, day: Int): EthiopicDate {
        return jdnToEthiopic(gregorianToJdn(year, month, day))
    }

    fun ethiopicToGregorian(ethYear: Int, ethMonth: Int, ethDay: Int): GregorianDate {
        return jdnToGregorian(ethiopicToJdn(ethYear, ethMonth, ethDay))
    }

    val ETHIOPIA_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Africa/Addis_Ababa")

    fun dayKeyFromTimestamp(
        timestampMillis: Long,
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMillis }
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    fun startOfDayMillis(
        dayKey: String,
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): Long {
        val g = parseDayKey(dayKey) ?: return 0L
        return Calendar.getInstance(timeZone).apply {
            set(Calendar.YEAR, g.year)
            set(Calendar.MONTH, g.month - 1)
            set(Calendar.DAY_OF_MONTH, g.day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun endOfDayInclusiveMillis(
        dayKey: String,
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): Long {
        val g = parseDayKey(dayKey) ?: return 0L
        return Calendar.getInstance(timeZone).apply {
            set(Calendar.YEAR, g.year)
            set(Calendar.MONTH, g.month - 1)
            set(Calendar.DAY_OF_MONTH, g.day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis - 1L
    }

    fun nextEthiopiaMidnightMillis(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): Long {
        return Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis
    }

    fun parseDayKey(dayKey: String): GregorianDate? {
        val parts = dayKey.split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        return GregorianDate(y, m, d)
    }

    /**
     * Returns (weekStartDayKey, weekEndDayKey) for the Monday–Sunday week containing [dayKey]
     * in Ethiopia local time.
     */
    fun weekBoundsForDayKey(
        dayKey: String,
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): Pair<String, String> {
        val g = parseDayKey(dayKey) ?: return dayKey to dayKey
        val cal = Calendar.getInstance(timeZone).apply {
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.YEAR, g.year)
            set(Calendar.MONTH, g.month - 1)
            set(Calendar.DAY_OF_MONTH, g.day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val diffFromMonday = when (dayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
        cal.add(Calendar.DAY_OF_MONTH, -diffFromMonday)
        val startKey = dayKeyFromTimestamp(cal.timeInMillis, timeZone)
        cal.add(Calendar.DAY_OF_MONTH, 6)
        val endKey = dayKeyFromTimestamp(cal.timeInMillis, timeZone)
        return startKey to endKey
    }

    fun formatWeekLabel(
        startDayKey: String,
        endDayKey: String,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
    ): String {
        val startFormatted = formatDayKeyShort(startDayKey, calendarSystem, language)
        val endFormatted = formatDayKey(endDayKey, calendarSystem, language)
        return "$startFormatted – $endFormatted"
    }

    fun monthSortKeyAndLabel(
        dayKey: String,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
    ): Pair<String, String> {
        val g = parseDayKey(dayKey) ?: return dayKey to dayKey
        return when (calendarSystem) {
            CalendarSystem.ETHIOPIAN -> {
                val e = gregorianToEthiopic(g.year, g.month, g.day)
                val key = String.format(Locale.US, "%04d-%02d", e.year, e.month)
                val monthName = if (language == AppLanguage.AMHARIC) {
                    ethiopicMonthsAmharic[e.month - 1]
                } else {
                    ethiopicMonthsEnglish[e.month - 1]
                }
                val suffix = if (language == AppLanguage.AMHARIC) "ዓ.ም" else "EC"
                key to "$monthName ${e.year} $suffix"
            }
            CalendarSystem.GREGORIAN -> {
                val key = String.format(Locale.US, "%04d-%02d", g.year, g.month)
                val monthName = if (language == AppLanguage.AMHARIC) {
                    gregorianMonthsAmharic[g.month - 1]
                } else {
                    gregorianMonthsEnglish[g.month - 1]
                }
                key to "$monthName ${g.year}"
            }
        }
    }

    fun yearSortKeyAndLabel(
        dayKey: String,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
    ): Pair<String, String> {
        val g = parseDayKey(dayKey) ?: return dayKey to dayKey
        return when (calendarSystem) {
            CalendarSystem.ETHIOPIAN -> {
                val e = gregorianToEthiopic(g.year, g.month, g.day)
                val key = String.format(Locale.US, "%04d", e.year)
                val suffix = if (language == AppLanguage.AMHARIC) "ዓ.ም" else "EC"
                key to "${e.year} $suffix"
            }
            CalendarSystem.GREGORIAN -> {
                val key = String.format(Locale.US, "%04d", g.year)
                key to "${g.year}"
            }
        }
    }

    fun formatDayKeyShort(
        dayKey: String,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
    ): String {
        val g = parseDayKey(dayKey) ?: return dayKey
        return when (calendarSystem) {
            CalendarSystem.ETHIOPIAN -> {
                val e = gregorianToEthiopic(g.year, g.month, g.day)
                val monthName = if (language == AppLanguage.AMHARIC) {
                    ethiopicMonthsAmharic[e.month - 1]
                } else {
                    ethiopicMonthsEnglish[e.month - 1]
                }
                "$monthName ${e.day}"
            }
            CalendarSystem.GREGORIAN -> {
                val monthName = if (language == AppLanguage.AMHARIC) {
                    gregorianMonthsAmharic[g.month - 1]
                } else {
                    gregorianMonthsEnglish[g.month - 1]
                }
                "$monthName ${g.day}"
            }
        }
    }

    fun formatDayKey(
        dayKey: String,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
    ): String {
        val g = parseDayKey(dayKey) ?: return dayKey
        return when (calendarSystem) {
            CalendarSystem.ETHIOPIAN -> {
                val e = gregorianToEthiopic(g.year, g.month, g.day)
                val monthName = if (language == AppLanguage.AMHARIC) {
                    ethiopicMonthsAmharic[e.month - 1]
                } else {
                    ethiopicMonthsEnglish[e.month - 1]
                }
                val suffix = if (language == AppLanguage.AMHARIC) "ዓ.ም" else "EC"
                "$monthName ${e.day}, ${e.year} $suffix"
            }
            CalendarSystem.GREGORIAN -> {
                val monthName = if (language == AppLanguage.AMHARIC) {
                    gregorianMonthsAmharic[g.month - 1]
                } else {
                    gregorianMonthsEnglish[g.month - 1]
                }
                "$monthName ${g.day}, ${g.year}"
            }
        }
    }

    fun formatDateTime(
        timestampMillis: Long,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): String {
        val dayKey = dayKeyFromTimestamp(timestampMillis, timeZone)
        val datePart = formatDayKey(dayKey, calendarSystem, language)
        val timePart = formatTime(timestampMillis, language, timeZone)
        return "$datePart • $timePart"
    }

    fun formatTime(
        timestampMillis: Long,
        language: AppLanguage,
        timeZone: TimeZone = ETHIOPIA_TIME_ZONE,
    ): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMillis }
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val amPm = if (hour24 < 12) {
            if (language == AppLanguage.AMHARIC) "ጠዋት" else "AM"
        } else {
            if (language == AppLanguage.AMHARIC) "ከሰዓት" else "PM"
        }
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return String.format(Locale.US, "%d:%02d %s", hour12, minute, amPm)
    }

    fun formatEtb(amount: Double): String {
        val rounded = kotlin.math.round(amount * 100.0) / 100.0
        val symbols = DecimalFormatSymbols(Locale.US)
        return if (rounded % 1.0 == 0.0) {
            DecimalFormat("#,##0", symbols).format(rounded)
        } else {
            DecimalFormat("#,##0.00", symbols).format(rounded)
        }
    }
}
