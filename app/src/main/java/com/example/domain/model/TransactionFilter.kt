package com.example.domain.model

import com.example.domain.calendar.EthiopicCalendarConverter
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class TransactionQueryFilter(
    val query: String = "",
    val paymentFilterMode: PaymentFilterMode = PaymentFilterMode.ALL,
    val startDayKey: String? = null,
    val endDayKey: String? = null,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() ||
            paymentFilterMode != PaymentFilterMode.ALL ||
            startDayKey != null ||
            endDayKey != null
}

object TransactionFilterEngine {

    fun filter(
        transactions: List<TransactionRecord>,
        filter: TransactionQueryFilter,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<TransactionRecord> {
        val trimmedQuery = filter.query.trim().lowercase(Locale.US)
        val start = filter.startDayKey
        val end = filter.endDayKey

        return transactions.filter { tx ->
            val methodMatches = when (filter.paymentFilterMode) {
                PaymentFilterMode.ALL -> true
                PaymentFilterMode.TELEBIRR -> tx.paymentMethod == PaymentMethod.TELEBIRR
                PaymentFilterMode.CASH -> tx.paymentMethod == PaymentMethod.CASH
            }
            if (!methodMatches) return@filter false

            if (start != null && tx.dayKey < start) return@filter false
            if (end != null && tx.dayKey > end) return@filter false

            if (trimmedQuery.isEmpty()) return@filter true

            matchesSearchQuery(tx, trimmedQuery, timeZone)
        }
    }

    private fun matchesSearchQuery(
        tx: TransactionRecord,
        lowerQuery: String,
        timeZone: TimeZone,
    ): Boolean {
        if (tx.passengerName.lowercase(Locale.US).contains(lowerQuery)) return true
        if (tx.passengerPhone.lowercase(Locale.US).contains(lowerQuery)) return true
        if (tx.telebirrTxId?.lowercase(Locale.US)?.contains(lowerQuery) == true) return true
        if (tx.dayKey.lowercase(Locale.US).contains(lowerQuery)) return true

        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = tx.timestamp }
        val ddMmYyyy = String.format(
            Locale.US,
            "%02d/%02d/%04d",
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.YEAR),
        )
        if (ddMmYyyy.contains(lowerQuery)) return true

        val ethEn = EthiopicCalendarConverter.formatDayKey(
            tx.dayKey,
            CalendarSystem.ETHIOPIAN,
            AppLanguage.ENGLISH,
        ).lowercase(Locale.US)
        if (ethEn.contains(lowerQuery)) return true

        val ethAm = EthiopicCalendarConverter.formatDayKey(
            tx.dayKey,
            CalendarSystem.ETHIOPIAN,
            AppLanguage.AMHARIC,
        ).lowercase(Locale.US)
        if (ethAm.contains(lowerQuery)) return true

        val gregEn = EthiopicCalendarConverter.formatDayKey(
            tx.dayKey,
            CalendarSystem.GREGORIAN,
            AppLanguage.ENGLISH,
        ).lowercase(Locale.US)
        if (gregEn.contains(lowerQuery)) return true

        return false
    }
}
