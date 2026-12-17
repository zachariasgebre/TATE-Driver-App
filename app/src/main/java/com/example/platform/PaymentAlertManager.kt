package com.example.platform

import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.domain.model.AppSettings

interface PaymentAlertPlayer {
    fun triggerQualifyingPaymentAlert(settings: AppSettings)
}

class AndroidPaymentAlertPlayer(
    private val context: Context,
) : PaymentAlertPlayer {

    override fun triggerQualifyingPaymentAlert(settings: AppSettings) {
        if (settings.muteAllAlerts) return

        if (settings.alertSoundEnabled) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                if (uri != null) {
                    RingtoneManager.getRingtone(context, uri)?.play()
                }
            }
        }

        if (settings.alertVibrationEnabled) {
            runCatching {
                vibrateOnce()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateOnce() {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        if (vibrator == null || !vibrator.hasVibrator()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(250L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            vibrator.vibrate(250L)
        }
    }
}
