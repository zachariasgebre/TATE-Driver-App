package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.TateApplication
import com.example.data.repository.TateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Re-arms WorkManager schedules and catches up on any missed Addis Ababa midnight
 * trip closures or daily summary generation after device reboot or app update.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext as? TateApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleBootOrUpdate(
                    context = app,
                    repository = app.repository,
                    scheduleWork = { DailyRetentionWorker.schedule(app) },
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        suspend fun handleBootOrUpdate(
            context: Context,
            repository: TateRepository,
            scheduleWork: () -> Unit = { DailyRetentionWorker.schedule(context) },
            nowMillis: Long = System.currentTimeMillis(),
        ) {
            repository.ensureInitialized()
            repository.runMidnightCatchUpIfNeeded(nowMillis)
            scheduleWork()
        }
    }
}
