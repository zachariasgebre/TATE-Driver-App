package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import com.example.TateApplication
import com.example.data.repository.SmsIngestOutcome
import com.example.data.repository.TateRepository
import com.example.domain.telebirr.TelebirrNotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TelebirrSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }
        val logger = SmsDiagnosticLogger.current
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) {
            logger.warn("receiver", "broadcast_received pdu_count=0 action_match=true")
            return
        }
        logger.debug("receiver", "broadcast_received pdu_count=${messages.size}")

        val assembled = assembleMultipartSmsMessages(messages)
        if (assembled.isEmpty()) {
            logger.warn("receiver", "pdu_grouped grouped_count=0")
            return
        }
        logger.debug("receiver", "pdu_grouped grouped_count=${assembled.size}")

        val app = context.applicationContext as? TateApplication
        if (app == null) {
            logger.warn("receiver", "application_context_missing")
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleSmsMessages(
                    messages = assembled,
                    repository = app.repository,
                    alertPlayer = AndroidPaymentAlertPlayer(app),
                    logger = logger,
                )
            } catch (t: Throwable) {
                logger.warn("receiver", "processing_failed", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    data class SmsPduPart(
        val sender: String?,
        val body: String?,
        val timestampMillis: Long,
    )

    data class IncomingSmsMessage(
        val sender: String,
        val body: String,
        val receivedAtMillis: Long,
        val partCount: Int = 1,
    )

    private class MutableSmsAccumulator(
        val sender: String,
        var earliestTimestampMillis: Long,
        val body: StringBuilder = StringBuilder(),
        var partCount: Int = 0,
    )

    companion object {
        fun hasReceiveSmsPermission(context: Context): Boolean {
            return SmsPermissionHelper.hasReceiveSmsPermission(context)
        }

        internal fun canonicalSenderKey(sender: String): String {
            return if (TelebirrNotificationParser.isTelebirrSender127(sender)) {
                "127"
            } else {
                sender.trim { it.isWhitespace() || it == '\u00A0' || it == '\u200B' || it == '\uFEFF' }
            }
        }

        fun assembleMultipartSmsMessages(messages: Array<SmsMessage>): List<IncomingSmsMessage> {
            val parts = messages.map { msg ->
                val sender = msg.originatingAddress?.takeIf { it.isNotBlank() }
                    ?: msg.displayOriginatingAddress?.takeIf { it.isNotBlank() }
                val body = msg.displayMessageBody ?: msg.messageBody ?: ""
                SmsPduPart(
                    sender = sender,
                    body = body,
                    timestampMillis = msg.timestampMillis,
                )
            }
            return assembleMultipartParts(parts)
        }

        fun assembleMultipartParts(
            parts: List<SmsPduPart>,
            fallbackTimestampMillis: Long = System.currentTimeMillis(),
        ): List<IncomingSmsMessage> {
            val grouped = linkedMapOf<String, MutableSmsAccumulator>()
            for (part in parts) {
                val rawSender = part.sender?.takeIf { it.isNotBlank() } ?: continue
                val key = canonicalSenderKey(rawSender)
                val ts = if (part.timestampMillis > 0L) part.timestampMillis else fallbackTimestampMillis
                val acc = grouped.getOrPut(key) {
                    MutableSmsAccumulator(
                        sender = if (key == "127") "127" else key,
                        earliestTimestampMillis = ts,
                    )
                }
                if (ts < acc.earliestTimestampMillis) {
                    acc.earliestTimestampMillis = ts
                }
                acc.body.append(part.body.orEmpty())
                acc.partCount++
            }
            return grouped.values.map { acc ->
                IncomingSmsMessage(
                    sender = acc.sender,
                    body = acc.body.toString(),
                    receivedAtMillis = acc.earliestTimestampMillis,
                    partCount = acc.partCount,
                )
            }
        }

        suspend fun handleSmsMessages(
            messages: List<IncomingSmsMessage>,
            repository: TateRepository,
            alertPlayer: PaymentAlertPlayer? = null,
            logger: SmsDiagnosticLogger = SmsDiagnosticLogger.current,
        ): Int {
            var ingestedCount = 0
            for (sms in messages) {
                val is127 = TelebirrNotificationParser.isTelebirrSender127(sms.sender)
                if (!is127) {
                    logger.debug(
                        "sender_check",
                        "is127=false sender_len=${sms.sender.length} parts=${sms.partCount}",
                    )
                    continue
                }
                logger.debug(
                    "sender_check",
                    "is127=true parts=${sms.partCount} body_len=${sms.body.length}",
                )
                val result = repository.ingestTelebirrSmsWithResult(
                    sender = sms.sender,
                    body = sms.body,
                    receivedAtMillis = sms.receivedAtMillis,
                )
                when (result) {
                    is SmsIngestOutcome.Saved -> {
                        ingestedCount++
                        val settings = repository.observeSettings().first()
                        val willAlert = alertPlayer != null && !settings.muteAllAlerts
                        alertPlayer?.triggerQualifyingPaymentAlert(settings)
                        logger.info(
                            "db_ingest",
                            "outcome=SAVED trip_assigned=true alert_triggered=$willAlert",
                        )
                    }

                    SmsIngestOutcome.Duplicate -> {
                        logger.info("db_ingest", "outcome=DUPLICATE alert_triggered=false")
                    }

                    is SmsIngestOutcome.Rejected -> {
                        logger.info(
                            "parse_result",
                            "outcome=REJECTED reason=${result.reason.name} alert_triggered=false",
                        )
                    }
                }
            }
            return ingestedCount
        }
    }
}
