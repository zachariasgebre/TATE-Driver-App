package com.example

import android.app.Application
import androidx.work.Configuration
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.security.AndroidKeystoreManager
import com.example.domain.security.ProtectedInstallationIdentityStore
import com.example.platform.DailyRetentionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TateApplication : Application(), Configuration.Provider {

    lateinit var database: TateDatabase
        private set

    lateinit var repository: TateRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        database = TateDatabase.create(this)
        val keystoreManager = AndroidKeystoreManager()
        val identityStore = ProtectedInstallationIdentityStore(this, keystoreManager)
        repository = TateRepository(
            db = database,
            keystoreManager = keystoreManager,
            identityStore = identityStore,
        )
        appScope.launch {
            repository.ensureInitialized()
            repository.runMidnightCatchUpIfNeeded()
        }
        DailyRetentionWorker.schedule(this)
    }
}
