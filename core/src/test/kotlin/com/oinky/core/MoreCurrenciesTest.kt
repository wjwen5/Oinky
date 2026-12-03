package com.oinky.core

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MoreCurrenciesTest {
    private val today = LocalDate.of(2026, 12, 3)
    private fun parser(extra: Map<String, String> = emptyMap()) = QuickEntryParser("SGD", today = { today }, extraAliases = extra)

    @AfterTest fun reset() { Currencies.custom = emptyMap() }

    @Test fun `knows today's world currencies, not retired ones`() {
        val all = Currencies.allCodes
        assertTrue(all.size in 140..200, "got ${all.size}")
        assertTrue(listOf("THB", "AED", "PEN", "TRY", "XOF", "EUR", "BHD").all { it in all })
        assertTrue(listOf("DEM", "FRF", "XAU", "XXX").none { it in all })
        assertEquals("Thai Baht", Currencies.name("THB"))
        assertTrue("Japan" in Currencies.countriesByCode.getValue("JPY"))
    }

    @Test fun `search by code, name, alias, symbol or country`() {
        assertEquals("THB", Currencies.search("thb").first())
        assertEquals("THB", Currencies.search("baht").first())
        assertEquals("TRY", Currencies.search("lira").first())
        assertEquals("ILS", Currencies.search("₪").first())
        assertEquals("BRL", Currencies.search("brazil").first())
        assertTrue("EUR" in Currencies.search("france"))
        assertEquals(listOf("JPY", "SGD"), Currencies.search("", among = listOf("SGD", "JPY")))
    }

    @Test fun `any code typed in capitals works, lowercase english words stay in the note`() {
        val aed = parser().parse("50 AED taxi")!!
        assertEquals("AED", aed.currency); assertEquals(Category.TRANSPORT, aed.category)
        assertEquals("PEN", parser().parse("3 PEN ceviche")!!.currency)

        val pen = parser().parse("pen 3")!!
        assertEquals("SGD", pen.currency); assertEquals("Pen", pen.note)
        val buffet = parser().parse("dinner 12 all you can eat")!!
        assertEquals("SGD", buffet.currency); assertEquals("Dinner all you can eat", buffet.note)
        // A real currency on the other side of the number still wins.
        val both = parser().parse("pen 3 sgd")!!
        assertEquals("SGD", both.currency); assertTrue(both.currencyExplicit); assertEquals("Pen", both.note)
    }

    @Test fun `new names and symbols`() {
        assertEquals("TRY", parser().parse("200 lira kebab")!!.currency)
        assertEquals("AED", parser().parse("dirham 45 souvenir")!!.currency)
        assertEquals("PLN", parser().parse("zł30 pierogi")!!.currency)
        assertEquals("ZAR", parser().parse("150 rand wine")!!.currency)
    }

    @Test fun `user aliases`() {
        val p = parser(mapOf("bht" to "THB", "pts" to "PTS"))
        Currencies.custom = mapOf("PTS" to CustomCurrency("PTS", "KrisFlyer miles"))
        assertEquals("THB", p.parse("bht 300 massage")!!.currency)
        assertEquals("PTS", p.parse("2000 pts lounge")!!.currency)
        assertEquals("PTS", p.parse("1500 PTS upgrade")!!.currency)
    }

    @Test fun `custom currency with a manual rate converts`() {
        val miles = CustomCurrency("MILES", "KrisFlyer miles", rate = BigDecimal("0.015"), rateRef = "SGD", aliases = listOf("miles"))
        val table = RateTable("USD", mapOf("SGD" to 1.30, "MYR" to 4.20)).withManual(listOf(miles))
        // 10,000 miles * 0.015 = S$150
        assertEquals(BigDecimal("150.0000"), table.convert(BigDecimal("10000"), "MILES", "SGD"))
        assertTrue(table.has("MILES"))
        // Reference currency without a live rate: ignored, not crashing.
        val orphan = CustomCurrency("ABCX", "Test", rate = BigDecimal("2"), rateRef = "ZZZ")
        assertNull(RateTable("USD", mapOf("SGD" to 1.3)).withManual(listOf(orphan)).rate("ABCX", "SGD"))
    }

    @Test fun `custom currency encoding round-trips`() {
        val c = CustomCurrency("MILES", "Kris|Flyer", "✈", BigDecimal("0.015"), "SGD", listOf("miles", "kf"))
        assertEquals(c.copy(name = "Kris/Flyer"), CustomCurrency.decode(c.encode()))
        assertNull(CustomCurrency.decode("bad|x"))
        assertNull(CustomCurrency.decode("TOOLONGCODE|x"))
    }

    @Test fun `formatting covers more currencies`() {
        assertEquals("RM1,234.50", Currencies.format(BigDecimal("1234.5"), "MYR"))
        assertEquals("₺200.00", Currencies.format(BigDecimal("200"), "TRY"))
        assertEquals("AED 45.00", Currencies.format(BigDecimal("45"), "AED"))
        assertEquals("BHD 1.250", Currencies.format(BigDecimal("1.25"), "BHD")) // 3 decimals
        Currencies.custom = mapOf("MILES" to CustomCurrency("MILES", "KrisFlyer miles", symbol = "✈"))
        assertEquals("✈10,000.00", Currencies.format(BigDecimal("10000"), "MILES"))
    }
}
