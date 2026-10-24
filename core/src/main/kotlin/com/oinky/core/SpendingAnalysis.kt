package com.oinky.core

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** One expense as far as spending analysis cares; [amount] is in the main currency. */
data class SpendEntry(
    val id: Long,
    val date: LocalDate,
    val note: String,
    val merchant: String?,
    val category: Category,
    val amount: BigDecimal,
)

/** Spending grouped under one keyword, e.g. "dinner" or "grab". */
data class KeywordSpend(
    val keyword: String,
    val total: BigDecimal,
    val count: Int,
    /** Share of the analysed total, 0..1. */
    val share: Double,
    /** Entries behind the keyword, largest first. */
    val entries: List<SpendEntry>,
)

data class MonthTotal(val month: YearMonth, val total: BigDecimal)

object SpendingAnalysis {

    /**
     * Groups entries by what they were for, so "Dinner", "dinner with Mei" and "dinner at hawker"
     * all count as **dinner**. The keyword is, in order of preference:
     *  1. a known keyword found in the note or merchant (the same table that picks categories,
     *     including the user's learned phrases),
     *  2. the merchant,
     *  3. the first few words of the note.
     * Results are sorted by total spent, most first; ties go to the more frequent keyword.
     */
    fun byKeyword(entries: List<SpendEntry>, classifier: CategoryClassifier = CategoryClassifier()): List<KeywordSpend> {
        val total = entries.fold(BigDecimal.ZERO) { a, e -> a + e.amount }
        return entries
            .groupBy { keywordOf(it, classifier) }
            .map { (key, list) ->
                val sum = list.fold(BigDecimal.ZERO) { a, e -> a + e.amount }
                KeywordSpend(
                    keyword = key,
                    total = sum,
                    count = list.size,
                    share = if (total.signum() == 0) 0.0 else sum.toDouble() / total.toDouble(),
                    entries = list.sortedWith(compareByDescending<SpendEntry> { it.amount }.thenByDescending { it.date }),
                )
            }
            .sortedWith(compareByDescending<KeywordSpend> { it.total }.thenByDescending { it.count }.thenBy { it.keyword })
    }

    fun keywordOf(e: SpendEntry, classifier: CategoryClassifier = CategoryClassifier()): String {
        val text = listOfNotNull(e.note, e.merchant).joinToString(" ")
        classifier.classify(text).matchedKeyword?.let { return label(it) }
        e.merchant?.let(::clean)?.takeIf { it.isNotEmpty() }?.let { return label(it) }
        // Drop quantity-ish words ("2x", "3pcs", "500ml") before tidying, then filler words.
        val noQuantities = e.note.split(Regex("\\s+")).filterNot { w -> w.any(Char::isDigit) }.joinToString(" ")
        val words = clean(noQuantities).split(' ').filter { it.isNotEmpty() && it !in FILLER }
        return if (words.isEmpty()) NO_DESCRIPTION else label(words.take(3).joinToString(" "))
    }

    /** Totals per calendar month, oldest first, including months with nothing spent. */
    fun monthlyTotals(entries: List<SpendEntry>, months: List<YearMonth>): List<MonthTotal> {
        val byMonth = entries.groupBy { YearMonth.from(it.date) }
        return months.map { m -> MonthTotal(m, byMonth[m].orEmpty().fold(BigDecimal.ZERO) { a, e -> a + e.amount }) }
    }

    const val NO_DESCRIPTION = "(no description)"

    private val FILLER = setOf("a", "an", "the", "for", "on", "at", "with", "and", "to", "of", "my", "some")

    private fun clean(s: String) = s.lowercase()
        .replace(Regex("[^\\p{L} &'-]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun label(s: String) = s.trim().lowercase().replaceFirstChar { it.uppercase() }
}
