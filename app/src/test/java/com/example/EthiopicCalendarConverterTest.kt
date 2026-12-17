package com.example

import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.calendar.EthiopicDate
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EthiopicCalendarConverterTest {

    @Test
    fun `known Gregorian to Ethiopian conversions match exact dates`() {
        // 1 Meskerem 2019 = 2026-09-11
        assertEquals(
            EthiopicDate(2019, 1, 1),
            EthiopicCalendarConverter.gregorianToEthiopic(2026, 9, 11),
        )
        // 6 Tahsas 2019 = 2026-12-15
        assertEquals(
            EthiopicDate(2019, 4, 6),
            EthiopicCalendarConverter.gregorianToEthiopic(2026, 12, 15),
        )
        // Ethiopian leap year Pagume 6: 2023-09-11 = 6 Pagume 2015
        assertEquals(
            EthiopicDate(2015, 13, 6),
            EthiopicCalendarConverter.gregorianToEthiopic(2023, 9, 11),
        )
        // Day after Pagume 6: 2023-09-12 = 1 Meskerem 2016
        assertEquals(
            EthiopicDate(2016, 1, 1),
            EthiopicCalendarConverter.gregorianToEthiopic(2023, 9, 12),
        )
    }

    @Test
    fun `roundtrip conversion across 2000 consecutive days is exact`() {
        val startJdn = EthiopicCalendarConverter.gregorianToJdn(2022, 1, 1)
        for (offset in 0 until 2000) {
            val jdn = startJdn + offset
            val g = EthiopicCalendarConverter.jdnToGregorian(jdn)
            val e = EthiopicCalendarConverter.gregorianToEthiopic(g.year, g.month, g.day)
            val gBack = EthiopicCalendarConverter.ethiopicToGregorian(e.year, e.month, e.day)
            assertEquals("Mismatch at offset $offset", g, gBack)
        }
    }

    @Test
    fun `formats dayKey in Amharic and English Ethiopian calendar`() {
        val amharic = EthiopicCalendarConverter.formatDayKey(
            "2026-12-15",
            CalendarSystem.ETHIOPIAN,
            AppLanguage.AMHARIC,
        )
        val english = EthiopicCalendarConverter.formatDayKey(
            "2026-12-15",
            CalendarSystem.ETHIOPIAN,
            AppLanguage.ENGLISH,
        )
        assertTrue(amharic.contains("ታኅሣሥ") && amharic.contains("2019"))
        assertTrue(english.contains("Tahsas") && english.contains("2019"))
    }
}
