package com.example.domain.model

enum class PaymentMethod {
    TELEBIRR,
    CASH,
}

enum class TransactionSource {
    AUTO_TELEBIRR,
    MANUAL_TELEBIRR,
    MANUAL_CASH,
}

enum class PaymentFilterMode {
    ALL,
    TELEBIRR,
    CASH,
}

enum class AppLanguage(val code: String) {
    AMHARIC("am"),
    ENGLISH("en");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: AMHARIC
    }
}

enum class CalendarSystem {
    ETHIOPIAN,
    GREGORIAN;

    companion object {
        fun fromName(name: String?): CalendarSystem =
            entries.firstOrNull { it.name == name } ?: ETHIOPIAN
    }
}

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

data class DriverProfile(
    val driverName: String,
    val vehiclePlate: String = "",
    val vehicleModel: String = "",
    val createdAt: Long = 0L,
)

data class AppSettings(
    val language: AppLanguage = AppLanguage.AMHARIC,
    val calendarSystem: CalendarSystem = CalendarSystem.ETHIOPIAN,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val telebirrThresholdEtb: Double = DEFAULT_TELEBIRR_THRESHOLD_ETB,
    val installationId: String = "",
    val isActivated: Boolean = false,
    val activatedAt: Long? = null,
    val hasCompletedOnboarding: Boolean = false,
    val alertSoundEnabled: Boolean = true,
    val alertVibrationEnabled: Boolean = true,
    val muteAllAlerts: Boolean = false,
) {
    companion object {
        const val DEFAULT_TELEBIRR_THRESHOLD_ETB = 100.0
    }
}

data class TripRecord(
    val id: Long,
    val tripNumber: Int,
    val label: String,
    val startedAt: Long,
    val endedAt: Long?,
    val dayKey: String,
    val isActive: Boolean,
    val telebirrAmountEtb: Double = 0.0,
    val telebirrCount: Int = 0,
    val cashAmountEtb: Double = 0.0,
    val cashCount: Int = 0,
    val isFinancialAccessible: Boolean = true,
) {
    val totalIncomeEtb: Double get() = telebirrAmountEtb + cashAmountEtb
    val passengerCount: Int get() = telebirrCount + cashCount
    val transactionCount: Int get() = telebirrCount + cashCount
    val averagePerPassengerEtb: Double
        get() = if (passengerCount > 0) totalIncomeEtb / passengerCount else 0.0
}

data class TransactionRecord(
    val id: Long,
    val tripId: Long,
    val tripNumber: Int,
    val amountEtb: Double,
    val paymentMethod: PaymentMethod,
    val source: TransactionSource,
    val telebirrTxId: String?,
    val passengerName: String = "",
    val passengerPhone: String = "",
    val note: String,
    val timestamp: Long,
    val dayKey: String,
    val isImmutable: Boolean,
)

data class DailyReportSummary(
    val dayKey: String,
    val telebirrAmountEtb: Double,
    val telebirrCount: Int,
    val cashAmountEtb: Double,
    val cashCount: Int,
    val tripCount: Int,
    val isAccessible: Boolean = true,
) {
    val totalAmountEtb: Double get() = telebirrAmountEtb + cashAmountEtb
    val totalPassengers: Int get() = telebirrCount + cashCount
    val transactionCount: Int get() = telebirrCount + cashCount
    val averagePerPassengerEtb: Double
        get() = if (totalPassengers > 0) totalAmountEtb / totalPassengers else 0.0
}

enum class ReportCategory {
    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY,
    TRIP,
}

enum class ExportFormat {
    PDF,
    EXCEL,
}

data class ReportBucketSummary(
    val key: String,
    val title: String,
    val shortLabel: String,
    val subtitle: String = "",
    val telebirrAmountEtb: Double,
    val telebirrCount: Int,
    val cashAmountEtb: Double,
    val cashCount: Int,
    val tripCount: Int,
    val dayCount: Int = 1,
    val startDayKey: String = "",
    val endDayKey: String = "",
    val isActive: Boolean = false,
) {
    val totalAmountEtb: Double get() = telebirrAmountEtb + cashAmountEtb
    val passengerCount: Int get() = telebirrCount + cashCount
    val transactionCount: Int get() = telebirrCount + cashCount
    val averagePerPassengerEtb: Double
        get() = if (passengerCount > 0) totalAmountEtb / passengerCount else 0.0
    val telebirrSharePercent: Double
        get() = if (totalAmountEtb > 0.0) (telebirrAmountEtb / totalAmountEtb) * 100.0 else 0.0
    val cashSharePercent: Double
        get() = if (totalAmountEtb > 0.0) (cashAmountEtb / totalAmountEtb) * 100.0 else 0.0
}

data class ReportAnalytics(
    val category: ReportCategory,
    val telebirrAmountEtb: Double,
    val telebirrCount: Int,
    val cashAmountEtb: Double,
    val cashCount: Int,
    val tripCount: Int,
    val buckets: List<ReportBucketSummary>,
    val highestIncomeDay: DailyReportSummary?,
    val lowestIncomeDay: DailyReportSummary?,
    val startDayKey: String?,
    val endDayKey: String?,
) {
    val totalIncomeEtb: Double get() = telebirrAmountEtb + cashAmountEtb
    val passengerCount: Int get() = telebirrCount + cashCount
    val transactionCount: Int get() = telebirrCount + cashCount
    val averagePerPassengerEtb: Double
        get() = if (passengerCount > 0) totalIncomeEtb / passengerCount else 0.0
    val telebirrSharePercent: Double
        get() = if (totalIncomeEtb > 0.0) (telebirrAmountEtb / totalIncomeEtb) * 100.0 else 0.0
    val cashSharePercent: Double
        get() = if (totalIncomeEtb > 0.0) (cashAmountEtb / totalIncomeEtb) * 100.0 else 0.0
}

data class ReportSecurityState(
    val isProtectionEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val isUnlocked: Boolean = true,
    val activeEpochId: String? = null,
)
