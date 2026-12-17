package com.example.platform.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DriverProfile
import com.example.domain.model.ExportFormat
import com.example.domain.model.ReportAnalytics
import com.example.domain.model.ReportCategory
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

object ReportExportManager {

    fun mimeTypeFor(format: ExportFormat): String = when (format) {
        ExportFormat.PDF -> "application/pdf"
        ExportFormat.EXCEL -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }

    fun fileExtensionFor(format: ExportFormat): String = when (format) {
        ExportFormat.PDF -> "pdf"
        ExportFormat.EXCEL -> "xlsx"
    }

    fun suggestedFileName(
        analytics: ReportAnalytics,
        format: ExportFormat,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val catName = when (analytics.category) {
            ReportCategory.DAILY -> "Daily"
            ReportCategory.WEEKLY -> "Weekly"
            ReportCategory.MONTHLY -> "Monthly"
            ReportCategory.YEARLY -> "Yearly"
            ReportCategory.TRIP -> "Trip"
        }
        val rangeSuffix = when {
            analytics.startDayKey != null && analytics.endDayKey != null && analytics.startDayKey != analytics.endDayKey ->
                "${analytics.startDayKey}_to_${analytics.endDayKey}"
            analytics.startDayKey != null -> analytics.startDayKey
            else -> EthiopicCalendarConverter.dayKeyFromTimestamp(nowMillis)
        }
        return "TATE_${catName}_${rangeSuffix}.${fileExtensionFor(format)}"
    }

    fun exportToCacheFile(
        context: Context,
        format: ExportFormat,
        analytics: ReportAnalytics,
        driverProfile: DriverProfile?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        nowMillis: Long = System.currentTimeMillis(),
    ): File {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportsDir, suggestedFileName(analytics, format, nowMillis))
        FileOutputStream(file).use { out ->
            exportToStream(
                format = format,
                analytics = analytics,
                driverProfile = driverProfile,
                calendarSystem = calendarSystem,
                language = language,
                outputStream = out,
                nowMillis = nowMillis,
            )
        }
        return file
    }

    fun writeToUri(
        context: Context,
        uri: Uri,
        format: ExportFormat,
        analytics: ReportAnalytics,
        driverProfile: DriverProfile?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val out = context.contentResolver.openOutputStream(uri) ?: return false
        out.use { stream ->
            exportToStream(
                format = format,
                analytics = analytics,
                driverProfile = driverProfile,
                calendarSystem = calendarSystem,
                language = language,
                outputStream = stream,
                nowMillis = nowMillis,
            )
        }
        return true
    }

    fun buildShareIntent(
        context: Context,
        file: File,
        format: ExportFormat,
        chooserTitle: String,
    ): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeTypeFor(format)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun exportToStream(
        format: ExportFormat,
        analytics: ReportAnalytics,
        driverProfile: DriverProfile?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        outputStream: OutputStream,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        when (format) {
            ExportFormat.PDF -> {
                val section = buildPdfSection(
                    analytics = analytics,
                    driverProfile = driverProfile,
                    calendarSystem = calendarSystem,
                    language = language,
                    nowMillis = nowMillis,
                )
                PdfReportWriter.writePdf(section, outputStream)
            }

            ExportFormat.EXCEL -> {
                val sheets = buildExcelSheets(
                    analytics = analytics,
                    driverProfile = driverProfile,
                    calendarSystem = calendarSystem,
                    language = language,
                    nowMillis = nowMillis,
                )
                XlsxReportWriter.writeWorkbook(sheets, outputStream)
            }
        }
    }

    private fun buildPdfSection(
        analytics: ReportAnalytics,
        driverProfile: DriverProfile?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        nowMillis: Long,
    ): PdfReportSection {
        val isAm = language == AppLanguage.AMHARIC
        val catLabel = categoryTitle(analytics.category, language)
        val calLabel = if (calendarSystem == CalendarSystem.ETHIOPIAN) {
            if (isAm) "የኢትዮጵያ ቀን መቁጠሪያ" else "Ethiopian Calendar"
        } else {
            if (isAm) "ግሪጎሪያን ቀን መቁጠሪያ" else "Gregorian Calendar"
        }
        val rangeLabel = formatRangeLabel(analytics, calendarSystem, language)
        val currency = if (isAm) "ብር" else "ETB"
        val driverLine = if (driverProfile != null) {
            val vehicle = listOf(driverProfile.vehicleModel, driverProfile.vehiclePlate)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            if (vehicle.isNotBlank()) "${driverProfile.driverName} ($vehicle)" else driverProfile.driverName
        } else {
            ""
        }
        val generatedAt = EthiopicCalendarConverter.formatDateTime(nowMillis, calendarSystem, language)

        val highestText = analytics.highestIncomeDay?.let {
            "${EthiopicCalendarConverter.formatDayKey(it.dayKey, calendarSystem, language)} (${EthiopicCalendarConverter.formatEtb(it.totalAmountEtb)} $currency)"
        } ?: "-"
        val lowestText = analytics.lowestIncomeDay?.let {
            "${EthiopicCalendarConverter.formatDayKey(it.dayKey, calendarSystem, language)} (${EthiopicCalendarConverter.formatEtb(it.totalAmountEtb)} $currency)"
        } ?: "-"

        val summaryItems = buildList {
            add((if (isAm) "ጠቅላላ ገቢ" else "Combined Income") to "${EthiopicCalendarConverter.formatEtb(analytics.totalIncomeEtb)} $currency")
            add((if (isAm) "በአንድ ተሳፋሪ አማካይ" else "Average / Passenger") to "${EthiopicCalendarConverter.formatEtb(analytics.averagePerPassengerEtb)} $currency")
            add((if (isAm) "ቴሌብር" else "Telebirr") to "${EthiopicCalendarConverter.formatEtb(analytics.telebirrAmountEtb)} $currency (${analytics.telebirrCount} • ${analytics.telebirrSharePercent.roundToInt()}%)")
            add((if (isAm) "ጥሬ ገንዘብ" else "Cash") to "${EthiopicCalendarConverter.formatEtb(analytics.cashAmountEtb)} $currency (${analytics.cashCount} • ${analytics.cashSharePercent.roundToInt()}%)")
            add((if (isAm) "ጠቅላላ ተሳፋሪዎች / ግብይቶች" else "Passengers / Tx") to "${analytics.passengerCount} / ${analytics.transactionCount}")
            add((if (isAm) "ጠቅላላ ጉዞዎች" else "Total Trips") to analytics.tripCount.toString())
            if (analytics.highestIncomeDay != null) {
                add((if (isAm) "ከፍተኛ ገቢ ቀን" else "Highest Day") to highestText)
                add((if (isAm) "ዝቅተኛ ገቢ ቀን" else "Lowest Day") to lowestText)
            }
        }

        val headers = if (isAm) {
            listOf("ጊዜ / ጉዞ", "ቴሌብር", "ጥሬ ገንዘብ", "ድምር ($currency)", "ተሳፋሪ", "አማካይ")
        } else {
            listOf("Period / Trip", "Telebirr", "Cash", "Combined ($currency)", "Passengers", "Avg/Pax")
        }

        val rows = analytics.buckets.map { b ->
            val periodDisplay = if (b.subtitle.isNotBlank()) "${b.title} (${b.subtitle})" else b.title
            listOf(
                periodDisplay,
                "${EthiopicCalendarConverter.formatEtb(b.telebirrAmountEtb)} (${b.telebirrCount})",
                "${EthiopicCalendarConverter.formatEtb(b.cashAmountEtb)} (${b.cashCount})",
                EthiopicCalendarConverter.formatEtb(b.totalAmountEtb),
                b.passengerCount.toString(),
                EthiopicCalendarConverter.formatEtb(b.averagePerPassengerEtb),
            )
        }

        val total = analytics.totalIncomeEtb
        val tbRatio = if (total > 0.0) (analytics.telebirrAmountEtb / total).toFloat() else 0f
        val cashRatio = if (total > 0.0) (analytics.cashAmountEtb / total).toFloat() else 0f

        return PdfReportSection(
            title = "TATE — $catLabel",
            subtitle = "$calLabel • $rangeLabel",
            driverLine = driverLine,
            generatedLine = (if (isAm) "የተዘጋጀበት፦ " else "Generated: ") + generatedAt,
            summaryItems = summaryItems,
            telebirrShareRatio = tbRatio,
            cashShareRatio = cashRatio,
            breakdownTitle = if (isAm) "ዝርዝር ማጠቃለያ" else "Income & Passenger Breakdown",
            tableHeaders = headers,
            tableRows = rows,
            footerPrefix = "TATE Offline Report",
        )
    }

    private fun buildExcelSheets(
        analytics: ReportAnalytics,
        driverProfile: DriverProfile?,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
        nowMillis: Long,
    ): List<XlsxSheet> {
        val isAm = language == AppLanguage.AMHARIC
        val summarySheetName = if (isAm) "ማጠቃለያ" else "Summary"
        val breakdownSheetName = if (isAm) "ዝርዝር" else "Breakdown"

        val highestText = analytics.highestIncomeDay?.let {
            "${EthiopicCalendarConverter.formatDayKey(it.dayKey, calendarSystem, language)} (${EthiopicCalendarConverter.formatEtb(it.totalAmountEtb)} ETB)"
        } ?: "-"
        val lowestText = analytics.lowestIncomeDay?.let {
            "${EthiopicCalendarConverter.formatDayKey(it.dayKey, calendarSystem, language)} (${EthiopicCalendarConverter.formatEtb(it.totalAmountEtb)} ETB)"
        } ?: "-"

        val summaryRows = buildList {
            add(listOf(XlsxCell.Text(if (isAm) "መስክ" else "Metric"), XlsxCell.Text(if (isAm) "ዋጋ" else "Value")))
            add(listOf(XlsxCell.Text("Application"), XlsxCell.Text("TATE - Transport Assistant & Transaction Engine")))
            add(listOf(XlsxCell.Text(if (isAm) "የሪፖርት ዓይነት" else "Report Category"), XlsxCell.Text(categoryTitle(analytics.category, language))))
            add(listOf(XlsxCell.Text(if (isAm) "የቀን መቁጠሪያ" else "Calendar"), XlsxCell.Text(calendarSystem.name)))
            add(listOf(XlsxCell.Text(if (isAm) "የቀን ክልል" else "Date Range"), XlsxCell.Text(formatRangeLabel(analytics, calendarSystem, language))))
            add(listOf(XlsxCell.Text(if (isAm) "ሹፌር" else "Driver"), XlsxCell.Text(driverProfile?.driverName ?: "")))
            add(listOf(XlsxCell.Text(if (isAm) "ተሽከርካሪ" else "Vehicle"), XlsxCell.Text(listOfNotNull(driverProfile?.vehicleModel, driverProfile?.vehiclePlate).filter { it.isNotBlank() }.joinToString(" / "))))
            add(listOf(XlsxCell.Text(if (isAm) "የተዘጋጀበት ሰዓት" else "Generated At"), XlsxCell.Text(EthiopicCalendarConverter.formatDateTime(nowMillis, calendarSystem, language))))
            add(listOf(XlsxCell.Text("Combined Income (ETB)"), XlsxCell.Number(analytics.totalIncomeEtb)))
            add(listOf(XlsxCell.Text("Telebirr Income (ETB)"), XlsxCell.Number(analytics.telebirrAmountEtb)))
            add(listOf(XlsxCell.Text("Telebirr Transactions"), XlsxCell.WholeNumber(analytics.telebirrCount)))
            add(listOf(XlsxCell.Text("Cash Income (ETB)"), XlsxCell.Number(analytics.cashAmountEtb)))
            add(listOf(XlsxCell.Text("Cash Transactions"), XlsxCell.WholeNumber(analytics.cashCount)))
            add(listOf(XlsxCell.Text("Total Passengers"), XlsxCell.WholeNumber(analytics.passengerCount)))
            add(listOf(XlsxCell.Text("Total Transactions"), XlsxCell.WholeNumber(analytics.transactionCount)))
            add(listOf(XlsxCell.Text("Average Payment / Passenger (ETB)"), XlsxCell.Number(analytics.averagePerPassengerEtb)))
            add(listOf(XlsxCell.Text("Total Trips"), XlsxCell.WholeNumber(analytics.tripCount)))
            add(listOf(XlsxCell.Text("Highest Income Day"), XlsxCell.Text(highestText)))
            add(listOf(XlsxCell.Text("Lowest Income Day"), XlsxCell.Text(lowestText)))
        }

        val breakdownRows = buildList {
            add(
                listOf(
                    XlsxCell.Text("Period / Trip"),
                    XlsxCell.Text("Details"),
                    XlsxCell.Text("Telebirr (ETB)"),
                    XlsxCell.Text("Telebirr Count"),
                    XlsxCell.Text("Cash (ETB)"),
                    XlsxCell.Text("Cash Count"),
                    XlsxCell.Text("Combined (ETB)"),
                    XlsxCell.Text("Passengers"),
                    XlsxCell.Text("Transactions"),
                    XlsxCell.Text("Average / Passenger (ETB)"),
                    XlsxCell.Text("Trips"),
                )
            )
            analytics.buckets.forEach { bucket ->
                add(
                    listOf(
                        XlsxCell.Text(bucket.title),
                        XlsxCell.Text(bucket.subtitle.ifBlank { "${bucket.startDayKey}..${bucket.endDayKey}" }),
                        XlsxCell.Number(bucket.telebirrAmountEtb),
                        XlsxCell.WholeNumber(bucket.telebirrCount),
                        XlsxCell.Number(bucket.cashAmountEtb),
                        XlsxCell.WholeNumber(bucket.cashCount),
                        XlsxCell.Number(bucket.totalAmountEtb),
                        XlsxCell.WholeNumber(bucket.passengerCount),
                        XlsxCell.WholeNumber(bucket.transactionCount),
                        XlsxCell.Number(bucket.averagePerPassengerEtb),
                        XlsxCell.WholeNumber(bucket.tripCount),
                    )
                )
            }
        }

        return listOf(
            XlsxSheet(name = summarySheetName, rows = summaryRows),
            XlsxSheet(name = breakdownSheetName, rows = breakdownRows),
        )
    }

    private fun categoryTitle(category: ReportCategory, language: AppLanguage): String {
        val isAm = language == AppLanguage.AMHARIC
        return when (category) {
            ReportCategory.DAILY -> if (isAm) "የቀን ሪፖርት" else "Daily Report"
            ReportCategory.WEEKLY -> if (isAm) "ሳምንታዊ ሪፖርት" else "Weekly Report"
            ReportCategory.MONTHLY -> if (isAm) "ወርሃዊ ሪፖርት" else "Monthly Report"
            ReportCategory.YEARLY -> if (isAm) "ዓመታዊ ሪፖርት" else "Yearly Report"
            ReportCategory.TRIP -> if (isAm) "የጉዞ ሪፖርት" else "Trip Report"
        }
    }

    private fun formatRangeLabel(
        analytics: ReportAnalytics,
        calendarSystem: CalendarSystem,
        language: AppLanguage,
    ): String {
        val start = analytics.startDayKey?.let {
            EthiopicCalendarConverter.formatDayKey(it, calendarSystem, language)
        }
        val end = analytics.endDayKey?.let {
            EthiopicCalendarConverter.formatDayKey(it, calendarSystem, language)
        }
        return when {
            start != null && end != null && start != end -> "$start – $end"
            start != null -> start
            else -> if (language == AppLanguage.AMHARIC) "ሁሉም የተመዘገቡ ቀናት" else "All Recorded Dates"
        }
    }
}
