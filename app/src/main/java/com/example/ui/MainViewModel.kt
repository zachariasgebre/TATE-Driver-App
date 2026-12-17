package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.DuplicateTransactionIdException
import com.example.data.repository.TateRepository
import com.example.data.repository.ThresholdExceededException
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppSettings
import com.example.domain.model.AppThemeMode
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DailyReportSummary
import com.example.domain.model.DriverProfile
import com.example.domain.model.PaymentFilterMode
import com.example.domain.model.ReportAnalytics
import com.example.domain.model.ReportCategory
import com.example.domain.model.ReportSecurityState
import com.example.domain.model.TransactionFilterEngine
import com.example.domain.model.TransactionQueryFilter
import com.example.domain.model.TransactionRecord
import com.example.domain.model.TripRecord
import com.example.domain.reports.ReportCalculator
import com.example.domain.security.ActivationFailureReason
import com.example.domain.security.ActivationVerificationResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface StartupState {
    data object Loading : StartupState
    data object NeedsActivation : StartupState
    data object NeedsOnboarding : StartupState
    data class Ready(val profile: DriverProfile) : StartupState
}

sealed interface ManualPaymentError {
    data class ThresholdExceeded(val thresholdEtb: Double) : ManualPaymentError
    data class DuplicateTransactionId(val txId: String) : ManualPaymentError
    data object Unknown : ManualPaymentError
}

data class TateUiState(
    val startupState: StartupState = StartupState.Loading,
    val settings: AppSettings = AppSettings(),
    val activeTrip: TripRecord? = null,
    val trips: List<TripRecord> = emptyList(),
    val transactions: List<TransactionRecord> = emptyList(),
    val filteredTransactions: List<TransactionRecord> = emptyList(),
    val transactionFilter: TransactionQueryFilter = TransactionQueryFilter(),
    val manualPaymentError: ManualPaymentError? = null,
    val securityState: ReportSecurityState = ReportSecurityState(),
    val dailyReports: List<DailyReportSummary> = emptyList(),
    val selectedReportCategory: ReportCategory = ReportCategory.DAILY,
    val reportStartDayKey: String? = null,
    val reportEndDayKey: String? = null,
    val reportAnalytics: ReportAnalytics = ReportAnalytics(
        category = ReportCategory.DAILY,
        telebirrAmountEtb = 0.0,
        telebirrCount = 0,
        cashAmountEtb = 0.0,
        cashCount = 0,
        tripCount = 0,
        buckets = emptyList(),
        highestIncomeDay = null,
        lowestIncomeDay = null,
        startDayKey = null,
        endDayKey = null,
    ),
    val generatedRecoveryCode: String? = null,
    val securityError: String? = null,
    val activationFailureReason: ActivationFailureReason? = null,
) {
    val activationError: Boolean get() = activationFailureReason != null
}

class MainViewModel(
    private val repository: TateRepository,
) : ViewModel() {

    private val generatedRecoveryCode = MutableStateFlow<String?>(null)
    private val securityError = MutableStateFlow<String?>(null)
    private val activationFailureReason = MutableStateFlow<ActivationFailureReason?>(null)
    private val transactionFilter = MutableStateFlow(TransactionQueryFilter())
    private val manualPaymentError = MutableStateFlow<ManualPaymentError?>(null)
    private val selectedReportCategory = MutableStateFlow(ReportCategory.DAILY)
    private val reportStartDayKey = MutableStateFlow<String?>(null)
    private val reportEndDayKey = MutableStateFlow<String?>(null)

    private val coreDataFlow = combine(
        repository.observeDriverProfile(),
        repository.observeSettings(),
        repository.observeActiveTrip(),
        repository.observeTrips(),
        repository.observeRecentTransactions(),
    ) { profile, settings, trip, allTrips, txs ->
        CoreData(profile, settings, trip, allTrips, txs)
    }

    private val reportsAndSecFlow = combine(
        repository.observeSecurityState(),
        repository.observeDailyReports(),
        generatedRecoveryCode,
        securityError,
        activationFailureReason,
    ) { secState, reports, recoveryCode, secErr, actReason ->
        ReportsAndSecData(secState, reports, recoveryCode, secErr, actReason)
    }

    private val reportFilterFlow = combine(
        selectedReportCategory,
        reportStartDayKey,
        reportEndDayKey,
    ) { cat, startKey, endKey ->
        Triple(cat, startKey, endKey)
    }

    val uiState: StateFlow<TateUiState> = combine(
        coreDataFlow,
        reportsAndSecFlow,
        transactionFilter,
        manualPaymentError,
        reportFilterFlow,
    ) { core, rep, filter, paymentErr, repFilter ->
        val isAccessible = !rep.securityState.isProtectionEnabled || rep.securityState.isUnlocked
        val analytics = if (isAccessible) {
            ReportCalculator.calculate(
                category = repFilter.first,
                dailyReports = rep.reports,
                trips = core.trips,
                calendarSystem = core.settings.calendarSystem,
                language = core.settings.language,
                startDayKey = repFilter.second,
                endDayKey = repFilter.third,
            )
        } else {
            ReportAnalytics(
                category = repFilter.first,
                telebirrAmountEtb = 0.0,
                telebirrCount = 0,
                cashAmountEtb = 0.0,
                cashCount = 0,
                tripCount = 0,
                buckets = emptyList(),
                highestIncomeDay = null,
                lowestIncomeDay = null,
                startDayKey = repFilter.second,
                endDayKey = repFilter.third,
            )
        }

        val startup = when {
            core.settings.installationId.isBlank() -> StartupState.Loading
            !core.settings.isActivated -> StartupState.NeedsActivation
            core.profile == null || !core.settings.hasCompletedOnboarding -> StartupState.NeedsOnboarding
            else -> StartupState.Ready(core.profile)
        }

        TateUiState(
            startupState = startup,
            settings = core.settings,
            activeTrip = core.activeTrip,
            trips = core.trips,
            transactions = core.transactions,
            filteredTransactions = TransactionFilterEngine.filter(core.transactions, filter),
            transactionFilter = filter,
            manualPaymentError = paymentErr,
            securityState = rep.securityState,
            dailyReports = rep.reports,
            selectedReportCategory = repFilter.first,
            reportStartDayKey = repFilter.second,
            reportEndDayKey = repFilter.third,
            reportAnalytics = analytics,
            generatedRecoveryCode = rep.recoveryCode,
            securityError = rep.securityError,
            activationFailureReason = rep.activationFailureReason,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TateUiState(),
    )

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
            repository.runMidnightCatchUpIfNeeded()
        }
    }

    fun runMidnightCatchUp() {
        viewModelScope.launch {
            repository.runMidnightCatchUpIfNeeded()
        }
    }

    fun completeOnboarding(
        driverName: String,
        vehiclePlate: String,
        vehicleModel: String,
        language: AppLanguage,
        calendarSystem: CalendarSystem,
        themeMode: AppThemeMode,
    ) {
        viewModelScope.launch {
            repository.updatePreferences(language, calendarSystem, themeMode)
            repository.saveDriverProfile(driverName, vehiclePlate, vehicleModel)
        }
    }

    fun saveDriverProfile(driverName: String, vehiclePlate: String, vehicleModel: String) {
        viewModelScope.launch {
            repository.saveDriverProfile(driverName, vehiclePlate, vehicleModel)
        }
    }

    fun updateLanguage(language: AppLanguage) {
        viewModelScope.launch {
            repository.updatePreferences(language = language)
        }
    }

    fun updateCalendarSystem(calendarSystem: CalendarSystem) {
        viewModelScope.launch {
            repository.updatePreferences(calendarSystem = calendarSystem)
        }
    }

    fun updateThemeMode(themeMode: AppThemeMode) {
        viewModelScope.launch {
            repository.updatePreferences(themeMode = themeMode)
        }
    }

    fun updateTelebirrThreshold(thresholdEtb: Double) {
        viewModelScope.launch {
            repository.updateTelebirrThreshold(thresholdEtb)
        }
    }

    fun updateAlertPreferences(
        alertSoundEnabled: Boolean? = null,
        alertVibrationEnabled: Boolean? = null,
        muteAllAlerts: Boolean? = null,
    ) {
        viewModelScope.launch {
            repository.updateAlertPreferences(
                alertSoundEnabled = alertSoundEnabled,
                alertVibrationEnabled = alertVibrationEnabled,
                muteAllAlerts = muteAllAlerts,
            )
        }
    }

    fun updateSearchQuery(query: String) {
        transactionFilter.value = transactionFilter.value.copy(query = query)
    }

    fun updatePaymentFilterMode(mode: PaymentFilterMode) {
        transactionFilter.value = transactionFilter.value.copy(paymentFilterMode = mode)
    }

    fun updateDateRangeFilter(startDayKey: String?, endDayKey: String?) {
        transactionFilter.value = transactionFilter.value.copy(
            startDayKey = startDayKey,
            endDayKey = endDayKey,
        )
    }

    fun clearTransactionFilters() {
        transactionFilter.value = TransactionQueryFilter()
    }

    fun selectReportCategory(category: ReportCategory) {
        selectedReportCategory.value = category
    }

    fun updateReportDateRange(startDayKey: String?, endDayKey: String?) {
        reportStartDayKey.value = startDayKey
        reportEndDayKey.value = endDayKey
    }

    fun clearReportDateRange() {
        reportStartDayKey.value = null
        reportEndDayKey.value = null
    }

    fun clearManualPaymentError() {
        manualPaymentError.value = null
    }

    fun startNewTrip(label: String = "") {
        viewModelScope.launch {
            repository.startNewTrip(label)
        }
    }

    fun updateTripLabel(tripId: Long, label: String) {
        viewModelScope.launch {
            repository.updateTripLabel(tripId, label)
        }
    }

    fun addCashPayment(
        amountEtb: Double,
        note: String = "",
        passengerName: String = "",
        passengerPhone: String = "",
        timestamp: Long = System.currentTimeMillis(),
    ) {
        viewModelScope.launch {
            repository.addManualCashTransaction(
                amountEtb = amountEtb,
                note = note,
                timestamp = timestamp,
                passengerName = passengerName,
                passengerPhone = passengerPhone,
            )
            manualPaymentError.value = null
        }
    }

    fun addManualTelebirrPayment(
        amountEtb: Double,
        passengerName: String,
        passengerPhone: String,
        transactionId: String?,
        note: String = "",
        timestamp: Long = System.currentTimeMillis(),
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            try {
                repository.addManualTelebirrTransaction(
                    amountEtb = amountEtb,
                    passengerName = passengerName,
                    passengerPhone = passengerPhone,
                    transactionId = transactionId,
                    note = note,
                    timestamp = timestamp,
                )
                manualPaymentError.value = null
                onSuccess()
            } catch (e: ThresholdExceededException) {
                manualPaymentError.value = ManualPaymentError.ThresholdExceeded(e.thresholdEtb)
            } catch (e: DuplicateTransactionIdException) {
                manualPaymentError.value = ManualPaymentError.DuplicateTransactionId(e.transactionId)
            } catch (_: Exception) {
                manualPaymentError.value = ManualPaymentError.Unknown
            }
        }
    }

    fun updateCashPayment(
        transactionId: Long,
        amountEtb: Double,
        note: String,
        passengerName: String? = null,
        passengerPhone: String? = null,
        timestamp: Long? = null,
        telebirrTxId: String? = null,
    ) {
        viewModelScope.launch {
            try {
                repository.updateManualTransaction(
                    transactionId = transactionId,
                    newAmountEtb = amountEtb,
                    newNote = note,
                    passengerName = passengerName,
                    passengerPhone = passengerPhone,
                    newTimestamp = timestamp,
                    newTelebirrTxId = telebirrTxId,
                )
                manualPaymentError.value = null
            } catch (e: ThresholdExceededException) {
                manualPaymentError.value = ManualPaymentError.ThresholdExceeded(e.thresholdEtb)
            } catch (e: DuplicateTransactionIdException) {
                manualPaymentError.value = ManualPaymentError.DuplicateTransactionId(e.transactionId)
            } catch (_: Exception) {
                manualPaymentError.value = ManualPaymentError.Unknown
            }
        }
    }

    fun deleteCashPayment(transactionId: Long) {
        viewModelScope.launch {
            repository.deleteManualTransaction(transactionId)
        }
    }

    fun enableReportProtection(pin: String, biometricEnabled: Boolean) {
        viewModelScope.launch {
            val code = repository.enableReportProtection(pin, biometricEnabled)
            generatedRecoveryCode.value = code
        }
    }

    fun changeReportPin(
        currentPin: String,
        newPin: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val ok = repository.changeReportPin(currentPin, newPin)
            if (ok) {
                securityError.value = null
                onSuccess()
            } else {
                securityError.value = "change_pin"
            }
        }
    }

    fun regenerateRecoveryCode(
        currentPin: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val code = repository.regenerateRecoveryCode(currentPin)
            if (code != null) {
                securityError.value = null
                generatedRecoveryCode.value = code
                onSuccess()
            } else {
                securityError.value = "regen_recovery"
            }
        }
    }

    fun dismissRecoveryCodeBanner() {
        generatedRecoveryCode.value = null
    }

    fun unlockWithPin(pin: String) {
        viewModelScope.launch {
            val ok = repository.unlockWithPin(pin)
            securityError.value = if (ok) null else "pin"
        }
    }

    fun unlockWithRecoveryCode(code: String) {
        viewModelScope.launch {
            val ok = repository.unlockWithRecoveryCode(code)
            securityError.value = if (ok) null else "recovery"
        }
    }

    fun recoverWithRecoveryCodeAndSetNewPin(
        recoveryCode: String,
        newPin: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val ok = repository.recoverWithRecoveryCodeAndSetNewPin(recoveryCode, newPin)
            if (ok) {
                securityError.value = null
                onSuccess()
            } else {
                securityError.value = "recovery"
            }
        }
    }

    fun unlockAfterBiometricSuccess() {
        viewModelScope.launch {
            val ok = repository.unlockAfterBiometricSuccess()
            securityError.value = if (ok) null else "pin"
        }
    }

    fun clearSecurityError() {
        securityError.value = null
    }

    fun lockReports() {
        repository.lockReports()
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setBiometricEnabled(enabled)
        }
    }

    fun disableReportProtection() {
        viewModelScope.launch {
            repository.disableReportProtection()
        }
    }

    fun resetLostSecurity() {
        viewModelScope.launch {
            repository.resetLostSecurity()
            securityError.value = null
        }
    }

    fun verifyActivationToken(token: String) {
        viewModelScope.launch {
            when (val result = repository.verifyActivation(token)) {
                is ActivationVerificationResult.Valid -> activationFailureReason.value = null
                is ActivationVerificationResult.Invalid -> activationFailureReason.value = result.reason
            }
        }
    }

    fun clearActivationError() {
        activationFailureReason.value = null
    }

    private data class CoreData(
        val profile: DriverProfile?,
        val settings: AppSettings,
        val activeTrip: TripRecord?,
        val trips: List<TripRecord>,
        val transactions: List<TransactionRecord>,
    )

    private data class ReportsAndSecData(
        val securityState: ReportSecurityState,
        val reports: List<DailyReportSummary>,
        val recoveryCode: String?,
        val securityError: String?,
        val activationFailureReason: ActivationFailureReason?,
    )

    class Factory(private val repository: TateRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository) as T
        }
    }
}
