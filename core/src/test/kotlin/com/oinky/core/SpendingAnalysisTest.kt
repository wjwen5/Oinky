package com.oinky.core

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class SpendingAnalysisTest {
    private var nextId = 1L
    private fun e(note: String, amount: String, merchant: String? = null, day: Int = 1, cat: Category = Category.FOOD) =
        SpendEntry(nextId++, LocalDate.of(2026, 10, day), note, merchant, cat, BigDecimal(amount))

    @Test fun `groups variations of the same thing under one keyword, most spent first`() {
        val entries = listOf(
            e("Dinner", "40"), e("dinner with Mei", "55"), e("Dinner at hawker", "8"),
            e("Coffee", "6"), e("kopi", "2"), e("Coffee", "6"),
            e("Lunch", "12"),
        )
        val ks = SpendingAnalysis.byKeyword(entries)
        assertEquals(listOf("Dinner", "Coffee", "Lunch", "Kopi"), ks.map { it.keyword })
        assertEquals(BigDecimal("103"), ks[0].total)
        assertEquals(3, ks[0].count)
        assertEquals(103.0 / 129.0, ks[0].share, 1e-9)
        // Entries inside a keyword are largest first.
        assertEquals(listOf("55", "40", "8"), ks[0].entries.map { it.amount.toPlainString() })
    }

    @Test fun `falls back to merchant, then the note's first words`() {
        assertEquals("Mustafa", SpendingAnalysis.keywordOf(e("random stuff", "10", merchant = "Mustafa", cat = Category.OTHER)))
        assertEquals("Fridge magnets", SpendingAnalysis.keywordOf(e("fridge magnets 2x!", "10", cat = Category.SHOPPING)))
        assertEquals("Phone", SpendingAnalysis.keywordOf(e("phone case", "10", cat = Category.SHOPPING))) // known keyword wins
        assertEquals("Scented candle set", SpendingAnalysis.keywordOf(e("the scented candle set extra", "10", cat = Category.SHOPPING)))
        assertEquals(SpendingAnalysis.NO_DESCRIPTION, SpendingAnalysis.keywordOf(e("", "10", cat = Category.OTHER)))
    }

    @Test fun `learned phrases win`() {
        val learned = CategoryClassifier(mapOf("bak kut teh" to Category.FOOD))
        assertEquals("Bak kut teh", SpendingAnalysis.keywordOf(e("bak kut teh with family", "30"), learned))
    }

    @Test fun `ties go to the more frequent keyword`() {
        val ks = SpendingAnalysis.byKeyword(listOf(e("Taxi", "20", cat = Category.TRANSPORT), e("Grab", "10", cat = Category.TRANSPORT), e("grab", "10", cat = Category.TRANSPORT)))
        assertEquals(listOf("Grab", "Taxi"), ks.map { it.keyword })
    }

    @Test fun `monthly totals include empty months`() {
        val entries = listOf(
            SpendEntry(1, LocalDate.of(2026, 8, 3), "Dinner", null, Category.FOOD, BigDecimal("10")),
            SpendEntry(2, LocalDate.of(2026, 10, 3), "Dinner", null, Category.FOOD, BigDecimal("7")),
            SpendEntry(3, LocalDate.of(2026, 10, 9), "Lunch", null, Category.FOOD, BigDecimal("5")),
        )
        val months = (2 downTo 0).map { YearMonth.of(2026, 10).minusMonths(it.toLong()) }
        assertEquals(
            listOf(BigDecimal("10"), BigDecimal.ZERO, BigDecimal("12")),
            SpendingAnalysis.monthlyTotals(entries, months).map { it.total },
        )
    }
}
