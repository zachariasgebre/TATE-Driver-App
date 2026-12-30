package com.example.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

enum class SmsPermissionStatus {
    GRANTED,
    NOT_REQUESTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED,
}

object SmsPermissionHelper {
    const val PREFS_NAME = "tate_sms_permission_prefs"
    private const val KEY_FIRST_LAUNCH_PROMPT_SHOWN = "first_launch_prompt_shown"
    private const val KEY_PERMISSION_REQUESTED_ONCE = "permission_requested_once"
    private const val KEY_PERMANENTLY_DENIED = "permanently_denied"

    fun hasReceiveSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Pure status resolver so permission transitions can be unit tested deterministically.
     */
    fun resolveStatus(
        hasPermission: Boolean,
        hasRequestedBefore: Boolean,
        shouldShowRationale: Boolean,
        persistedPermanentlyDenied: Boolean = false,
    ): SmsPermissionStatus {
        if (hasPermission) return SmsPermissionStatus.GRANTED
        if (!hasRequestedBefore) return SmsPermissionStatus.NOT_REQUESTED
        return if (shouldShowRationale && !persistedPermanentlyDenied) {
            SmsPermissionStatus.DENIED_CAN_RETRY
        } else if (shouldShowRationale) {
            // User reset or system now allows prompting again.
            SmsPermissionStatus.DENIED_CAN_RETRY
        } else {
            SmsPermissionStatus.PERMANENTLY_DENIED
        }
    }

    fun getStatus(context: Context): SmsPermissionStatus {
        val granted = hasReceiveSmsPermission(context)
        if (granted) {
            // Clear any stale denial flags once the user enables permission in Settings.
            clearDenialIfGranted(context)
            return SmsPermissionStatus.GRANTED
        }
        val prefs = prefs(context)
        val hasRequested = prefs.getBoolean(KEY_PERMISSION_REQUESTED_ONCE, false)
        val persistedPermDenied = prefs.getBoolean(KEY_PERMANENTLY_DENIED, false)
        val activity = findActivity(context)
        val shouldShowRationale = if (activity != null) {
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECEIVE_SMS)
        } else {
            false
        }
        return resolveStatus(
            hasPermission = false,
            hasRequestedBefore = hasRequested,
            shouldShowRationale = shouldShowRationale,
            persistedPermanentlyDenied = persistedPermDenied,
        )
    }

    fun shouldAutoShowFirstLaunchPrompt(context: Context): Boolean {
        if (hasReceiveSmsPermission(context)) return false
        val prefs = prefs(context)
        return !prefs.getBoolean(KEY_FIRST_LAUNCH_PROMPT_SHOWN, false) &&
            !prefs.getBoolean(KEY_PERMISSION_REQUESTED_ONCE, false)
    }

    fun markFirstLaunchPromptShown(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_FIRST_LAUNCH_PROMPT_SHOWN, true)
            .apply()
    }

    fun recordPermissionResult(context: Context, granted: Boolean): SmsPermissionStatus {
        val prefs = prefs(context)
        if (granted) {
            prefs.edit()
                .putBoolean(KEY_FIRST_LAUNCH_PROMPT_SHOWN, true)
                .putBoolean(KEY_PERMISSION_REQUESTED_ONCE, true)
                .putBoolean(KEY_PERMANENTLY_DENIED, false)
                .apply()
            SmsDiagnosticLogger.current.info("permission", "RECEIVE_SMS granted=true")
            return SmsPermissionStatus.GRANTED
        }

        val activity = findActivity(context)
        val shouldShowRationale = if (activity != null) {
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECEIVE_SMS)
        } else {
            false
        }
        val permanentlyDenied = !shouldShowRationale
        prefs.edit()
            .putBoolean(KEY_FIRST_LAUNCH_PROMPT_SHOWN, true)
            .putBoolean(KEY_PERMISSION_REQUESTED_ONCE, true)
            .putBoolean(KEY_PERMANENTLY_DENIED, permanentlyDenied)
            .apply()
        val status = if (permanentlyDenied) {
            SmsPermissionStatus.PERMANENTLY_DENIED
        } else {
            SmsPermissionStatus.DENIED_CAN_RETRY
        }
        SmsDiagnosticLogger.current.info(
            "permission",
            "RECEIVE_SMS granted=false status=$status shouldShowRationale=$shouldShowRationale",
        )
        return status
    }

    fun hasRequestedBefore(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_PERMISSION_REQUESTED_ONCE, false)
    }

    fun clearForTesting(context: Context) {
        prefs(context).edit().clear().commit()
    }

    fun openAppSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun clearDenialIfGranted(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_PERMANENTLY_DENIED, false)) {
            p.edit().putBoolean(KEY_PERMANENTLY_DENIED, false).apply()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    tailrec fun findActivity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }
}
