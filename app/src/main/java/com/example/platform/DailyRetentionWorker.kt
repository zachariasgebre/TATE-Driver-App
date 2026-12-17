package com.example.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.TateApplication
import com.example.domain.calendar.EthiopicCalendarConverter
import java.util.concurrent.TimeUnit

class DailyRetentionWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TateApplication ?: return Result.failure()
        return try {
            app.repository.runDailyRetentionSweep()
            scheduleNextMidnightWork(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "tate_daily_retention_sweep"
        private const val MIDNIGHT_WORK_NAME = "tate_ethiopia_midnight_report"

        fun schedule(context: Context, nowMillis: Long = System.currentTimeMillis()) {
            val workManager = WorkManager.getInstance(context)
            val periodicRequest = PeriodicWorkRequestBuilder<DailyRetentionWorker>(1, TimeUnit.DAYS)
                .build()
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicRequest,
            )
            scheduleNextMidnightWork(context, nowMillis)
        }

        fun scheduleNextMidnightWork(context: Context, nowMillis: Long = System.currentTimeMillis()) {
            val nextMidnight = EthiopicCalendarConverter.nextEthiopiaMidnightMillis(nowMillis)
            val delayMillis = maxOf(1_000L, nextMidnight - nowMillis + 1_500L)
            val midnightRequest = OneTimeWorkRequestBuilder<DailyRetentionWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                MIDNIGHT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                midnightRequest,
            )
        }
    }
}
