package com.oinky.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class TripCurrenciesTest {
    private val trip = TripRange(1, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 7))
    private fun d(day: Int) = LocalDate.of(2026, 10, day)

    @Test fun `single-currency trip is one span`() {
        assertEquals(listOf(CurrencySpan(d(1), d(7), "JPY")), TripCurrencies.spans(trip, "JPY", emptyMap()))
        assertEquals("JPY", TripCurrencies.on(d(3), "JPY", emptyMap()))
    }

    @Test fun `crossing a border applies to the rest of the trip`() {
        val o = TripCurrencies.applyFrom(emptyMap(), d(5), "KRW", "JPY", trip)
        assertEquals((5..7).associate { d(it) to "KRW" }, o)
        assertEquals(
            listOf(CurrencySpan(d(1), d(4), "JPY"), CurrencySpan(d(5), d(7), "KRW")),
            TripCurrencies.spans(trip, "JPY", o),
        )
        assertEquals(listOf("JPY", "KRW"), TripCurrencies.used(trip, "JPY", o))
        assertEquals(3, TripCurrencies.spans(trip, "JPY", o)[1].days)
    }

    @Test fun `a day trip in the middle splits into three spans`() {
        val o = TripCurrencies.set(emptyMap(), d(3), "MYR", "SGD", trip)
        assertEquals(
            listOf(CurrencySpan(d(1), d(2), "SGD"), CurrencySpan(d(3), d(3), "MYR"), CurrencySpan(d(4), d(7), "SGD")),
            TripCurrencies.spans(trip, "SGD", o),
        )
    }

    @Test fun `setting a day back to the default removes the override`() {
        val o = TripCurrencies.set(mapOf(d(3) to "MYR"), d(3), "SGD", "SGD", trip)
        assertEquals(emptyMap(), o)
    }

    @Test fun `changing the default moves every non-overridden day`() {
        val o = mapOf(d(6) to "KRW", d(7) to "KRW")
        assertEquals("THB", TripCurrencies.on(d(2), "THB", o))
        assertEquals("KRW", TripCurrencies.on(d(6), "THB", o))
    }

    @Test fun `days outside a shortened trip are dropped`() {
        val shorter = TripRange(1, d(1), d(4))
        assertEquals(mapOf(d(3) to "KRW"), TripCurrencies.normalize(mapOf(d(3) to "KRW", d(6) to "KRW"), "JPY", shorter))
    }
}
