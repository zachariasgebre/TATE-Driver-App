package com.example.platform

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.example.TateApplication
import com.example.data.repository.TateRepository
import com.example.domain.telebirr.TelebirrNotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TelebirrSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        // Group multipart SMS PDUs by sender address before parsing
        val groupedBySender = linkedMapOf<String, Pair<StringBuilder, Long>>()
        for (msg in messages) {
            val sender = msg.displayOriginatingAddress ?: msg.originatingAddress ?: continue
            val body = msg.displayMessageBody ?: msg.messageBody ?: ""
            val ts = if (msg.timestampMillis > 0L) msg.timestampMillis else System.currentTimeMillis()
            val entry = groupedBySender.getOrPut(sender) { StringBuilder() to ts }
            entry.first.append(body)
        }

        if (groupedBySender.isEmpty()) return
        val app = context.applicationContext as? TateApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleSmsMessages(
                    messages = groupedBySender.map { (sender, pair) ->
                        IncomingSmsMessage(
                            sender = sender,
                            body = pair.first.toString(),
                            receivedAtMillis = pair.second,
                        )
                    },
                    repository = app.repository,
                    alertPlayer = AndroidPaymentAlertPlayer(app),
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    data class IncomingSmsMessage(
        val sender: String,
        val body: String,
        val receivedAtMillis: Long,
    )

    companion object {
        fun hasReceiveSmsPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECEIVE_SMS,
            ) == PackageManager.PERMISSION_GRANTED
        }

        suspend fun handleSmsMessages(
            messages: List<IncomingSmsMessage>,
            repository: TateRepository,
            alertPlayer: PaymentAlertPlayer? = null,
        ): Int {
            var ingestedCount = 0
            for (sms in messages) {
                if (!TelebirrNotificationParser.isTelebirrSender127(sms.sender)) continue
                val tx = repository.ingestTelebirrSms(
                    sender = sms.sender,
                    body = sms.body,
                    receivedAtMillis = sms.receivedAtMillis,
                )
                if (tx != null) {
                    ingestedCount++
                    val settings = repository.observeSettings().first()
                    alertPlayer?.triggerQualifyingPaymentAlert(settings)
                }
            }
            return ingestedCount
        }
    }
}
