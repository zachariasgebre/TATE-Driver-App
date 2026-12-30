package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.AppSettingsEntity
import com.example.data.local.DailyAggregateEntity
import com.example.data.local.DriverProfileEntity
import com.example.data.local.SealedReportDeltaEntity
import com.example.data.local.SecurityConfigEntity
import com.example.data.local.SeenTelebirrTxEntity
import com.example.data.local.TateDatabase
import com.example.data.local.TransactionEntity
import com.example.data.local.TripEntity
import com.example.data.local.UsedActivationTokenEntity
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppSettings
import com.example.domain.model.AppThemeMode
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DailyReportSummary
import com.example.domain.model.DriverProfile
import com.example.domain.model.PaymentMethod
import com.example.domain.model.ReportSecurityState
import com.example.domain.model.TransactionRecord
import com.example.domain.model.TransactionSource
import com.example.domain.model.TripRecord
import com.example.domain.security.ActivationFailureReason
import com.example.domain.security.ActivationVerificationResult
import com.example.domain.security.ActivationVerifier
import com.example.domain.security.AndroidKeystoreManager
import com.example.domain.security.CryptoManager
import com.example.domain.security.InMemoryInstallationIdentityStore
import com.example.domain.security.InstallationIdentityStore
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.domain.telebirr.SmsParseRejectionReason
import com.example.domain.telebirr.TelebirrNotificationParser
import com.example.domain.telebirr.TelebirrParseResult
import java.nio.charset.StandardCharsets
import java.security.PrivateKey
import java.security.PublicKey
import java.util.UUID
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

class ThresholdExceededException(val thresholdEtb: Double) :
    IllegalArgumentException("Amount must be strictly less than $thresholdEtb ETB")

class DuplicateTransactionIdException(val transactionId: String) :
    IllegalArgumentException("Transaction ID $transactionId already exists")

sealed class SmsIngestOutcome {
    data class Saved(val transaction: TransactionRecord) : SmsIngestOutcome()
    data object Duplicate : SmsIngestOutcome()
    data class Rejected(val reason: SmsParseRejectionReason) : SmsIngestOutcome()
}

class TateRepository(
    private val db: TateDatabase,
    private val keystoreManager: KeystoreManager = AndroidKeystoreManager(),
    private val identityStore: InstallationIdentityStore = InMemoryInstallationIdentityStore(),
    private val activationPublicKey: PublicKey = ActivationVerifier.defaultPublicKey(),
) {

    private val driverDao = db.driverDao()
    private val settingsDao = db.settingsDao()
    private val tripDao = db.tripDao()
    private val transactionDao = db.transactionDao()
    private val seenTelebirrDao = db.seenTelebirrDao()
    private val dailyAggregateDao = db.dailyAggregateDao()
    private val sealedDeltaDao = db.sealedReportDeltaDao()
    private val securityDao = db.securityDao()
    private val usedActivationTokenDao = db.usedActivationTokenDao()

    private val sessionPrivateKey = MutableStateFlow<PrivateKey?>(null)
    private val sessionReportKey = MutableStateFlow<SecretKey?>(null)

    fun observeDriverProfile(): Flow<DriverProfile?> =
        driverDao.observeProfile().map { entity ->
            entity?.let {
                DriverProfile(
                    driverName = it.driverName,
                    vehiclePlate = it.vehiclePlate,
                    vehicleModel = it.vehicleModel,
                    createdAt = it.createdAt,
                )
            }
        }

    fun observeSettings(): Flow<AppSettings> =
        settingsDao.observeSettings().map { entity ->
            entity?.toDomain() ?: AppSettings()
        }

    fun observeActiveTrip(): Flow<TripRecord?> =
        tripDao.observeActiveTrip().map { it?.toPlainDomain() }

    fun observeTrips(): Flow<List<TripRecord>> =
        combine(
            tripDao.observeAllTrips(),
            sealedDeltaDao.observeAll(),
            securityDao.observeConfig(),
            sessionPrivateKey,
        ) { trips, deltas, config, privateKey ->
            val enabled = config?.isEnabled == true
            val activeEpoch = config?.securityEpochId
            val deltasByTrip = deltas
                .filter { it.tripId != null && it.securityEpochId == activeEpoch }
                .groupBy { it.tripId!! }

            trips.map { trip ->
                if (!trip.isProtected) {
                    trip.toPlainDomain(isFinancialAccessible = true)
                } else if (!enabled || trip.securityEpochId != activeEpoch || privateKey == null || trip.sealedPayloadBase64 == null) {
                    trip.toRedactedDomain()
                } else {
                    val base = decryptTripPayload(trip.sealedPayloadBase64, privateKey)
                    var tbAmt = base.telebirrAmountEtb
                    var tbCnt = base.telebirrCount
                    var cashAmt = base.cashAmountEtb
                    var cashCnt = base.cashCount
                    for (delta in deltasByTrip[trip.id].orEmpty()) {
                        val d = decryptDeltaPayload(delta.sealedPayloadBase64, privateKey)
                        tbAmt += d.deltaTelebirrAmountEtb
                        tbCnt += d.deltaTelebirrCount
                        cashAmt += d.deltaCashAmountEtb
                        cashCnt += d.deltaCashCount
                    }
                    TripRecord(
                        id = trip.id,
                        tripNumber = trip.tripNumber,
                        label = trip.label,
                        startedAt = trip.startedAt,
                        endedAt = trip.endedAt,
                        dayKey = trip.dayKey,
                        isActive = trip.isActive,
                        telebirrAmountEtb = maxOf(0.0, tbAmt),
                        telebirrCount = maxOf(0, tbCnt),
                        cashAmountEtb = maxOf(0.0, cashAmt),
                        cashCount = maxOf(0, cashCnt),
                        isFinancialAccessible = true,
                    )
                }
            }
        }

    fun observeRecentTransactions(): Flow<List<TransactionRecord>> =
        transactionDao.observeRecentTransactions().map { list ->
            list.map { it.toDomain() }
        }

    fun observeSecurityState(): Flow<ReportSecurityState> =
        combine(
            securityDao.observeConfig(),
            sessionPrivateKey,
        ) { config, unlockedKey ->
            val enabled = config?.isEnabled == true
            ReportSecurityState(
                isProtectionEnabled = enabled,
                biometricEnabled = config?.biometricEnabled == true,
                isUnlocked = !enabled || unlockedKey != null,
                activeEpochId = config?.securityEpochId,
            )
        }

    fun observeDailyReports(): Flow<List<DailyReportSummary>> =
        combine(
            dailyAggregateDao.observeAll(),
            sealedDeltaDao.observeAll(),
            securityDao.observeConfig(),
            sessionPrivateKey,
        ) { aggregates, deltas, config, privateKey ->
            val enabled = config?.isEnabled == true
            val activeEpoch = config?.securityEpochId
            if (enabled && privateKey == null) {
                return@combine emptyList()
            }

            val deltasByDay = deltas
                .filter { it.tripId == null && it.securityEpochId == activeEpoch }
                .groupBy { it.dayKey }

            val allDays = (aggregates.map { it.dayKey } + deltasByDay.keys).distinct().sortedDescending()
            val aggMap = aggregates.associateBy { it.dayKey }

            allDays.mapNotNull { dayKey ->
                val baseAgg = aggMap[dayKey]
                var tbAmount = 0.0
                var tbCount = 0
                var cashAmount = 0.0
                var cashCount = 0
                var trips = 0

                if (baseAgg != null) {
                    if (baseAgg.isProtected) {
                        if (baseAgg.securityEpochId != activeEpoch || privateKey == null || baseAgg.sealedPayloadBase64 == null) {
                            return@mapNotNull DailyReportSummary(
                                dayKey = dayKey,
                                telebirrAmountEtb = 0.0,
                                telebirrCount = 0,
                                cashAmountEtb = 0.0,
                                cashCount = 0,
                                tripCount = 0,
                                isAccessible = false,
                            )
                        }
                        val decoded = decryptAggregatePayload(baseAgg.sealedPayloadBase64, privateKey)
                        tbAmount += decoded.telebirrAmountEtb
                        tbCount += decoded.telebirrCount
                        cashAmount += decoded.cashAmountEtb
                        cashCount += decoded.cashCount
                        trips += decoded.tripCount
                    } else {
                        tbAmount += baseAgg.telebirrAmountEtb
                        tbCount += baseAgg.telebirrCount
                        cashAmount += baseAgg.cashAmountEtb
                        cashCount += baseAgg.cashCount
                        trips += baseAgg.tripCount
                    }
                }

                val dayDeltas = deltasByDay[dayKey].orEmpty()
                if (dayDeltas.isNotEmpty() && privateKey != null) {
                    for (delta in dayDeltas) {
                        val d = decryptDeltaPayload(delta.sealedPayloadBase64, privateKey)
                        tbAmount += d.deltaTelebirrAmountEtb
                        tbCount += d.deltaTelebirrCount
                        cashAmount += d.deltaCashAmountEtb
                        cashCount += d.deltaCashCount
                        trips += d.deltaTripCount
                    }
                }

                DailyReportSummary(
                    dayKey = dayKey,
                    telebirrAmountEtb = maxOf(0.0, tbAmount),
                    telebirrCount = maxOf(0, tbCount),
                    cashAmountEtb = maxOf(0.0, cashAmount),
                    cashCount = maxOf(0, cashCount),
                    tripCount = maxOf(0, trips),
                    isAccessible = true,
                )
            }
        }

    suspend fun ensureInitialized() {
        val existing = settingsDao.getSettings()
        if (existing == null) {
            val installationId = identityStore.getOrCreateInstallationId()
            settingsDao.upsertSettings(
                AppSettingsEntity(
                    id = 1,
                    languageCode = AppLanguage.AMHARIC.code,
                    calendarSystem = CalendarSystem.ETHIOPIAN.name,
                    themeMode = AppThemeMode.SYSTEM.name,
                    telebirrThresholdEtb = AppSettings.DEFAULT_TELEBIRR_THRESHOLD_ETB,
                    installationId = installationId,
                    isActivated = false,
                    activationToken = null,
                    activatedAt = null,
                )
            )
        } else if (ActivationVerifier.isValidUuidV4(existing.installationId)) {
            identityStore.ensurePersisted(existing.installationId)
        } else {
            val upgradedId = identityStore.getOrCreateInstallationId()
            settingsDao.upsertSettings(existing.copy(installationId = upgradedId))
        }
    }

    suspend fun saveDriverProfile(
        driverName: String,
        vehiclePlate: String,
        vehicleModel: String,
    ) {
        val trimmedName = driverName.trim()
        require(trimmedName.isNotEmpty()) { "Driver name is required" }
        ensureInitialized()
        val existing = driverDao.getProfile()
        driverDao.upsertProfile(
            DriverProfileEntity(
                id = 1,
                driverName = trimmedName,
                vehiclePlate = vehiclePlate.trim(),
                vehicleModel = vehicleModel.trim(),
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            )
        )
        val settings = settingsDao.getSettings()
        if (settings != null && !settings.hasCompletedOnboarding) {
            settingsDao.upsertSettings(settings.copy(hasCompletedOnboarding = true))
        }
    }

    suspend fun updatePreferences(
        language: AppLanguage? = null,
        calendarSystem: CalendarSystem? = null,
        themeMode: AppThemeMode? = null,
    ) {
        ensureInitialized()
        val current = settingsDao.getSettings()!!
        settingsDao.upsertSettings(
            current.copy(
                languageCode = language?.code ?: current.languageCode,
                calendarSystem = calendarSystem?.name ?: current.calendarSystem,
                themeMode = themeMode?.name ?: current.themeMode,
            )
        )
    }

    /**
     * Updates the Telebirr qualifying threshold. Applies strictly to NEW transactions only.
     */
    suspend fun updateTelebirrThreshold(thresholdEtb: Double) {
        require(thresholdEtb > 0.0) { "Threshold must be positive" }
        ensureInitialized()
        val current = settingsDao.getSettings()!!
        settingsDao.upsertSettings(current.copy(telebirrThresholdEtb = thresholdEtb))
    }

    suspend fun updateAlertPreferences(
        alertSoundEnabled: Boolean? = null,
        alertVibrationEnabled: Boolean? = null,
        muteAllAlerts: Boolean? = null,
    ) {
        ensureInitialized()
        val current = settingsDao.getSettings()!!
        settingsDao.upsertSettings(
            current.copy(
                alertSoundEnabled = alertSoundEnabled ?: current.alertSoundEnabled,
                alertVibrationEnabled = alertVibrationEnabled ?: current.alertVibrationEnabled,
                muteAllAlerts = muteAllAlerts ?: current.muteAllAlerts,
            )
        )
    }

    suspend fun verifyActivation(
        token: String,
        publicKey: PublicKey = activationPublicKey,
        nowMillis: Long = System.currentTimeMillis(),
    ): ActivationVerificationResult = withContext(Dispatchers.Default) {
        ensureInitialized()
        val current = settingsDao.getSettings()!!
        if (current.isActivated) {
            return@withContext ActivationVerificationResult.Invalid(ActivationFailureReason.ALREADY_ACTIVATED)
        }

        val normalizedToken = token.trim().replace(Regex("\\s+"), "")
        val result = ActivationVerifier.verifyTokenDetailed(
            token = normalizedToken,
            installationId = current.installationId,
            publicKey = publicKey,
            nowEpochSeconds = nowMillis / 1000L,
        )
        if (result !is ActivationVerificationResult.Valid) {
            return@withContext result
        }

        val digest = CryptoManager.sha256Hex(normalizedToken)
        db.withTransaction {
            val latest = settingsDao.getSettings()!!
            if (latest.isActivated) {
                return@withTransaction ActivationVerificationResult.Invalid(ActivationFailureReason.ALREADY_ACTIVATED)
            }
            if (usedActivationTokenDao.existsByDigestOrTokenId(digest, result.payload.tokenId)) {
                return@withTransaction ActivationVerificationResult.Invalid(ActivationFailureReason.TOKEN_ALREADY_USED)
            }
            usedActivationTokenDao.insert(
                UsedActivationTokenEntity(
                    tokenDigestSha256 = digest,
                    tokenId = result.payload.tokenId,
                    installationId = latest.installationId,
                    usedAt = nowMillis,
                )
            )
            settingsDao.upsertSettings(
                latest.copy(
                    isActivated = true,
                    activationToken = normalizedToken,
                    activatedAt = nowMillis,
                )
            )
            result
        }
    }

    suspend fun verifyAndSaveActivation(
        token: String,
        publicKey: PublicKey = activationPublicKey,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean = verifyActivation(token, publicKey, nowMillis) is ActivationVerificationResult.Valid

    suspend fun startNewTrip(
        label: String = "",
        timestamp: Long = System.currentTimeMillis(),
    ): TripRecord = db.withTransaction {
        val dayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(timestamp)
        closeActiveTripsRespectingMidnightInTx(dayKey, timestamp)
        val nextNumber = tripDao.getMaxTripNumberForDay(dayKey) + 1
        val sec = securityDao.getConfig()
        val newTrip = createTripEntityInTx(
            tripNumber = nextNumber,
            label = label.trim(),
            timestamp = timestamp,
            dayKey = dayKey,
            sec = sec,
        )
        val insertedId = tripDao.insertTrip(newTrip)
        recordAggregateDeltaInTx(
            dayKey = dayKey,
            deltaTelebirrEtb = 0.0,
            deltaTelebirrCount = 0,
            deltaCashEtb = 0.0,
            deltaCashCount = 0,
            deltaTripCount = 1,
            timestamp = timestamp,
        )
        newTrip.copy(id = insertedId).toPlainDomain(isFinancialAccessible = !newTrip.isProtected)
    }

    suspend fun updateTripLabel(tripId: Long, label: String) {
        tripDao.updateTripLabel(tripId, label.trim())
    }

    /**
     * Cash payments have NO upper threshold.
     */
    suspend fun addManualCashTransaction(
        amountEtb: Double,
        note: String = "",
        timestamp: Long = System.currentTimeMillis(),
        passengerName: String = "",
        passengerPhone: String = "",
    ): TransactionRecord {
        require(amountEtb > 0.0) { "Amount must be positive" }
        val normalizedAmount = kotlin.math.round(amountEtb * 100.0) / 100.0
        return db.withTransaction {
            val dayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(timestamp)
            val trip = ensureActiveTripForDayInTx(dayKey, timestamp)
            val entity = TransactionEntity(
                tripId = trip.id,
                tripNumber = trip.tripNumber,
                amountEtb = normalizedAmount,
                paymentMethod = PaymentMethod.CASH.name,
                source = TransactionSource.MANUAL_CASH.name,
                telebirrTxId = null,
                passengerName = passengerName.trim(),
                passengerPhone = passengerPhone.trim(),
                note = note.trim(),
                timestamp = timestamp,
                dayKey = dayKey,
                isImmutable = false,
            )
            val id = transactionDao.insert(entity)
            applyTripFinancialDeltaInTx(
                tripId = trip.id,
                dayKey = dayKey,
                deltaTelebirrEtb = 0.0,
                deltaTelebirrCount = 0,
                deltaCashEtb = normalizedAmount,
                deltaCashCount = 1,
                timestamp = timestamp,
            )
            recordAggregateDeltaInTx(
                dayKey = dayKey,
                deltaTelebirrEtb = 0.0,
                deltaTelebirrCount = 0,
                deltaCashEtb = normalizedAmount,
                deltaCashCount = 1,
                deltaTripCount = 0,
                timestamp = timestamp,
            )
            pruneDayToLimitInTx(dayKey, timestamp)
            entity.copy(id = id).toDomain()
        }
    }

    /**
     * Manual Telebirr entry. Applies the configured Telebirr threshold (strict < thresholdEtb)
     * and checks optional Transaction ID against existing/seen Telebirr IDs.
     */
    suspend fun addManualTelebirrTransaction(
        amountEtb: Double,
        passengerName: String = "",
        passengerPhone: String = "",
        transactionId: String? = null,
        note: String = "",
        timestamp: Long = System.currentTimeMillis(),
    ): TransactionRecord {
        require(amountEtb > 0.0) { "Amount must be positive" }
        val normalizedAmount = kotlin.math.round(amountEtb * 100.0) / 100.0
        ensureInitialized()
        val threshold = settingsDao.getSettings()?.telebirrThresholdEtb
            ?: AppSettings.DEFAULT_TELEBIRR_THRESHOLD_ETB
        if (normalizedAmount >= threshold) {
            throw ThresholdExceededException(threshold)
        }
        val normalizedTxId = transactionId?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

        return db.withTransaction {
            if (normalizedTxId != null &&
                (seenTelebirrDao.exists(normalizedTxId) || transactionDao.existsByTelebirrTxId(normalizedTxId))
            ) {
                throw DuplicateTransactionIdException(normalizedTxId)
            }
            val dayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(timestamp)
            val trip = ensureActiveTripForDayInTx(dayKey, timestamp)
            val entity = TransactionEntity(
                tripId = trip.id,
                tripNumber = trip.tripNumber,
                amountEtb = normalizedAmount,
                paymentMethod = PaymentMethod.TELEBIRR.name,
                source = TransactionSource.MANUAL_TELEBIRR.name,
                telebirrTxId = normalizedTxId,
                passengerName = passengerName.trim(),
                passengerPhone = passengerPhone.trim(),
                note = note.trim(),
                timestamp = timestamp,
                dayKey = dayKey,
                isImmutable = false,
            )
            val id = transactionDao.insert(entity)
            applyTripFinancialDeltaInTx(
                tripId = trip.id,
                dayKey = dayKey,
                deltaTelebirrEtb = normalizedAmount,
                deltaTelebirrCount = 1,
                deltaCashEtb = 0.0,
                deltaCashCount = 0,
                timestamp = timestamp,
            )
            recordAggregateDeltaInTx(
                dayKey = dayKey,
                deltaTelebirrEtb = normalizedAmount,
                deltaTelebirrCount = 1,
                deltaCashEtb = 0.0,
                deltaCashCount = 0,
                deltaTripCount = 0,
                timestamp = timestamp,
            )
            pruneDayToLimitInTx(dayKey, timestamp)
            entity.copy(id = id).toDomain()
        }
    }

    suspend fun updateManualCashTransaction(
        transactionId: Long,
        newAmountEtb: Double,
        newNote: String,
        passengerName: String? = null,
        passengerPhone: String? = null,
    ) = updateManualTransaction(
        transactionId = transactionId,
        newAmountEtb = newAmountEtb,
        newNote = newNote,
        passengerName = passengerName,
        passengerPhone = passengerPhone,
    )

    suspend fun updateManualTransaction(
        transactionId: Long,
        newAmountEtb: Double,
        newNote: String,
        passengerName: String? = null,
        passengerPhone: String? = null,
        newTimestamp: Long? = null,
        newTelebirrTxId: String? = null,
    ) {
        require(newAmountEtb > 0.0) { "Amount must be positive" }
        val normalizedAmount = kotlin.math.round(newAmountEtb * 100.0) / 100.0
        ensureInitialized()
        val threshold = settingsDao.getSettings()?.telebirrThresholdEtb
            ?: AppSettings.DEFAULT_TELEBIRR_THRESHOLD_ETB

        db.withTransaction {
            val existing = transactionDao.getById(transactionId)
                ?: throw IllegalArgumentException("Transaction not found")
            if (existing.isImmutable || existing.source == TransactionSource.AUTO_TELEBIRR.name) {
                throw IllegalStateException("Auto-detected Telebirr transactions cannot be modified")
            }

            val isTelebirr = existing.paymentMethod == PaymentMethod.TELEBIRR.name
            if (isTelebirr && normalizedAmount >= threshold) {
                throw ThresholdExceededException(threshold)
            }

            val resolvedTxId = if (isTelebirr) {
                val candidate = if (newTelebirrTxId != null) {
                    newTelebirrTxId.trim().uppercase().takeIf { it.isNotEmpty() }
                } else {
                    existing.telebirrTxId
                }
                if (candidate != null && candidate != existing.telebirrTxId &&
                    (seenTelebirrDao.exists(candidate) || transactionDao.existsByTelebirrTxId(candidate))
                ) {
                    throw DuplicateTransactionIdException(candidate)
                }
                candidate
            } else {
                existing.telebirrTxId
            }

            val resolvedTimestamp = newTimestamp ?: existing.timestamp
            val newDayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(resolvedTimestamp)
            val updatedEntity = existing.copy(
                amountEtb = normalizedAmount,
                passengerName = passengerName?.trim() ?: existing.passengerName,
                passengerPhone = passengerPhone?.trim() ?: existing.passengerPhone,
                note = newNote.trim(),
                timestamp = resolvedTimestamp,
                dayKey = newDayKey,
                telebirrTxId = resolvedTxId,
            )
            transactionDao.update(updatedEntity)

            val now = System.currentTimeMillis()
            val deltaAmount = normalizedAmount - existing.amountEtb
            applyTripFinancialDeltaInTx(
                tripId = existing.tripId,
                dayKey = existing.dayKey,
                deltaTelebirrEtb = if (isTelebirr) deltaAmount else 0.0,
                deltaTelebirrCount = 0,
                deltaCashEtb = if (!isTelebirr) deltaAmount else 0.0,
                deltaCashCount = 0,
                timestamp = now,
            )

            if (newDayKey == existing.dayKey) {
                recordAggregateDeltaInTx(
                    dayKey = existing.dayKey,
                    deltaTelebirrEtb = if (isTelebirr) deltaAmount else 0.0,
                    deltaTelebirrCount = 0,
                    deltaCashEtb = if (!isTelebirr) deltaAmount else 0.0,
                    deltaCashCount = 0,
                    deltaTripCount = 0,
                    timestamp = now,
                )
            } else {
                recordAggregateDeltaInTx(
                    dayKey = existing.dayKey,
                    deltaTelebirrEtb = if (isTelebirr) -existing.amountEtb else 0.0,
                    deltaTelebirrCount = if (isTelebirr) -1 else 0,
                    deltaCashEtb = if (!isTelebirr) -existing.amountEtb else 0.0,
                    deltaCashCount = if (!isTelebirr) -1 else 0,
                    deltaTripCount = 0,
                    timestamp = now,
                )
                recordAggregateDeltaInTx(
                    dayKey = newDayKey,
                    deltaTelebirrEtb = if (isTelebirr) normalizedAmount else 0.0,
                    deltaTelebirrCount = if (isTelebirr) 1 else 0,
                    deltaCashEtb = if (!isTelebirr) normalizedAmount else 0.0,
                    deltaCashCount = if (!isTelebirr) 1 else 0,
                    deltaTripCount = 0,
                    timestamp = now,
                )
            }
        }
    }

    suspend fun deleteManualCashTransaction(transactionId: Long) =
        deleteManualTransaction(transactionId)

    suspend fun deleteManualTransaction(transactionId: Long) {
        db.withTransaction {
            val existing = transactionDao.getById(transactionId)
                ?: throw IllegalArgumentException("Transaction not found")
            if (existing.isImmutable || existing.source == TransactionSource.AUTO_TELEBIRR.name) {
                throw IllegalStateException("Auto-detected Telebirr transactions cannot be deleted")
            }
            val isTelebirr = existing.paymentMethod == PaymentMethod.TELEBIRR.name
            val now = System.currentTimeMillis()
            transactionDao.deleteById(transactionId)
            applyTripFinancialDeltaInTx(
                tripId = existing.tripId,
                dayKey = existing.dayKey,
                deltaTelebirrEtb = if (isTelebirr) -existing.amountEtb else 0.0,
                deltaTelebirrCount = if (isTelebirr) -1 else 0,
                deltaCashEtb = if (!isTelebirr) -existing.amountEtb else 0.0,
                deltaCashCount = if (!isTelebirr) -1 else 0,
                timestamp = now,
            )
            recordAggregateDeltaInTx(
                dayKey = existing.dayKey,
                deltaTelebirrEtb = if (isTelebirr) -existing.amountEtb else 0.0,
                deltaTelebirrCount = if (isTelebirr) -1 else 0,
                deltaCashEtb = if (!isTelebirr) -existing.amountEtb else 0.0,
                deltaCashCount = if (!isTelebirr) -1 else 0,
                deltaTripCount = 0,
                timestamp = now,
            )
        }
    }

    suspend fun ingestTelebirrSmsWithResult(
        sender: String?,
        body: String?,
        receivedAtMillis: Long = System.currentTimeMillis(),
    ): SmsIngestOutcome {
        ensureInitialized()
        val threshold = settingsDao.getSettings()?.telebirrThresholdEtb
            ?: AppSettings.DEFAULT_TELEBIRR_THRESHOLD_ETB
        return when (
            val parseResult = TelebirrNotificationParser.parseSmsWithResult(
                sender = sender,
                body = body,
                thresholdEtb = threshold,
            )
        ) {
            is com.example.domain.telebirr.TelebirrParseResult.Rejected -> {
                SmsIngestOutcome.Rejected(parseResult.reason)
            }

            is com.example.domain.telebirr.TelebirrParseResult.Accepted -> {
                val parsed = parseResult.payment
                val saved = persistAutoTelebirrPayment(
                    transactionId = parsed.transactionId,
                    amountEtb = parsed.amountEtb,
                    senderName = parsed.senderName,
                    senderPhone = parsed.senderPhone,
                    timestamp = parsed.originalTimestampMillis ?: receivedAtMillis,
                )
                if (saved != null) {
                    SmsIngestOutcome.Saved(saved)
                } else {
                    SmsIngestOutcome.Duplicate
                }
            }
        }
    }

    suspend fun ingestTelebirrSms(
        sender: String?,
        body: String?,
        receivedAtMillis: Long = System.currentTimeMillis(),
    ): TransactionRecord? {
        return (ingestTelebirrSmsWithResult(sender, body, receivedAtMillis) as? SmsIngestOutcome.Saved)?.transaction
    }

    suspend fun ingestTelebirrNotification(
        packageName: String?,
        title: String?,
        text: String?,
        timestamp: Long = System.currentTimeMillis(),
    ): TransactionRecord? {
        ensureInitialized()
        val threshold = settingsDao.getSettings()?.telebirrThresholdEtb
            ?: AppSettings.DEFAULT_TELEBIRR_THRESHOLD_ETB
        val parsed = TelebirrNotificationParser.parseIfQualifies(
            packageName = packageName,
            title = title,
            text = text,
            thresholdEtb = threshold,
        ) ?: return null
        return persistAutoTelebirrPayment(
            transactionId = parsed.transactionId,
            amountEtb = parsed.amountEtb,
            senderName = parsed.senderName,
            senderPhone = parsed.senderPhone,
            timestamp = parsed.originalTimestampMillis ?: timestamp,
        )
    }

    private suspend fun persistAutoTelebirrPayment(
        transactionId: String,
        amountEtb: Double,
        senderName: String?,
        senderPhone: String?,
        timestamp: Long,
    ): TransactionRecord? {
        return db.withTransaction {
            if (seenTelebirrDao.exists(transactionId) ||
                transactionDao.existsByTelebirrTxId(transactionId)
            ) {
                return@withTransaction null
            }

            seenTelebirrDao.insert(
                SeenTelebirrTxEntity(
                    txId = transactionId,
                    firstSeenAt = timestamp,
                    amountEtb = amountEtb,
                )
            )

            val dayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(timestamp)
            val trip = ensureActiveTripForDayInTx(dayKey, timestamp)
            val entity = TransactionEntity(
                tripId = trip.id,
                tripNumber = trip.tripNumber,
                amountEtb = amountEtb,
                paymentMethod = PaymentMethod.TELEBIRR.name,
                source = TransactionSource.AUTO_TELEBIRR.name,
                telebirrTxId = transactionId,
                passengerName = senderName?.trim() ?: "",
                passengerPhone = senderPhone?.trim() ?: "",
                note = "",
                timestamp = timestamp,
                dayKey = dayKey,
                isImmutable = true,
            )
            val id = transactionDao.insert(entity)
            applyTripFinancialDeltaInTx(
                tripId = trip.id,
                dayKey = dayKey,
                deltaTelebirrEtb = amountEtb,
                deltaTelebirrCount = 1,
                deltaCashEtb = 0.0,
                deltaCashCount = 0,
                timestamp = timestamp,
            )
            recordAggregateDeltaInTx(
                dayKey = dayKey,
                deltaTelebirrEtb = amountEtb,
                deltaTelebirrCount = 1,
                deltaCashEtb = 0.0,
                deltaCashCount = 0,
                deltaTripCount = 0,
                timestamp = timestamp,
            )
            pruneDayToLimitInTx(dayKey, timestamp)
            entity.copy(id = id).toDomain()
        }
    }

    /**
     * Silently performs midnight trip closure (Africa/Addis_Ababa), ensures daily report summaries
     * exist for all recorded days, and prunes detailed history beyond 50 records per day.
     */
    suspend fun runDailyRetentionSweep(now: Long = System.currentTimeMillis()): Int {
        ensureInitialized()
        val currentDayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(now)
        return db.withTransaction {
            closeExpiredTripsInTx(currentDayKey)
            val activityDays = (transactionDao.getDistinctDayKeys() + tripDao.getDistinctDayKeys()).distinct()
            var totalPruned = 0
            for (dayKey in activityDays) {
                ensureAggregateExistsForDayInTx(dayKey, now)
                totalPruned += pruneDayToLimitInTx(dayKey, now)
            }
            val currentSettings = settingsDao.getSettings()
            if (currentSettings != null) {
                settingsDao.upsertSettings(currentSettings.copy(lastReportSweepDayKey = currentDayKey))
            }
            totalPruned
        }
    }

    suspend fun runMidnightCatchUpIfNeeded(now: Long = System.currentTimeMillis()): Boolean {
        ensureInitialized()
        val currentDayKey = EthiopicCalendarConverter.dayKeyFromTimestamp(now)
        val settings = settingsDao.getSettings()
        val hasExpiredActiveTrip = tripDao.getActiveTrips().any { it.dayKey < currentDayKey }
        if (settings?.lastReportSweepDayKey != currentDayKey || hasExpiredActiveTrip) {
            runDailyRetentionSweep(now)
            return true
        }
        return false
    }

    suspend fun enableReportProtection(
        pin: String,
        biometricEnabled: Boolean,
    ): String = withContext(Dispatchers.Default) {
        require(pin.length >= 4) { "PIN must be at least 4 characters" }
        val recoveryCode = CryptoManager.generateRecoveryCode()
        val reportKey = CryptoManager.generateRandomAesKey()
        val rsaPair = CryptoManager.generateRsaKeyPair()
        val epochId = UUID.randomUUID().toString()

        val pinSalt = CryptoManager.generateSalt()
        val pinKek = CryptoManager.deriveKeyFromSecret(pin, pinSalt)
        val wrappedByPin = CryptoManager.encryptAesGcm(reportKey.encoded, pinKek)

        val recoverySalt = CryptoManager.generateSalt()
        val recoveryKek = CryptoManager.deriveKeyFromSecret(
            CryptoManager.normalizeRecoveryCode(recoveryCode),
            recoverySalt,
        )
        val wrappedByRecovery = CryptoManager.encryptAesGcm(reportKey.encoded, recoveryKek)

        val wrappedRsaPrivate = CryptoManager.encryptAesGcm(rsaPair.private.encoded, reportKey)
        val rsaPublicBase64 = CryptoManager.encodeRsaPublicKey(rsaPair.public)

        val keystoreWrapped = try {
            keystoreManager.wrapWithKeystore(AndroidKeystoreManager.REPORT_KEY_ALIAS, reportKey.encoded)
        } catch (_: Exception) {
            null
        }

        db.withTransaction {
            val existingAggs = dailyAggregateDao.getAll()
            for (agg in existingAggs) {
                if (!agg.isProtected) {
                    val sealed = encryptAggregatePayload(
                        telebirrAmountEtb = agg.telebirrAmountEtb,
                        telebirrCount = agg.telebirrCount,
                        cashAmountEtb = agg.cashAmountEtb,
                        cashCount = agg.cashCount,
                        tripCount = agg.tripCount,
                        publicKey = rsaPair.public,
                    )
                    dailyAggregateDao.upsert(
                        agg.copy(
                            telebirrAmountEtb = 0.0,
                            telebirrCount = 0,
                            cashAmountEtb = 0.0,
                            cashCount = 0,
                            tripCount = 0,
                            isProtected = true,
                            securityEpochId = epochId,
                            sealedPayloadBase64 = sealed,
                        )
                    )
                }
            }
            val existingTrips = tripDao.getAllTrips()
            for (trip in existingTrips) {
                if (!trip.isProtected) {
                    val sealedTrip = encryptTripPayload(
                        telebirrAmountEtb = trip.telebirrAmountEtb,
                        telebirrCount = trip.telebirrCount,
                        cashAmountEtb = trip.cashAmountEtb,
                        cashCount = trip.cashCount,
                        publicKey = rsaPair.public,
                    )
                    tripDao.updateTrip(
                        trip.copy(
                            telebirrAmountEtb = 0.0,
                            telebirrCount = 0,
                            cashAmountEtb = 0.0,
                            cashCount = 0,
                            isProtected = true,
                            securityEpochId = epochId,
                            sealedPayloadBase64 = sealedTrip,
                        )
                    )
                }
            }
            securityDao.upsertConfig(
                SecurityConfigEntity(
                    id = 1,
                    isEnabled = true,
                    biometricEnabled = biometricEnabled,
                    securityEpochId = epochId,
                    pinSaltBase64 = CryptoManager.encodeBase64(pinSalt),
                    wrappedKeyByPinBase64 = CryptoManager.encodeBase64(wrappedByPin),
                    recoverySaltBase64 = CryptoManager.encodeBase64(recoverySalt),
                    wrappedKeyByRecoveryBase64 = CryptoManager.encodeBase64(wrappedByRecovery),
                    rsaPublicKeyBase64 = rsaPublicBase64,
                    wrappedRsaPrivateKeyBase64 = CryptoManager.encodeBase64(wrappedRsaPrivate),
                    keystoreWrappedKeyBase64 = keystoreWrapped?.let { CryptoManager.encodeBase64(it.ciphertext) },
                    keystoreIvBase64 = keystoreWrapped?.let { CryptoManager.encodeBase64(it.iv) },
                )
            )
        }

        sessionReportKey.value = reportKey
        sessionPrivateKey.value = rsaPair.private
        recoveryCode
    }

    suspend fun changeReportPin(currentPin: String, newPin: String): Boolean = withContext(Dispatchers.Default) {
        if (newPin.length < 4) return@withContext false
        val config = securityDao.getConfig() ?: return@withContext false
        if (!config.isEnabled) return@withContext false
        val saltB64 = config.pinSaltBase64 ?: return@withContext false
        val wrappedB64 = config.wrappedKeyByPinBase64 ?: return@withContext false
        val wrappedPrivateB64 = config.wrappedRsaPrivateKeyBase64 ?: return@withContext false

        return@withContext try {
            val currentKek = CryptoManager.deriveKeyFromSecret(currentPin, CryptoManager.decodeBase64(saltB64))
            val reportKeyBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedB64), currentKek)
            val reportKey = CryptoManager.aesKeyFromBytes(reportKeyBytes)
            val privateBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedPrivateB64), reportKey)
            val privateKey = CryptoManager.decodeRsaPrivateKey(privateBytes)

            val newSalt = CryptoManager.generateSalt()
            val newKek = CryptoManager.deriveKeyFromSecret(newPin, newSalt)
            val newWrapped = CryptoManager.encryptAesGcm(reportKeyBytes, newKek)

            securityDao.upsertConfig(
                config.copy(
                    pinSaltBase64 = CryptoManager.encodeBase64(newSalt),
                    wrappedKeyByPinBase64 = CryptoManager.encodeBase64(newWrapped),
                )
            )
            sessionReportKey.value = reportKey
            sessionPrivateKey.value = privateKey
            foldPendingDeltasIntoAggregates(config, privateKey)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun regenerateRecoveryCode(currentPin: String): String? = withContext(Dispatchers.Default) {
        val config = securityDao.getConfig() ?: return@withContext null
        if (!config.isEnabled) return@withContext null
        val saltB64 = config.pinSaltBase64 ?: return@withContext null
        val wrappedB64 = config.wrappedKeyByPinBase64 ?: return@withContext null

        return@withContext try {
            val pinKek = CryptoManager.deriveKeyFromSecret(currentPin, CryptoManager.decodeBase64(saltB64))
            val reportKeyBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedB64), pinKek)

            val newRecoveryCode = CryptoManager.generateRecoveryCode()
            val newRecoverySalt = CryptoManager.generateSalt()
            val newRecoveryKek = CryptoManager.deriveKeyFromSecret(
                CryptoManager.normalizeRecoveryCode(newRecoveryCode),
                newRecoverySalt,
            )
            val newWrappedRecovery = CryptoManager.encryptAesGcm(reportKeyBytes, newRecoveryKek)

            securityDao.upsertConfig(
                config.copy(
                    recoverySaltBase64 = CryptoManager.encodeBase64(newRecoverySalt),
                    wrappedKeyByRecoveryBase64 = CryptoManager.encodeBase64(newWrappedRecovery),
                )
            )
            newRecoveryCode
        } catch (_: Exception) {
            null
        }
    }

    suspend fun unlockWithPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        val config = securityDao.getConfig() ?: return@withContext false
        if (!config.isEnabled) return@withContext true
        val saltB64 = config.pinSaltBase64 ?: return@withContext false
        val wrappedB64 = config.wrappedKeyByPinBase64 ?: return@withContext false
        val wrappedPrivateB64 = config.wrappedRsaPrivateKeyBase64 ?: return@withContext false

        return@withContext try {
            val pinKek = CryptoManager.deriveKeyFromSecret(pin, CryptoManager.decodeBase64(saltB64))
            val reportKeyBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedB64), pinKek)
            val reportKey = CryptoManager.aesKeyFromBytes(reportKeyBytes)
            val privateBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedPrivateB64), reportKey)
            val privateKey = CryptoManager.decodeRsaPrivateKey(privateBytes)
            sessionReportKey.value = reportKey
            sessionPrivateKey.value = privateKey
            foldPendingDeltasIntoAggregates(config, privateKey)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun unlockWithRecoveryCode(recoveryCode: String): Boolean = withContext(Dispatchers.Default) {
        val config = securityDao.getConfig() ?: return@withContext false
        if (!config.isEnabled) return@withContext true
        val saltB64 = config.recoverySaltBase64 ?: return@withContext false
        val wrappedB64 = config.wrappedKeyByRecoveryBase64 ?: return@withContext false
        val wrappedPrivateB64 = config.wrappedRsaPrivateKeyBase64 ?: return@withContext false

        return@withContext try {
            val normalized = CryptoManager.normalizeRecoveryCode(recoveryCode)
            val kek = CryptoManager.deriveKeyFromSecret(normalized, CryptoManager.decodeBase64(saltB64))
            val reportKeyBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedB64), kek)
            val reportKey = CryptoManager.aesKeyFromBytes(reportKeyBytes)
            val privateBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedPrivateB64), reportKey)
            val privateKey = CryptoManager.decodeRsaPrivateKey(privateBytes)
            sessionReportKey.value = reportKey
            sessionPrivateKey.value = privateKey
            foldPendingDeltasIntoAggregates(config, privateKey)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun recoverWithRecoveryCodeAndSetNewPin(
        recoveryCode: String,
        newPin: String,
    ): Boolean = withContext(Dispatchers.Default) {
        if (newPin.length < 4) return@withContext false
        val config = securityDao.getConfig() ?: return@withContext false
        if (!config.isEnabled) return@withContext false
        val saltB64 = config.recoverySaltBase64 ?: return@withContext false
        val wrappedB64 = config.wrappedKeyByRecoveryBase64 ?: return@withContext false
        val wrappedPrivateB64 = config.wrappedRsaPrivateKeyBase64 ?: return@withContext false

        return@withContext try {
            val normalized = CryptoManager.normalizeRecoveryCode(recoveryCode)
            val recoveryKek = CryptoManager.deriveKeyFromSecret(normalized, CryptoManager.decodeBase64(saltB64))
            val reportKeyBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedB64), recoveryKek)
            val reportKey = CryptoManager.aesKeyFromBytes(reportKeyBytes)
            val privateBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedPrivateB64), reportKey)
            val privateKey = CryptoManager.decodeRsaPrivateKey(privateBytes)

            val newPinSalt = CryptoManager.generateSalt()
            val newPinKek = CryptoManager.deriveKeyFromSecret(newPin, newPinSalt)
            val newWrappedByPin = CryptoManager.encryptAesGcm(reportKeyBytes, newPinKek)

            securityDao.upsertConfig(
                config.copy(
                    pinSaltBase64 = CryptoManager.encodeBase64(newPinSalt),
                    wrappedKeyByPinBase64 = CryptoManager.encodeBase64(newWrappedByPin),
                )
            )

            sessionReportKey.value = reportKey
            sessionPrivateKey.value = privateKey
            foldPendingDeltasIntoAggregates(config, privateKey)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun unlockAfterBiometricSuccess(): Boolean = withContext(Dispatchers.Default) {
        val config = securityDao.getConfig() ?: return@withContext false
        if (!config.isEnabled || !config.biometricEnabled) return@withContext false
        val wrappedB64 = config.keystoreWrappedKeyBase64 ?: return@withContext false
        val ivB64 = config.keystoreIvBase64 ?: return@withContext false
        val wrappedPrivateB64 = config.wrappedRsaPrivateKeyBase64 ?: return@withContext false

        return@withContext try {
            val payload = KeystoreWrappedPayload(
                ciphertext = CryptoManager.decodeBase64(wrappedB64),
                iv = CryptoManager.decodeBase64(ivB64),
            )
            val reportKeyBytes = keystoreManager.unwrapWithKeystore(
                AndroidKeystoreManager.REPORT_KEY_ALIAS,
                payload,
            ) ?: return@withContext false
            val reportKey = CryptoManager.aesKeyFromBytes(reportKeyBytes)
            val privateBytes = CryptoManager.decryptAesGcm(CryptoManager.decodeBase64(wrappedPrivateB64), reportKey)
            val privateKey = CryptoManager.decodeRsaPrivateKey(privateBytes)
            sessionReportKey.value = reportKey
            sessionPrivateKey.value = privateKey
            foldPendingDeltasIntoAggregates(config, privateKey)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun lockReports() {
        sessionPrivateKey.value = null
        sessionReportKey.value = null
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        val config = securityDao.getConfig() ?: return
        if (!config.isEnabled) return
        securityDao.upsertConfig(config.copy(biometricEnabled = enabled))
    }

    suspend fun disableReportProtection(): Boolean = withContext(Dispatchers.Default) {
        val config = securityDao.getConfig() ?: return@withContext true
        if (!config.isEnabled) return@withContext true
        val privateKey = sessionPrivateKey.value ?: return@withContext false
        val epochId = config.securityEpochId

        db.withTransaction {
            if (epochId != null) {
                foldPendingDeltasInTx(epochId, null, privateKey)
            }
            val aggs = dailyAggregateDao.getAll()
            for (agg in aggs) {
                if (agg.isProtected && agg.securityEpochId == epochId && agg.sealedPayloadBase64 != null) {
                    val plain = decryptAggregatePayload(agg.sealedPayloadBase64, privateKey)
                    dailyAggregateDao.upsert(
                        agg.copy(
                            telebirrAmountEtb = plain.telebirrAmountEtb,
                            telebirrCount = plain.telebirrCount,
                            cashAmountEtb = plain.cashAmountEtb,
                            cashCount = plain.cashCount,
                            tripCount = plain.tripCount,
                            isProtected = false,
                            securityEpochId = null,
                            sealedPayloadBase64 = null,
                        )
                    )
                }
            }
            val trips = tripDao.getAllTrips()
            for (trip in trips) {
                if (trip.isProtected && trip.securityEpochId == epochId && trip.sealedPayloadBase64 != null) {
                    val plain = decryptTripPayload(trip.sealedPayloadBase64, privateKey)
                    tripDao.updateTrip(
                        trip.copy(
                            telebirrAmountEtb = plain.telebirrAmountEtb,
                            telebirrCount = plain.telebirrCount,
                            cashAmountEtb = plain.cashAmountEtb,
                            cashCount = plain.cashCount,
                            isProtected = false,
                            securityEpochId = null,
                            sealedPayloadBase64 = null,
                        )
                    )
                }
            }
            sealedDeltaDao.deleteAll()
            securityDao.upsertConfig(emptySecurityConfig())
        }
        keystoreManager.deleteKey(AndroidKeystoreManager.REPORT_KEY_ALIAS)
        sessionPrivateKey.value = null
        sessionReportKey.value = null
        true
    }

    /**
     * When both PIN and Recovery Code are lost, resets security and makes all
     * previously protected report summaries (daily, weekly, monthly, yearly, and trip financials)
     * permanently inaccessible by destroying all wrapping keys and purging protected payloads.
     */
    suspend fun resetLostSecurity() {
        keystoreManager.deleteKey(AndroidKeystoreManager.REPORT_KEY_ALIAS)
        sessionPrivateKey.value = null
        sessionReportKey.value = null
        db.withTransaction {
            sealedDeltaDao.deleteAll()
            dailyAggregateDao.deleteAllProtected()
            tripDao.redactAllProtectedFinancials()
            securityDao.upsertConfig(emptySecurityConfig())
        }
    }

    private suspend fun ensureActiveTripForDayInTx(dayKey: String, timestamp: Long): TripEntity {
        val active = tripDao.getActiveTrip()
        if (active != null && active.dayKey == dayKey) {
            return active
        }
        if (active != null) {
            closeActiveTripsRespectingMidnightInTx(dayKey, timestamp)
        }
        val nextNumber = tripDao.getMaxTripNumberForDay(dayKey) + 1
        val sec = securityDao.getConfig()
        val trip = createTripEntityInTx(
            tripNumber = nextNumber,
            label = "",
            timestamp = timestamp,
            dayKey = dayKey,
            sec = sec,
        )
        val id = tripDao.insertTrip(trip)
        recordAggregateDeltaInTx(
            dayKey = dayKey,
            deltaTelebirrEtb = 0.0,
            deltaTelebirrCount = 0,
            deltaCashEtb = 0.0,
            deltaCashCount = 0,
            deltaTripCount = 1,
            timestamp = timestamp,
        )
        return trip.copy(id = id)
    }

    private fun createTripEntityInTx(
        tripNumber: Int,
        label: String,
        timestamp: Long,
        dayKey: String,
        sec: SecurityConfigEntity?,
    ): TripEntity {
        return if (sec?.isEnabled == true && sec.securityEpochId != null && sec.rsaPublicKeyBase64 != null) {
            val publicKey = CryptoManager.decodeRsaPublicKey(sec.rsaPublicKeyBase64)
            val sealed = encryptTripPayload(0.0, 0, 0.0, 0, publicKey)
            TripEntity(
                tripNumber = tripNumber,
                label = label,
                startedAt = timestamp,
                endedAt = null,
                dayKey = dayKey,
                isActive = true,
                telebirrAmountEtb = 0.0,
                telebirrCount = 0,
                cashAmountEtb = 0.0,
                cashCount = 0,
                isProtected = true,
                securityEpochId = sec.securityEpochId,
                sealedPayloadBase64 = sealed,
            )
        } else {
            TripEntity(
                tripNumber = tripNumber,
                label = label,
                startedAt = timestamp,
                endedAt = null,
                dayKey = dayKey,
                isActive = true,
            )
        }
    }

    private suspend fun applyTripFinancialDeltaInTx(
        tripId: Long,
        dayKey: String,
        deltaTelebirrEtb: Double,
        deltaTelebirrCount: Int,
        deltaCashEtb: Double,
        deltaCashCount: Int,
        timestamp: Long,
    ) {
        val sec = securityDao.getConfig()
        if (sec?.isEnabled == true && sec.securityEpochId != null && sec.rsaPublicKeyBase64 != null) {
            val publicKey = CryptoManager.decodeRsaPublicKey(sec.rsaPublicKeyBase64)
            val sealedDelta = encryptDeltaPayload(
                deltaTelebirrAmountEtb = deltaTelebirrEtb,
                deltaTelebirrCount = deltaTelebirrCount,
                deltaCashAmountEtb = deltaCashEtb,
                deltaCashCount = deltaCashCount,
                deltaTripCount = 0,
                publicKey = publicKey,
            )
            sealedDeltaDao.insert(
                SealedReportDeltaEntity(
                    dayKey = dayKey,
                    tripId = tripId,
                    securityEpochId = sec.securityEpochId,
                    sealedPayloadBase64 = sealedDelta,
                    createdAt = timestamp,
                )
            )
            return
        }
        tripDao.applyDeltaToTrip(
            tripId = tripId,
            deltaTelebirrEtb = deltaTelebirrEtb,
            deltaTelebirrCount = deltaTelebirrCount,
            deltaCashEtb = deltaCashEtb,
            deltaCashCount = deltaCashCount,
        )
    }

    private suspend fun closeExpiredTripsInTx(currentDayKey: String) {
        val activeTrips = tripDao.getActiveTrips()
        for (trip in activeTrips) {
            if (trip.dayKey < currentDayKey) {
                val midnightEnd = EthiopicCalendarConverter.endOfDayInclusiveMillis(trip.dayKey)
                tripDao.closeTripById(trip.id, midnightEnd)
            }
        }
    }

    private suspend fun closeActiveTripsRespectingMidnightInTx(newTripDayKey: String, timestamp: Long) {
        val activeTrips = tripDao.getActiveTrips()
        for (trip in activeTrips) {
            val endedAt = if (trip.dayKey < newTripDayKey) {
                EthiopicCalendarConverter.endOfDayInclusiveMillis(trip.dayKey)
            } else {
                timestamp
            }
            tripDao.closeTripById(trip.id, endedAt)
        }
    }

    private suspend fun ensureAggregateExistsForDayInTx(dayKey: String, now: Long) {
        if (dailyAggregateDao.getByDayKey(dayKey) == null) {
            recordAggregateDeltaInTx(
                dayKey = dayKey,
                deltaTelebirrEtb = 0.0,
                deltaTelebirrCount = 0,
                deltaCashEtb = 0.0,
                deltaCashCount = 0,
                deltaTripCount = 0,
                timestamp = now,
            )
        }
    }

    private suspend fun recordAggregateDeltaInTx(
        dayKey: String,
        deltaTelebirrEtb: Double,
        deltaTelebirrCount: Int,
        deltaCashEtb: Double,
        deltaCashCount: Int,
        deltaTripCount: Int,
        timestamp: Long,
    ) {
        val sec = securityDao.getConfig()
        if (sec?.isEnabled == true && sec.securityEpochId != null && sec.rsaPublicKeyBase64 != null) {
            val publicKey = CryptoManager.decodeRsaPublicKey(sec.rsaPublicKeyBase64)
            val sealedDelta = encryptDeltaPayload(
                deltaTelebirrAmountEtb = deltaTelebirrEtb,
                deltaTelebirrCount = deltaTelebirrCount,
                deltaCashAmountEtb = deltaCashEtb,
                deltaCashCount = deltaCashCount,
                deltaTripCount = deltaTripCount,
                publicKey = publicKey,
            )
            sealedDeltaDao.insert(
                SealedReportDeltaEntity(
                    dayKey = dayKey,
                    tripId = null,
                    securityEpochId = sec.securityEpochId,
                    sealedPayloadBase64 = sealedDelta,
                    createdAt = timestamp,
                )
            )
            return
        }

        val existing = dailyAggregateDao.getByDayKey(dayKey)
        val updated = if (existing == null || existing.isProtected) {
            DailyAggregateEntity(
                dayKey = dayKey,
                telebirrAmountEtb = maxOf(0.0, deltaTelebirrEtb),
                telebirrCount = maxOf(0, deltaTelebirrCount),
                cashAmountEtb = maxOf(0.0, deltaCashEtb),
                cashCount = maxOf(0, deltaCashCount),
                tripCount = maxOf(0, deltaTripCount),
                prunedCount = 0,
                isProtected = false,
                securityEpochId = null,
                sealedPayloadBase64 = null,
                updatedAt = timestamp,
            )
        } else {
            existing.copy(
                telebirrAmountEtb = maxOf(0.0, existing.telebirrAmountEtb + deltaTelebirrEtb),
                telebirrCount = maxOf(0, existing.telebirrCount + deltaTelebirrCount),
                cashAmountEtb = maxOf(0.0, existing.cashAmountEtb + deltaCashEtb),
                cashCount = maxOf(0, existing.cashCount + deltaCashCount),
                tripCount = maxOf(0, existing.tripCount + deltaTripCount),
                updatedAt = timestamp,
            )
        }
        dailyAggregateDao.upsert(updated)
    }

    private suspend fun pruneDayToLimitInTx(dayKey: String, now: Long): Int {
        val count = transactionDao.countForDay(dayKey)
        if (count <= MAX_DETAILS_PER_DAY) return 0
        val deleted = transactionDao.pruneExcessForDay(dayKey, MAX_DETAILS_PER_DAY)
        if (deleted > 0) {
            val existing = dailyAggregateDao.getByDayKey(dayKey)
            if (existing != null) {
                dailyAggregateDao.upsert(
                    existing.copy(
                        prunedCount = existing.prunedCount + deleted,
                        updatedAt = now,
                    )
                )
            }
        }
        return deleted
    }

    private suspend fun foldPendingDeltasIntoAggregates(
        config: SecurityConfigEntity,
        privateKey: PrivateKey,
    ) {
        val epochId = config.securityEpochId ?: return
        val publicKey = config.rsaPublicKeyBase64?.let { CryptoManager.decodeRsaPublicKey(it) }
        db.withTransaction {
            foldPendingDeltasInTx(epochId, publicKey, privateKey)
        }
    }

    private suspend fun foldPendingDeltasInTx(
        epochId: String,
        publicKey: PublicKey?,
        privateKey: PrivateKey,
    ) {
        val deltas = sealedDeltaDao.getForEpoch(epochId)
        if (deltas.isEmpty()) return

        val dailyDeltas = deltas.filter { it.tripId == null }
        val tripDeltas = deltas.filter { it.tripId != null }

        val byDay = dailyDeltas.groupBy { it.dayKey }
        val now = System.currentTimeMillis()
        for ((dayKey, dayDeltas) in byDay) {
            val existing = dailyAggregateDao.getByDayKey(dayKey)
            var tbAmt = 0.0
            var tbCnt = 0
            var cashAmt = 0.0
            var cashCnt = 0
            var trips = 0
            var pruned = 0

            if (existing != null) {
                pruned = existing.prunedCount
                if (existing.isProtected && existing.securityEpochId == epochId && existing.sealedPayloadBase64 != null) {
                    val dec = decryptAggregatePayload(existing.sealedPayloadBase64, privateKey)
                    tbAmt += dec.telebirrAmountEtb
                    tbCnt += dec.telebirrCount
                    cashAmt += dec.cashAmountEtb
                    cashCnt += dec.cashCount
                    trips += dec.tripCount
                } else if (!existing.isProtected) {
                    tbAmt += existing.telebirrAmountEtb
                    tbCnt += existing.telebirrCount
                    cashAmt += existing.cashAmountEtb
                    cashCnt += existing.cashCount
                    trips += existing.tripCount
                }
            }

            for (d in dayDeltas) {
                val dec = decryptDeltaPayload(d.sealedPayloadBase64, privateKey)
                tbAmt += dec.deltaTelebirrAmountEtb
                tbCnt += dec.deltaTelebirrCount
                cashAmt += dec.deltaCashAmountEtb
                cashCnt += dec.deltaCashCount
                trips += dec.deltaTripCount
            }

            if (publicKey != null) {
                val reSealed = encryptAggregatePayload(
                    telebirrAmountEtb = maxOf(0.0, tbAmt),
                    telebirrCount = maxOf(0, tbCnt),
                    cashAmountEtb = maxOf(0.0, cashAmt),
                    cashCount = maxOf(0, cashCnt),
                    tripCount = maxOf(0, trips),
                    publicKey = publicKey,
                )
                dailyAggregateDao.upsert(
                    DailyAggregateEntity(
                        dayKey = dayKey,
                        telebirrAmountEtb = 0.0,
                        telebirrCount = 0,
                        cashAmountEtb = 0.0,
                        cashCount = 0,
                        tripCount = 0,
                        prunedCount = pruned,
                        isProtected = true,
                        securityEpochId = epochId,
                        sealedPayloadBase64 = reSealed,
                        updatedAt = now,
                    )
                )
            } else {
                dailyAggregateDao.upsert(
                    DailyAggregateEntity(
                        dayKey = dayKey,
                        telebirrAmountEtb = maxOf(0.0, tbAmt),
                        telebirrCount = maxOf(0, tbCnt),
                        cashAmountEtb = maxOf(0.0, cashAmt),
                        cashCount = maxOf(0, cashCnt),
                        tripCount = maxOf(0, trips),
                        prunedCount = pruned,
                        isProtected = false,
                        securityEpochId = null,
                        sealedPayloadBase64 = null,
                        updatedAt = now,
                    )
                )
            }
        }

        val byTrip = tripDeltas.groupBy { it.tripId!! }
        for ((tripId, tDeltas) in byTrip) {
            val trip = tripDao.getTripById(tripId) ?: continue
            var tbAmt = 0.0
            var tbCnt = 0
            var cashAmt = 0.0
            var cashCnt = 0

            if (trip.isProtected && trip.securityEpochId == epochId && trip.sealedPayloadBase64 != null) {
                val dec = decryptTripPayload(trip.sealedPayloadBase64, privateKey)
                tbAmt += dec.telebirrAmountEtb
                tbCnt += dec.telebirrCount
                cashAmt += dec.cashAmountEtb
                cashCnt += dec.cashCount
            } else if (!trip.isProtected) {
                tbAmt += trip.telebirrAmountEtb
                tbCnt += trip.telebirrCount
                cashAmt += trip.cashAmountEtb
                cashCnt += trip.cashCount
            }

            for (d in tDeltas) {
                val dec = decryptDeltaPayload(d.sealedPayloadBase64, privateKey)
                tbAmt += dec.deltaTelebirrAmountEtb
                tbCnt += dec.deltaTelebirrCount
                cashAmt += dec.deltaCashAmountEtb
                cashCnt += dec.deltaCashCount
            }

            if (publicKey != null) {
                val reSealed = encryptTripPayload(
                    telebirrAmountEtb = maxOf(0.0, tbAmt),
                    telebirrCount = maxOf(0, tbCnt),
                    cashAmountEtb = maxOf(0.0, cashAmt),
                    cashCount = maxOf(0, cashCnt),
                    publicKey = publicKey,
                )
                tripDao.updateTrip(
                    trip.copy(
                        telebirrAmountEtb = 0.0,
                        telebirrCount = 0,
                        cashAmountEtb = 0.0,
                        cashCount = 0,
                        isProtected = true,
                        securityEpochId = epochId,
                        sealedPayloadBase64 = reSealed,
                    )
                )
            } else {
                tripDao.updateTrip(
                    trip.copy(
                        telebirrAmountEtb = maxOf(0.0, tbAmt),
                        telebirrCount = maxOf(0, tbCnt),
                        cashAmountEtb = maxOf(0.0, cashAmt),
                        cashCount = maxOf(0, cashCnt),
                        isProtected = false,
                        securityEpochId = null,
                        sealedPayloadBase64 = null,
                    )
                )
            }
        }

        sealedDeltaDao.deleteByIds(deltas.map { it.id })
    }

    private fun encryptAggregatePayload(
        telebirrAmountEtb: Double,
        telebirrCount: Int,
        cashAmountEtb: Double,
        cashCount: Int,
        tripCount: Int,
        publicKey: PublicKey,
    ): String {
        val json = JSONObject().apply {
            put("tbAmt", telebirrAmountEtb)
            put("tbCnt", telebirrCount)
            put("cashAmt", cashAmountEtb)
            put("cashCnt", cashCount)
            put("trips", tripCount)
        }.toString().toByteArray(StandardCharsets.UTF_8)
        return CryptoManager.sealWithRsaPublicKey(json, publicKey)
    }

    private fun decryptAggregatePayload(sealedBase64: String, privateKey: PrivateKey): DecodedAggregate {
        val bytes = CryptoManager.unsealWithRsaPrivateKey(sealedBase64, privateKey)
        val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
        return DecodedAggregate(
            telebirrAmountEtb = obj.optDouble("tbAmt", 0.0),
            telebirrCount = obj.optInt("tbCnt", 0),
            cashAmountEtb = obj.optDouble("cashAmt", 0.0),
            cashCount = obj.optInt("cashCnt", 0),
            tripCount = obj.optInt("trips", 0),
        )
    }

    private fun encryptTripPayload(
        telebirrAmountEtb: Double,
        telebirrCount: Int,
        cashAmountEtb: Double,
        cashCount: Int,
        publicKey: PublicKey,
    ): String {
        val json = JSONObject().apply {
            put("tbAmt", telebirrAmountEtb)
            put("tbCnt", telebirrCount)
            put("cashAmt", cashAmountEtb)
            put("cashCnt", cashCount)
        }.toString().toByteArray(StandardCharsets.UTF_8)
        return CryptoManager.sealWithRsaPublicKey(json, publicKey)
    }

    private fun decryptTripPayload(sealedBase64: String, privateKey: PrivateKey): DecodedTrip {
        val bytes = CryptoManager.unsealWithRsaPrivateKey(sealedBase64, privateKey)
        val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
        return DecodedTrip(
            telebirrAmountEtb = obj.optDouble("tbAmt", 0.0),
            telebirrCount = obj.optInt("tbCnt", 0),
            cashAmountEtb = obj.optDouble("cashAmt", 0.0),
            cashCount = obj.optInt("cashCnt", 0),
        )
    }

    private fun encryptDeltaPayload(
        deltaTelebirrAmountEtb: Double,
        deltaTelebirrCount: Int,
        deltaCashAmountEtb: Double,
        deltaCashCount: Int,
        deltaTripCount: Int,
        publicKey: PublicKey,
    ): String {
        val json = JSONObject().apply {
            put("dTbAmt", deltaTelebirrAmountEtb)
            put("dTbCnt", deltaTelebirrCount)
            put("dCashAmt", deltaCashAmountEtb)
            put("dCashCnt", deltaCashCount)
            put("dTrips", deltaTripCount)
        }.toString().toByteArray(StandardCharsets.UTF_8)
        return CryptoManager.sealWithRsaPublicKey(json, publicKey)
    }

    private fun decryptDeltaPayload(sealedBase64: String, privateKey: PrivateKey): DecodedDelta {
        val bytes = CryptoManager.unsealWithRsaPrivateKey(sealedBase64, privateKey)
        val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
        return DecodedDelta(
            deltaTelebirrAmountEtb = obj.optDouble("dTbAmt", 0.0),
            deltaTelebirrCount = obj.optInt("dTbCnt", 0),
            deltaCashAmountEtb = obj.optDouble("dCashAmt", 0.0),
            deltaCashCount = obj.optInt("dCashCnt", 0),
            deltaTripCount = obj.optInt("dTrips", 0),
        )
    }

    private fun emptySecurityConfig() = SecurityConfigEntity(
        id = 1,
        isEnabled = false,
        biometricEnabled = false,
        securityEpochId = null,
        pinSaltBase64 = null,
        wrappedKeyByPinBase64 = null,
        recoverySaltBase64 = null,
        wrappedKeyByRecoveryBase64 = null,
        rsaPublicKeyBase64 = null,
        wrappedRsaPrivateKeyBase64 = null,
        keystoreWrappedKeyBase64 = null,
        keystoreIvBase64 = null,
    )

    private fun AppSettingsEntity.toDomain() = AppSettings(
        language = AppLanguage.fromCode(languageCode),
        calendarSystem = CalendarSystem.fromName(calendarSystem),
        themeMode = AppThemeMode.fromName(themeMode),
        telebirrThresholdEtb = telebirrThresholdEtb,
        installationId = installationId,
        isActivated = isActivated,
        activatedAt = activatedAt,
        hasCompletedOnboarding = hasCompletedOnboarding,
        alertSoundEnabled = alertSoundEnabled,
        alertVibrationEnabled = alertVibrationEnabled,
        muteAllAlerts = muteAllAlerts,
    )

    private fun TripEntity.toPlainDomain(isFinancialAccessible: Boolean = !isProtected) = TripRecord(
        id = id,
        tripNumber = tripNumber,
        label = label,
        startedAt = startedAt,
        endedAt = endedAt,
        dayKey = dayKey,
        isActive = isActive,
        telebirrAmountEtb = if (isFinancialAccessible) telebirrAmountEtb else 0.0,
        telebirrCount = if (isFinancialAccessible) telebirrCount else 0,
        cashAmountEtb = if (isFinancialAccessible) cashAmountEtb else 0.0,
        cashCount = if (isFinancialAccessible) cashCount else 0,
        isFinancialAccessible = isFinancialAccessible,
    )

    private fun TripEntity.toRedactedDomain() = TripRecord(
        id = id,
        tripNumber = tripNumber,
        label = label,
        startedAt = startedAt,
        endedAt = endedAt,
        dayKey = dayKey,
        isActive = isActive,
        telebirrAmountEtb = 0.0,
        telebirrCount = 0,
        cashAmountEtb = 0.0,
        cashCount = 0,
        isFinancialAccessible = false,
    )

    private fun TransactionEntity.toDomain() = TransactionRecord(
        id = id,
        tripId = tripId,
        tripNumber = tripNumber,
        amountEtb = amountEtb,
        paymentMethod = PaymentMethod.valueOf(paymentMethod),
        source = TransactionSource.valueOf(source),
        telebirrTxId = telebirrTxId,
        passengerName = passengerName,
        passengerPhone = passengerPhone,
        note = note,
        timestamp = timestamp,
        dayKey = dayKey,
        isImmutable = isImmutable,
    )

    private data class DecodedAggregate(
        val telebirrAmountEtb: Double,
        val telebirrCount: Int,
        val cashAmountEtb: Double,
        val cashCount: Int,
        val tripCount: Int,
    )

    private data class DecodedTrip(
        val telebirrAmountEtb: Double,
        val telebirrCount: Int,
        val cashAmountEtb: Double,
        val cashCount: Int,
    )

    private data class DecodedDelta(
        val deltaTelebirrAmountEtb: Double,
        val deltaTelebirrCount: Int,
        val deltaCashAmountEtb: Double,
        val deltaCashCount: Int,
        val deltaTripCount: Int,
    )

    companion object {
        const val MAX_DETAILS_PER_DAY = 50
    }
}
