package com.example.domain.reports

import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DailyReportSummary
import com.example.domain.model.ReportAnalytics
import com.example.domain.model.ReportBucketSummary
import com.example.domain.model.ReportCategory
import com.example.domain.model.TripRecord

/**
 * Pure domain aggregation engine for Daily, Weekly, Monthly, Yearly, and Trip reports.
 * Never mutates stored timestamps or dayKeys; formats and groups months/years cleanly
 * according to the active CalendarSystem and AppLanguage.
 */
object ReportCalculator {

    fun calculate(
        category: ReportCategory,
        dailyReports: List<DailyReportSummary>,
        trips: List<TripRecord>,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        startDayKey: String? = null,
        endDayKey: String? = null,
    ): ReportAnalytics {
        val normalizedRange = normalizeRange(startDayKey, endDayKey)
        val rangeStart = normalizedRange.first
        val rangeEnd = normalizedRange.second

        val accessibleDays = dailyReports
            .filter { it.isAccessible }
            .filter { day -> isWithinRange(day.dayKey, rangeStart, rangeEnd) }
            .sortedBy { it.dayKey }

        val filteredTrips = trips
            .filter { it.isFinancialAccessible }
            .filter { trip -> isWithinRange(trip.dayKey, rangeStart, rangeEnd) }
            .sortedWith(compareBy<TripRecord> { it.startedAt }.thenBy { it.id })

        val highestDay = accessibleDays
            .filter { it.totalPassengers > 0 || it.totalAmountEtb > 0.0 || it.tripCount > 0 }
            .maxWithOrNull(compareBy<DailyReportSummary> { it.totalAmountEtb }.thenBy { it.dayKey })
        val lowestDay = accessibleDays
            .filter { it.totalPassengers > 0 || it.totalAmountEtb > 0.0 || it.tripCount > 0 }
            .minWithOrNull(compareBy<DailyReportSummary> { it.totalAmountEtb }.thenBy { it.dayKey })

        return when (category) {
            ReportCategory.DAILY -> buildDailyAnalytics(
                days = accessibleDays,
                highestDay = highestDay,
                lowestDay = lowestDay,
                calendarSystem = calendarSystem,
                language = language,
                startDayKey = rangeStart,
                endDayKey = rangeEnd,
            )

            ReportCategory.WEEKLY -> buildWeeklyAnalytics(
                days = accessibleDays,
                highestDay = highestDay,
                lowestDay = lowestDay,
                calendarSystem = calendarSystem,
                language = language,
                startDayKey = rangeStart,
                endDayKey = rangeEnd,
            )

            ReportCategory.MONTHLY -> buildMonthlyAnalytics(
                days = accessibleDays,
                highestDay = highestDay,
                lowestDay = lowestDay,
                calendarSystem = calendarSystem,
                language = language,
                startDayKey = rangeStart,
                endDayKey = rangeEnd,
            )

            ReportCategory.YEARLY -> buildYearlyAnalytics(
                days = accessibleDays,
                highestDay = highestDay,
                lowestDay = lowestDay,
                calendarSystem = calendarSystem,
                language = language,
                startDayKey = rangeStart,
                endDayKey = rangeEnd,
            )

            ReportCategory.TRIP -> buildTripAnalytics(
                trips = filteredTrips,
                highestDay = highestDay,
                lowestDay = lowestDay,
                calendarSystem = calendarSystem,
                language = language,
                startDayKey = rangeStart,
                endDayKey = rangeEnd,
            )
        }
    }

    private fun buildDailyAnalytics(
        days: List<DailyReportSummary>,
        highestDay: DailyReportSummary?,
        lowestDay: DailyReportSummary?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        startDayKey: String?,
        endDayKey: String?,
    ): ReportAnalytics {
        val buckets = days.sortedByDescending { it.dayKey }.map { day ->
            ReportBucketSummary(
                key = day.dayKey,
                title = EthiopicCalendarConverter.formatDayKey(day.dayKey, calendarSystem, language),
                shortLabel = EthiopicCalendarConverter.formatDayKeyShort(day.dayKey, calendarSystem, language),
                telebirrAmountEtb = day.telebirrAmountEtb,
                telebirrCount = day.telebirrCount,
                cashAmountEtb = day.cashAmountEtb,
                cashCount = day.cashCount,
                tripCount = day.tripCount,
                dayCount = 1,
                startDayKey = day.dayKey,
                endDayKey = day.dayKey,
            )
        }
        return ReportAnalytics(
            category = ReportCategory.DAILY,
            telebirrAmountEtb = days.sumOf { it.telebirrAmountEtb },
            telebirrCount = days.sumOf { it.telebirrCount },
            cashAmountEtb = days.sumOf { it.cashAmountEtb },
            cashCount = days.sumOf { it.cashCount },
            tripCount = days.sumOf { it.tripCount },
            buckets = buckets,
            highestIncomeDay = highestDay,
            lowestIncomeDay = lowestDay,
            startDayKey = startDayKey,
            endDayKey = endDayKey,
        )
    }

    private fun buildWeeklyAnalytics(
        days: List<DailyReportSummary>,
        highestDay: DailyReportSummary?,
        lowestDay: DailyReportSummary?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        startDayKey: String?,
        endDayKey: String?,
    ): ReportAnalytics {
        val grouped = days.groupBy { EthiopicCalendarConverter.weekBoundsForDayKey(it.dayKey) }
        val buckets = grouped.entries
            .sortedByDescending { it.key.first }
            .map { (bounds, weekDays) ->
                val (weekStart, weekEnd) = bounds
                val title = EthiopicCalendarConverter.formatWeekLabel(
                    startDayKey = weekStart,
                    endDayKey = weekEnd,
                    calendarSystem = calendarSystem,
                    language = language,
                )
                val shortLabel = EthiopicCalendarConverter.formatDayKeyShort(
                    dayKey = weekStart,
                    calendarSystem = calendarSystem,
                    language = language,
                )
                ReportBucketSummary(
                    key = "${weekStart}_$weekEnd",
                    title = title,
                    shortLabel = shortLabel,
                    telebirrAmountEtb = weekDays.sumOf { it.telebirrAmountEtb },
                    telebirrCount = weekDays.sumOf { it.telebirrCount },
                    cashAmountEtb = weekDays.sumOf { it.cashAmountEtb },
                    cashCount = weekDays.sumOf { it.cashCount },
                    tripCount = weekDays.sumOf { it.tripCount },
                    dayCount = weekDays.size,
                    startDayKey = weekStart,
                    endDayKey = weekEnd,
                )
            }
        return ReportAnalytics(
            category = ReportCategory.WEEKLY,
            telebirrAmountEtb = days.sumOf { it.telebirrAmountEtb },
            telebirrCount = days.sumOf { it.telebirrCount },
            cashAmountEtb = days.sumOf { it.cashAmountEtb },
            cashCount = days.sumOf { it.cashCount },
            tripCount = days.sumOf { it.tripCount },
            buckets = buckets,
            highestIncomeDay = highestDay,
            lowestIncomeDay = lowestDay,
            startDayKey = startDayKey,
            endDayKey = endDayKey,
        )
    }

    private fun buildMonthlyAnalytics(
        days: List<DailyReportSummary>,
        highestDay: DailyReportSummary?,
        lowestDay: DailyReportSummary?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        startDayKey: String?,
        endDayKey: String?,
    ): ReportAnalytics {
        val grouped = days.groupBy {
            EthiopicCalendarConverter.monthSortKeyAndLabel(it.dayKey, calendarSystem, language)
        }
        val buckets = grouped.entries
            .sortedByDescending { it.key.first }
            .map { (keyPair, monthDays) ->
                val sortedDays = monthDays.sortedBy { it.dayKey }
                ReportBucketSummary(
                    key = keyPair.first,
                    title = keyPair.second,
                    shortLabel = keyPair.second,
                    telebirrAmountEtb = monthDays.sumOf { it.telebirrAmountEtb },
                    telebirrCount = monthDays.sumOf { it.telebirrCount },
                    cashAmountEtb = monthDays.sumOf { it.cashAmountEtb },
                    cashCount = monthDays.sumOf { it.cashCount },
                    tripCount = monthDays.sumOf { it.tripCount },
                    dayCount = monthDays.size,
                    startDayKey = sortedDays.first().dayKey,
                    endDayKey = sortedDays.last().dayKey,
                )
            }
        return ReportAnalytics(
            category = ReportCategory.MONTHLY,
            telebirrAmountEtb = days.sumOf { it.telebirrAmountEtb },
            telebirrCount = days.sumOf { it.telebirrCount },
            cashAmountEtb = days.sumOf { it.cashAmountEtb },
            cashCount = days.sumOf { it.cashCount },
            tripCount = days.sumOf { it.tripCount },
            buckets = buckets,
            highestIncomeDay = highestDay,
            lowestIncomeDay = lowestDay,
            startDayKey = startDayKey,
            endDayKey = endDayKey,
        )
    }

    private fun buildYearlyAnalytics(
        days: List<DailyReportSummary>,
        highestDay: DailyReportSummary?,
        lowestDay: DailyReportSummary?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        startDayKey: String?,
        endDayKey: String?,
    ): ReportAnalytics {
        val grouped = days.groupBy {
            EthiopicCalendarConverter.yearSortKeyAndLabel(it.dayKey, calendarSystem, language)
        }
        val buckets = grouped.entries
            .sortedByDescending { it.key.first }
            .map { (keyPair, yearDays) ->
                val sortedDays = yearDays.sortedBy { it.dayKey }
                ReportBucketSummary(
                    key = keyPair.first,
                    title = keyPair.second,
                    shortLabel = keyPair.second,
                    telebirrAmountEtb = yearDays.sumOf { it.telebirrAmountEtb },
                    telebirrCount = yearDays.sumOf { it.telebirrCount },
                    cashAmountEtb = yearDays.sumOf { it.cashAmountEtb },
                    cashCount = yearDays.sumOf { it.cashCount },
                    tripCount = yearDays.sumOf { it.tripCount },
                    dayCount = yearDays.size,
                    startDayKey = sortedDays.first().dayKey,
                    endDayKey = sortedDays.last().dayKey,
                )
            }
        return ReportAnalytics(
            category = ReportCategory.YEARLY,
            telebirrAmountEtb = days.sumOf { it.telebirrAmountEtb },
            telebirrCount = days.sumOf { it.telebirrCount },
            cashAmountEtb = days.sumOf { it.cashAmountEtb },
            cashCount = days.sumOf { it.cashCount },
            tripCount = days.sumOf { it.tripCount },
            buckets = buckets,
            highestIncomeDay = highestDay,
            lowestIncomeDay = lowestDay,
            startDayKey = startDayKey,
            endDayKey = endDayKey,
        )
    }

    private fun buildTripAnalytics(
        trips: List<TripRecord>,
        highestDay: DailyReportSummary?,
        lowestDay: DailyReportSummary?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        startDayKey: String?,
        endDayKey: String?,
    ): ReportAnalytics {
        val orderedTrips = trips.sortedWith(compareByDescending<TripRecord> { it.startedAt }.thenByDescending { it.id })
        val buckets = orderedTrips.map { trip ->
            val dayLabel = EthiopicCalendarConverter.formatDayKey(trip.dayKey, calendarSystem, language)
            val startTime = EthiopicCalendarConverter.formatTime(trip.startedAt, language)
            val endTime = trip.endedAt?.let { EthiopicCalendarConverter.formatTime(it, language) }
            val tripPrefix = if (language == AppLanguage.AMHARIC) "ጉዞ #${trip.tripNumber}" else "Trip #${trip.tripNumber}"
            val title = if (trip.label.isNotBlank()) "$tripPrefix • ${trip.label}" else tripPrefix
            val timeSpan = if (endTime != null) "$startTime – $endTime" else startTime
            ReportBucketSummary(
                key = "trip_${trip.id}",
                title = title,
                shortLabel = "#${trip.tripNumber}",
                subtitle = "$dayLabel • $timeSpan",
                telebirrAmountEtb = trip.telebirrAmountEtb,
                telebirrCount = trip.telebirrCount,
                cashAmountEtb = trip.cashAmountEtb,
                cashCount = trip.cashCount,
                tripCount = 1,
                dayCount = 1,
                startDayKey = trip.dayKey,
                endDayKey = trip.dayKey,
                isActive = trip.isActive,
            )
        }
        return ReportAnalytics(
            category = ReportCategory.TRIP,
            telebirrAmountEtb = orderedTrips.sumOf { it.telebirrAmountEtb },
            telebirrCount = orderedTrips.sumOf { it.telebirrCount },
            cashAmountEtb = orderedTrips.sumOf { it.cashAmountEtb },
            cashCount = orderedTrips.sumOf { it.cashCount },
            tripCount = orderedTrips.size,
            buckets = buckets,
            highestIncomeDay = highestDay,
            lowestIncomeDay = lowestDay,
            startDayKey = startDayKey,
            endDayKey = endDayKey,
        )
    }

    private fun normalizeRange(startDayKey: String?, endDayKey: String?): Pair<String?, String?> {
        if (startDayKey == null && endDayKey == null) return null to null
        val start = startDayKey ?: endDayKey
        val end = endDayKey ?: startDayKey
        return if (start != null && end != null && start > end) {
            end to start
        } else {
            start to end
        }
    }

    private fun isWithinRange(dayKey: String, startDayKey: String?, endDayKey: String?): Boolean {
        if (startDayKey != null && dayKey < startDayKey) return false
        if (endDayKey != null && dayKey > endDayKey) return false
        return true
    }
}
