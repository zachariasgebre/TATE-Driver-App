package com.example.domain.telebirr

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class ParsedTelebirrPayment(
    val transactionId: String,
    val amountEtb: Double,
    val senderName: String?,
    val senderPhone: String? = null,
    val originalTimestampMillis: Long? = null,
)

enum class SmsParseRejectionReason {
    NOT_SENDER_127,
    EMPTY_BODY,
    MISSING_TELEBIRR_CONTEXT,
    OUTGOING_OR_FAILURE,
    MISSING_INCOMING_KEYWORD,
    NO_AMOUNT_FOUND,
    AMOUNT_NOT_BELOW_THRESHOLD,
    MISSING_TX_ID,
}

sealed class TelebirrParseResult {
    data class Accepted(val payment: ParsedTelebirrPayment) : TelebirrParseResult()
    data class Rejected(val reason: SmsParseRejectionReason) : TelebirrParseResult()
}

object TelebirrNotificationParser {

    private val knownTelebirrPackages = setOf(
        "com.ethiopian.telebirr",
        "cn.tydic.ethiopay",
        "et.com.ethiotelecom.telebirr",
    )

    private val outgoingOrFailureKeywords = listOf(
        "you have sent",
        "you sent",
        "you have paid",
        "you paid",
        "you have transferred",
        "transferred to",
        "paid to",
        "recharged",
        "bought airtime",
        "withdrawn",
        "cash out",
        "failed",
        "unsuccessful",
        "declined",
        "cancelled",
        "canceled",
        "reversed",
        "refunded",
        "insufficient",
        "verification code",
        "one-time password",
        "ልከዋል",
        "ከፍለዋል",
        "አስተላልፈዋል",
        "ገዝተዋል",
        "አውጥተዋል",
        "አልተሳካም",
        "ተሰርዟል",
        "ውድቅ",
        "የማረጋገጫ ኮድ",
    )

    // Use word-boundary matching for short English tokens so unrelated words never trigger false rejections.
    private val outgoingWordBoundaryPatterns = listOf(
        Regex("""\botp\b""", RegexOption.IGNORE_CASE),
    )

    private val incomingKeywords = listOf(
        "received",
        "credited",
        "deposited",
        "ተቀብለዋል",
        "ደርሶዎታል",
        "ገብቶልዎታል",
    )

    // Remove balance statements so balance numbers are NEVER mistaken for payment income.
    private val balanceClausePatterns = listOf(
        Regex("""your\s+current\s+.*?\bbalance\b.*?(?:፡፡|[.!?።\n]|$)""", RegexOption.IGNORE_CASE),
        Regex("""current\s+(?:e-?money\s+)?account\s+balance.*?(?:፡፡|[.!?።\n]|$)""", RegexOption.IGNORE_CASE),
        Regex("""\bbalance\s+(?:is|:)\s*(?:ETB\.?|Birr|Br\.?)?\s*[0-9,.]+.*?(?:፡፡|[.!?።\n]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:አሁን\s+ያለዎት\s+)?ቀሪ\s*ሂሳብዎ?.*?(?:፡፡|[.!?።\n]|$)"""),
    )

    private val amountPatterns = listOf(
        Regex("""(?:received|credited|deposited)\s+(?:ETB\.?|Birr|Br\.?)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*ብር\s*(?:በ\s*[0-9]{1,2}[/-][0-9]{1,2}[/-][0-9]{4}[^.!?።\n]*)?\s*ተቀብለዋል"""),
        Regex("""(?:ETB\.?|Birr|Br\.?)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:ETB\.?|Birr|Br\.?|ብር)""", RegexOption.IGNORE_CASE),
        Regex("""ብር\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""),
    )

    private val txIdPatterns = listOf(
        Regex(
            """(?:transaction\s*(?:number|id|no\.?)|txn\s*(?:id|no\.?)|ref(?:erence)?(?:\s*no\.?)?)\s*(?:is|:|፡|#|-)?\s*([A-Z0-9]{6,24})""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """(?:የሂሳብ\s*እንቅስቃሴ\s*ቁጥር(?:ዎ)?|የግብይት\s*(?:ቁጥር(?:ዎ)?|መለያ))\s*(?:is|:|፡|#|-)?\s*([A-Z0-9]{6,24})""",
        ),
        Regex("""\b((?:BL|DL|TX)[A-Z0-9]{6,18})\b"""),
    )

    // Extracts payer name and optional masked/full phone ONLY from "from ..." / "ከ ..." (never greeting).
    private val senderWithParensPattern = Regex(
        """(?:from\s+|ከ\s*)([^(.!?።፡\n]{2,60}?)\s*\(\s*([+0-9*xX]{7,16})\s*\)""",
        RegexOption.IGNORE_CASE,
    )

    private val englishSenderNoParensPattern = Regex(
        """\bfrom\s+([A-Za-z][A-Za-z\s.'-]{1,50}?)(?=\s*(?:\.|,|on\b|your\b|txn\b|ref\b|transaction\b|\(|09|07|\+?251|251[97]|$))""",
        RegexOption.IGNORE_CASE,
    )

    private val amharicSenderNoParensPattern = Regex(
        """ከ\s*([^\s.,።፡(0-9]+(?:\s+[^\s.,።፡(0-9]+){0,3})(?=\s+(?:[0-9]|ብር|ETB|በ\s*\d))""",
    )

    private val maskedOrFullPhonePattern = Regex("""(?:\+?251|0)?(?:9|7)[0-9*xX]{6,10}""")

    private val dateTimeDdMmYyyy = Regex(
        """(\d{1,2})[/-](\d{1,2})[/-](\d{4})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?"""
    )
    private val dateTimeYyyyMmDd = Regex(
        """(\d{4})[/-](\d{1,2})[/-](\d{1,2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?"""
    )

    fun isTelebirrSender127(sender: String?): Boolean {
        if (sender.isNullOrBlank()) return false
        val normalized = sender
            .trim { it.isWhitespace() || it == '\u00A0' || it == '\u200B' || it == '\uFEFF' }
            .removePrefix("+")
        return normalized == "127"
    }

    fun parseSmsWithResult(
        sender: String?,
        body: String?,
        thresholdEtb: Double,
        timeZone: TimeZone = com.example.domain.calendar.EthiopicCalendarConverter.ETHIOPIA_TIME_ZONE,
    ): TelebirrParseResult {
        if (!isTelebirrSender127(sender)) {
            return TelebirrParseResult.Rejected(SmsParseRejectionReason.NOT_SENDER_127)
        }
        return parseInternalWithResult(
            combinedRaw = body.orEmpty(),
            thresholdEtb = thresholdEtb,
            timeZone = timeZone,
        )
    }

    fun parseSmsIfQualifies(
        sender: String?,
        body: String?,
        thresholdEtb: Double,
        timeZone: TimeZone = com.example.domain.calendar.EthiopicCalendarConverter.ETHIOPIA_TIME_ZONE,
    ): ParsedTelebirrPayment? {
        return (parseSmsWithResult(sender, body, thresholdEtb, timeZone) as? TelebirrParseResult.Accepted)?.payment
    }

    fun parseIfQualifies(
        packageName: String?,
        title: String?,
        text: String?,
        thresholdEtb: Double,
        timeZone: TimeZone = com.example.domain.calendar.EthiopicCalendarConverter.ETHIOPIA_TIME_ZONE,
    ): ParsedTelebirrPayment? {
        val combinedRaw = listOfNotNull(title, text).joinToString(" ").trim()
        if (combinedRaw.isBlank()) return null

        val lower = combinedRaw.lowercase(Locale.US)
        val isTelebirrSource = (packageName != null && packageName in knownTelebirrPackages) ||
            lower.contains("telebirr") ||
            combinedRaw.contains("ቴሌብር") ||
            Regex("""\b127\b""").containsMatchIn(title.orEmpty())

        if (!isTelebirrSource) return null

        return (parseInternalWithResult(
            combinedRaw = combinedRaw,
            thresholdEtb = thresholdEtb,
            timeZone = timeZone,
        ) as? TelebirrParseResult.Accepted)?.payment
    }

    private fun parseInternalWithResult(
        combinedRaw: String,
        thresholdEtb: Double,
        timeZone: TimeZone,
    ): TelebirrParseResult {
        val normalized = combinedRaw.replace(Regex("""\s+"""), " ").trim()
        if (normalized.isBlank()) {
            return TelebirrParseResult.Rejected(SmsParseRejectionReason.EMPTY_BODY)
        }

        val lower = normalized.lowercase(Locale.US)
        val hasTelebirrWordOrEthio = lower.contains("telebirr") ||
            lower.contains("ethio telecom") ||
            normalized.contains("ቴሌብር") ||
            normalized.contains("ኢትዮ ቴሌኮም") ||
            normalized.contains("የሂሳብ እንቅስቃሴ") ||
            lower.contains("e-money") ||
            lower.contains("transaction number") ||
            normalized.contains("የግብይት ቁጥር")

        if (!hasTelebirrWordOrEthio) {
            return TelebirrParseResult.Rejected(SmsParseRejectionReason.MISSING_TELEBIRR_CONTEXT)
        }

        // Reject outgoing, failed, reversed, or OTP SMS
        if (outgoingOrFailureKeywords.any { lower.contains(it) || normalized.contains(it) } ||
            outgoingWordBoundaryPatterns.any { it.containsMatchIn(normalized) }
        ) {
            return TelebirrParseResult.Rejected(SmsParseRejectionReason.OUTGOING_OR_FAILURE)
        }

        // Must explicitly state an incoming payment
        if (incomingKeywords.none { lower.contains(it) || normalized.contains(it) }) {
            return TelebirrParseResult.Rejected(SmsParseRejectionReason.MISSING_INCOMING_KEYWORD)
        }

        // Strip balance statement(s) BEFORE extracting payment amount
        val paymentPortion = stripBalanceClause(normalized)
        val amount = extractAmount(paymentPortion)
            ?: return TelebirrParseResult.Rejected(SmsParseRejectionReason.NO_AMOUNT_FOUND)
        if (amount <= 0.0 || amount >= thresholdEtb) {
            return TelebirrParseResult.Rejected(SmsParseRejectionReason.AMOUNT_NOT_BELOW_THRESHOLD)
        }

        val txId = extractTxId(normalized)
            ?: return TelebirrParseResult.Rejected(SmsParseRejectionReason.MISSING_TX_ID)
        val (senderName, phoneFromParens) = extractSenderAndPhone(normalized)
        val phone = phoneFromParens ?: maskedOrFullPhonePattern.find(paymentPortion)?.value
        val originalTimestamp = extractDateTimeMillis(paymentPortion, timeZone)
            ?: extractDateTimeMillis(normalized, timeZone)

        return TelebirrParseResult.Accepted(
            ParsedTelebirrPayment(
                transactionId = txId.uppercase(Locale.US),
                amountEtb = kotlin.math.round(amount * 100.0) / 100.0,
                senderName = senderName,
                senderPhone = phone,
                originalTimestampMillis = originalTimestamp,
            )
        )
    }

    private fun stripBalanceClause(text: String): String {
        var cleaned = text
        for (pattern in balanceClausePatterns) {
            cleaned = pattern.replace(cleaned, " ")
        }
        return cleaned.replace(Regex("""\s+"""), " ").trim()
    }

    private fun extractAmount(text: String): Double? {
        for (pattern in amountPatterns) {
            val match = pattern.find(text) ?: continue
            val raw = match.groupValues.getOrNull(1)?.replace(",", "") ?: continue
            val parsed = raw.toDoubleOrNull()
            if (parsed != null && parsed > 0.0) return parsed
        }
        return null
    }

    private fun extractTxId(text: String): String? {
        for (pattern in txIdPatterns) {
            val match = pattern.find(text) ?: continue
            val id = match.groupValues.getOrNull(1)?.trim()
            if (!id.isNullOrBlank()) return id
        }
        return null
    }

    private fun extractSenderAndPhone(text: String): Pair<String?, String?> {
        val parensMatch = senderWithParensPattern.find(text)
        if (parensMatch != null) {
            val name = parensMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.length >= 2 }
            val phone = parensMatch.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
            if (name != null) return name to phone
        }

        val englishMatch = englishSenderNoParensPattern.find(text)
        if (englishMatch != null) {
            val name = englishMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.length >= 2 }
            if (name != null) return name to null
        }

        val amharicMatch = amharicSenderNoParensPattern.find(text)
        if (amharicMatch != null) {
            val name = amharicMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.length >= 2 }
            if (name != null) return name to null
        }

        return null to null
    }

    private fun extractDateTimeMillis(text: String, timeZone: TimeZone): Long? {
        dateTimeDdMmYyyy.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return@let
            val month = m.groupValues[2].toIntOrNull() ?: return@let
            val year = m.groupValues[3].toIntOrNull() ?: return@let
            val hour = m.groupValues[4].toIntOrNull() ?: return@let
            val minute = m.groupValues[5].toIntOrNull() ?: return@let
            val second = m.groupValues[6].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            buildCalendarMillis(year, month, day, hour, minute, second, timeZone)?.let { return it }
        }

        dateTimeYyyyMmDd.find(text)?.let { m ->
            val year = m.groupValues[1].toIntOrNull() ?: return@let
            val month = m.groupValues[2].toIntOrNull() ?: return@let
            val day = m.groupValues[3].toIntOrNull() ?: return@let
            val hour = m.groupValues[4].toIntOrNull() ?: return@let
            val minute = m.groupValues[5].toIntOrNull() ?: return@let
            val second = m.groupValues[6].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            buildCalendarMillis(year, month, day, hour, minute, second, timeZone)?.let { return it }
        }

        return null
    }

    private fun buildCalendarMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
        timeZone: TimeZone,
    ): Long? {
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return try {
            Calendar.getInstance(timeZone).apply {
                isLenient = false
                set(year, month - 1, day, hour, minute, second)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        } catch (_: Exception) {
            null
        }
    }
}
