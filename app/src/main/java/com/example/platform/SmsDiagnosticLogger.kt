package com.example.platform

import android.util.Log

/**
 * Privacy-preserving diagnostic logger for incoming Telebirr SMS processing.
 *
 * Security & privacy contract:
 * - NEVER log passenger names, phone numbers, raw SMS text, balances, exact amounts, or full TxIDs.
 * - Log only pipeline stages, boolean sender match, PDU counts, lengths, and categorical outcomes.
 */
interface SmsDiagnosticLogger {
    fun debug(stage: String, details: String)
    fun info(stage: String, details: String)
    fun warn(stage: String, details: String, error: Throwable? = null)

    companion object {
        const val TAG = "TateSms"

        @Volatile
        var current: SmsDiagnosticLogger = AndroidSmsDiagnosticLogger
    }
}

object AndroidSmsDiagnosticLogger : SmsDiagnosticLogger {
    override fun debug(stage: String, details: String) {
        runCatching { Log.d(SmsDiagnosticLogger.TAG, "[$stage] $details") }
    }

    override fun info(stage: String, details: String) {
        runCatching { Log.i(SmsDiagnosticLogger.TAG, "[$stage] $details") }
    }

    override fun warn(stage: String, details: String, error: Throwable?) {
        runCatching {
            if (error != null) {
                Log.w(SmsDiagnosticLogger.TAG, "[$stage] $details (${error.javaClass.simpleName})")
            } else {
                Log.w(SmsDiagnosticLogger.TAG, "[$stage] $details")
            }
        }
    }
}
