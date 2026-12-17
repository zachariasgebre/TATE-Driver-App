package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "driver_profile")
data class DriverProfileEntity(
    @PrimaryKey val id: Int = 1,
    val driverName: String,
    val vehiclePlate: String,
    val vehicleModel: String,
    val createdAt: Long,
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val languageCode: String,
    val calendarSystem: String,
    val themeMode: String,
    val telebirrThresholdEtb: Double,
    val installationId: String,
    val isActivated: Boolean,
    val activationToken: String?,
    val activatedAt: Long? = null,
    val hasCompletedOnboarding: Boolean = false,
    val alertSoundEnabled: Boolean = true,
    val alertVibrationEnabled: Boolean = true,
    val muteAllAlerts: Boolean = false,
    val lastReportSweepDayKey: String? = null,
)

@Entity(
    tableName = "trips",
    indices = [Index(value = ["dayKey", "startedAt"])],
)
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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
    val isProtected: Boolean = false,
    val securityEpochId: String? = null,
    val sealedPayloadBase64: String? = null,
)

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["telebirrTxId"], unique = true),
        Index(value = ["dayKey", "timestamp"]),
        Index(value = ["tripId"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val tripNumber: Int,
    val amountEtb: Double,
    val paymentMethod: String,
    val source: String,
    val telebirrTxId: String?,
    val passengerName: String = "",
    val passengerPhone: String = "",
    val note: String,
    val timestamp: Long,
    val dayKey: String,
    val isImmutable: Boolean,
)

@Entity(tableName = "seen_telebirr_ids")
data class SeenTelebirrTxEntity(
    @PrimaryKey val txId: String,
    val firstSeenAt: Long,
    val amountEtb: Double,
)

@Entity(tableName = "daily_aggregates")
data class DailyAggregateEntity(
    @PrimaryKey val dayKey: String,
    val telebirrAmountEtb: Double,
    val telebirrCount: Int,
    val cashAmountEtb: Double,
    val cashCount: Int,
    val tripCount: Int,
    val prunedCount: Int,
    val isProtected: Boolean,
    val securityEpochId: String?,
    val sealedPayloadBase64: String?,
    val updatedAt: Long,
)

@Entity(
    tableName = "sealed_report_deltas",
    indices = [Index(value = ["securityEpochId", "dayKey"])],
)
data class SealedReportDeltaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayKey: String,
    val tripId: Long? = null,
    val securityEpochId: String,
    val sealedPayloadBase64: String,
    val createdAt: Long,
)

@Entity(tableName = "security_config")
data class SecurityConfigEntity(
    @PrimaryKey val id: Int = 1,
    val isEnabled: Boolean,
    val biometricEnabled: Boolean,
    val securityEpochId: String?,
    val pinSaltBase64: String?,
    val wrappedKeyByPinBase64: String?,
    val recoverySaltBase64: String?,
    val wrappedKeyByRecoveryBase64: String?,
    val rsaPublicKeyBase64: String?,
    val wrappedRsaPrivateKeyBase64: String?,
    val keystoreWrappedKeyBase64: String?,
    val keystoreIvBase64: String?,
)

@Entity(
    tableName = "used_activation_tokens",
    indices = [Index(value = ["tokenId"], unique = true)],
)
data class UsedActivationTokenEntity(
    @PrimaryKey val tokenDigestSha256: String,
    val tokenId: String,
    val installationId: String,
    val usedAt: Long,
)
