package com.example

import com.example.domain.telebirr.TelebirrNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TelebirrNotificationParserTest {

    @Test
    fun `parses valid English incoming Telebirr payment below threshold with phone`() {
        val parsed = TelebirrNotificationParser.parseIfQualifies(
            packageName = "com.ethiopian.telebirr",
            title = "Telebirr",
            text = "Dear Driver, You have received ETB 25.00 from Dawit Tadesse (0911223344). Your transaction number is BL84X92K10.",
            thresholdEtb = 100.0,
        )
        assertNotNull(parsed)
        assertEquals("BL84X92K10", parsed!!.transactionId)
        assertEquals(25.0, parsed.amountEtb, 0.001)
        assertEquals("Dawit Tadesse", parsed.senderName)
        assertEquals("0911223344", parsed.senderPhone)
    }

    @Test
    fun `parses valid Amharic incoming Telebirr payment below threshold`() {
        val parsed = TelebirrNotificationParser.parseIfQualifies(
            packageName = "com.google.android.apps.messaging",
            title = "127",
            text = "ውድ ደንበኛችን ከ ሳራ አለሙ ብር 45.50 ተቀብለዋል። የግብይት ቁጥር TX99887766 ነው።",
            thresholdEtb = 100.0,
        )
        assertNotNull(parsed)
        assertEquals("TX99887766", parsed!!.transactionId)
        assertEquals(45.50, parsed.amountEtb, 0.001)
    }

    @Test
    fun `strictly less than threshold rejects 100 ETB and accepts 99_99 ETB`() {
        val accepted = TelebirrNotificationParser.parseIfQualifies(
            packageName = "com.ethiopian.telebirr",
            title = "Telebirr",
            text = "You have received ETB 99.99 from Passenger. Txn ID: AB123456",
            thresholdEtb = 100.0,
        )
        assertNotNull(accepted)

        val rejectedExact = TelebirrNotificationParser.parseIfQualifies(
            packageName = "com.ethiopian.telebirr",
            title = "Telebirr",
            text = "You have received ETB 100.00 from Passenger. Txn ID: AB123457",
            thresholdEtb = 100.0,
        )
        assertNull(rejectedExact)

        val rejectedAbove = TelebirrNotificationParser.parseIfQualifies(
            packageName = "com.ethiopian.telebirr",
            title = "Telebirr",
            text = "You have received ETB 250.00 from Passenger. Txn ID: AB123458",
            thresholdEtb = 100.0,
        )
        assertNull(rejectedAbove)
    }

    @Test
    fun `rejects outgoing Telebirr transfer notifications`() {
        val outgoing = TelebirrNotificationParser.parseIfQualifies(
            packageName = "com.ethiopian.telebirr",
            title = "Telebirr",
            text = "You have sent ETB 30.00 to Fuel Station. Transaction number is BL99988877.",
            thresholdEtb = 100.0,
        )
        assertNull(outgoing)
    }
}
