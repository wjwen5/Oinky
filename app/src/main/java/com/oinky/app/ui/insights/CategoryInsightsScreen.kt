@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)

package com.oinky.app.ui.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.oinky.app.AppContainer
import com.oinky.app.data.TxnEntity
import com.oinky.app.ui.components.HeroCard
import com.oinky.app.ui.components.PaperCard
import com.oinky.app.ui.components.SectionTitle
import com.oinky.app.ui.components.containerViewModel
import com.oinky.app.ui.components.money
import com.oinky.app.ui.theme.Tokens
import com.oinky.core.Category
import com.oinky.core.KeywordSpend
import com.oinky.core.MonthTotal
import com.oinky.core.SpendEntry
import com.oinky.core.SpendingAnalysis
import com.oinky.core.TxnType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** How far back the category page looks, ending at the month opened from Insights. */
enum class Period(val months: Int) { MONTH(1), QUARTER(3), YEAR(12) }

data class CategoryInsightsState(
    val category: Category,
    val endMonth: YearMonth,
    val period: Period = Period.MONTH,
    val main: String = "SGD",
    val total: BigDecimal = BigDecimal.ZERO,
    /** All expenses in the period, for "x% of your spending". */
    val allSpending: BigDecimal = BigDecimal.ZERO,
    val count: Int = 0,
    val keywords: List<KeywordSpend> = emptyList(),
    /** This category's spend for each of the last 6 months (oldest first). */
    val trend: List<MonthTotal> = emptyList(),
    /** Original amounts/currencies by txn id, to show "¥1,500" next to the main-currency total. */
    val originals: Map<Long, TxnEntity> = emptyMap(),
    val loaded: Boolean = false,
)

class CategoryInsightsViewModel(c: AppContainer, private val category: Category, endMonth: YearMonth) : ViewModel() {
    private val period = MutableStateFlow(Period.MONTH)

    // Load a full year once; periods and the trend are all slices of it.
    private val yearStart = endMonth.minusMonths(11).atDay(1)
    private val end = endMonth.atEndOfMonth()

    val state: StateFlow<CategoryInsightsState> = combine(
        c.ledger.observeTxns(yearStart.toEpochDay(), end.toEpochDay()),
        c.settings.mainCurrency,
        period,
        flow { emit(c.ledger.classifier()) },
    ) { txns, main, p, classifier ->
        val from = endMonth.minusMonths((p.months - 1).toLong()).atDay(1)
        val expenses = txns.filter { it.type == TxnType.EXPENSE }
        val inPeriod = expenses.filter { !LocalDate.ofEpochDay(it.epochDay).isBefore(from) }
        val mine = inPeriod.filter { it.category == category }
        val entries = { list: List<TxnEntity> ->
            list.map { SpendEntry(it.id, LocalDate.ofEpochDay(it.epochDay), it.note, it.merchant, it.category, it.baseAmount) }
        }
        CategoryInsightsState(
            category = category,
            endMonth = endMonth,
            period = p,
            main = main,
            total = mine.fold(BigDecimal.ZERO) { a, t -> a + t.baseAmount },
            allSpending = inPeriod.fold(BigDecimal.ZERO) { a, t -> a + t.baseAmount },
            count = mine.size,
            keywords = SpendingAnalysis.byKeyword(entries(mine), classifier),
            trend = SpendingAnalysis.monthlyTotals(
                entries(expenses.filter { it.category == category }),
                (5 downTo 0).map { endMonth.minusMonths(it.toLong()) },
            ),
            originals = mine.associateBy { it.id },
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryInsightsState(category, endMonth))

    fun setPeriod(p: Period) { period.value = p }
}

@Composable
fun CategoryInsightsScreen(category: Category, month: YearMonth, onBack: () -> Unit, onOpenDay: (LocalDate) -> Unit) {
    val vm = containerViewModel(key = "cat-${category.name}-$month") { CategoryInsightsViewModel(it, category, month) }
    val s by vm.state.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(setOf<String>()) }
    val gutter = Tokens.Space.gutter

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("${category.emoji} ${category.label}", style = MaterialTheme.typography.headlineMedium) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.spacedBy(Tokens.Space.md)) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = gutter)) {
                    Period.entries.forEachIndexed { i, p ->
                        SegmentedButton(
                            selected = s.period == p, onClick = { vm.setPeriod(p); expanded = emptySet() },
                            shape = SegmentedButtonDefaults.itemShape(i, Period.entries.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            ),
                        ) {
                            Text(
                                when (p) {
                                    Period.MONTH -> month.format(DateTimeFormatter.ofPattern("MMM yyyy"))
                                    Period.QUARTER -> "3 months"
                                    Period.YEAR -> "12 months"
                                },
                            )
                        }
                    }
                }
            }
            item { Summary(s, Modifier.padding(horizontal = gutter)) }
            item { TrendCard(s, Modifier.padding(horizontal = gutter)) }
            item { SectionTitle("What you spent on") }
            if (s.loaded && s.keywords.isEmpty()) {
                item {
                    Text(
                        "No ${category.label.lowercase()} spending in this period.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = gutter),
                    )
                }
            }
            if (s.keywords.isNotEmpty()) {
                item {
                    PaperCard(Modifier.fillMaxWidth().padding(horizontal = gutter), padded = false) {
                        val max = s.keywords.first().total
                        s.keywords.forEachIndexed { i, k ->
                            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = Tokens.Space.md), color = MaterialTheme.colorScheme.outlineVariant)
                            val open = k.keyword in expanded
                            KeywordRow(i + 1, k, s.main, max, open) {
                                expanded = if (open) expanded - k.keyword else expanded + k.keyword
                            }
                            AnimatedVisibility(open) {
                                Column(Modifier.padding(start = 52.dp, end = Tokens.Space.md, bottom = Tokens.Space.sm)) {
                                    k.entries.forEach { e -> EntryRow(e, s.originals[e.id], s.main) { onOpenDay(e.date) } }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(Tokens.Space.xl)) }
        }
    }
}

@Composable
private fun Summary(s: CategoryInsightsState, modifier: Modifier) {
    HeroCard(modifier.fillMaxWidth()) {
        Text(
            when (s.period) {
                Period.MONTH -> "Spent in ${s.endMonth.format(DateTimeFormatter.ofPattern("MMMM"))}"
                Period.QUARTER -> "Spent in the last 3 months"
                Period.YEAR -> "Spent in the last 12 months"
            },
            style = MaterialTheme.typography.labelMedium,
        )
        Text(money(s.total, s.main), style = Tokens.Type.amountLg)
        if (s.count > 0) {
            val pct = if (s.allSpending.signum() == 0) 0 else
                s.total.multiply(BigDecimal(100)).divide(s.allSpending, 0, RoundingMode.HALF_UP).toInt()
            val avg = s.total.divide(BigDecimal(s.count), 2, RoundingMode.HALF_UP)
            Text(
                "$pct% of your spending · ${s.count} entr${if (s.count == 1) "y" else "ies"} · avg ${money(avg, s.main)}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** This category's spend per month, last 6 months; the opened month is highlighted. */
@Composable
private fun TrendCard(s: CategoryInsightsState, modifier: Modifier) {
    if (s.trend.isEmpty()) return
    val max = s.trend.maxOf { it.total }.takeIf { it.signum() > 0 } ?: BigDecimal.ONE
    PaperCard(modifier.fillMaxWidth()) {
        Text("Per month", style = MaterialTheme.typography.titleLarge)
        Row(
            Modifier.fillMaxWidth().height(140.dp).padding(top = Tokens.Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Space.sm),
            verticalAlignment = Alignment.Bottom,
        ) {
            s.trend.forEach { m ->
                val selected = m.month == s.endMonth
                val f = (m.total.toFloat() / max.toFloat()).coerceIn(0f, 1f)
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    if (m.total.signum() > 0) {
                        Text(
                            com.oinky.app.ui.components.compact(m.total), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        )
                    }
                    Box(
                        Modifier.fillMaxWidth().height((90 * maxOf(f, 0.03f)).dp)
                            .clip(RoundedCornerShape(topStart = Tokens.Radius.sm, topEnd = Tokens.Radius.sm))
                            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer),
                    )
                    Text(
                        m.month.format(DateTimeFormatter.ofPattern("MMM")), style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeywordRow(rank: Int, k: KeywordSpend, main: String, max: BigDecimal, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Tokens.Space.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$rank", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center, modifier = Modifier.width(28.dp),
        )
        Column(Modifier.weight(1f).padding(horizontal = Tokens.Space.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(k.keyword, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(
                    "  ${k.count}× · ${(k.share * 100).toInt()}%", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Box(
                    Modifier.fillMaxWidth((k.total.toFloat() / max.toFloat()).coerceIn(0.02f, 1f)).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Text(money(k.total, main), style = Tokens.Type.amountMd)
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = if (open) "Hide entries" else "Show entries")
    }
}

@Composable
private fun EntryRow(e: SpendEntry, original: TxnEntity?, main: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                original?.title ?: e.note, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                e.date.format(DateTimeFormatter.ofPattern("EEE d MMM")), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money(e.amount, main), style = Tokens.Type.amountMd)
            if (original != null && original.currency != main) {
                Text(
                    money(original.amount, original.currency), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
