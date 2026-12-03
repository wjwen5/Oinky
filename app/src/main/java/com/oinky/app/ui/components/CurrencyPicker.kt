@file:OptIn(ExperimentalMaterial3Api::class)

package com.oinky.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oinky.core.Currencies
import com.oinky.core.CustomCurrency
import com.oinky.core.RateTable
import kotlinx.coroutines.launch

/**
 * A button showing the selected currency; tapping it opens a searchable list of every currency.
 * [extra] codes (e.g. the main currency) are suggested at the top along with the user's starred ones.
 */
@Composable
fun CurrencyPicker(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier, extra: List<String> = emptyList()) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }) {
            Text(selected)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose currency")
        }
    }
    if (open) {
        CurrencyPickerSheet(
            selected = selected, suggested = extra,
            onDismiss = { open = false },
            onSelect = { onSelect(it); open = false },
        )
    }
}

/**
 * Search by code ("thb"), name ("baht"), country ("thailand") or symbol ("฿"). Starred currencies
 * ("My currencies") come first; currencies without a live or manual rate are marked.
 */
@Composable
fun CurrencyPickerSheet(
    selected: String?,
    suggested: List<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    title: String = "Choose a currency",
) {
    val c = appContainer()
    val mine by c.settings.myCurrencies.collectAsState()
    val custom by c.settings.customCurrencies.collectAsState()
    val table by remember { c.rates.observeTable() }.collectAsState(initial = null)
    var query by remember { mutableStateOf("") }
    var addingCustom by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Everything we can offer: today's ISO currencies, anything the rate service knows, custom ones.
    val all = remember(table, custom) {
        (Currencies.allCodes + table?.rates?.keys.orEmpty() + custom.map { it.code }).distinct()
            .filter { it.length in 3..6 }
    }
    val top = (listOfNotNull(selected) + suggested + mine).distinct()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text("Code, name, country or symbol") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                if (query.isBlank()) {
                    item { Header("Suggested · ★ = my currencies") }
                    items(top, key = { "top-$it" }) { code ->
                        CurrencyRow(code, code == selected, code in mine, table, onSelect) { c.settings.toggleMyCurrency(code) }
                    }
                    item { Header("All currencies") }
                    items(all.sorted().filter { it !in top }, key = { "all-$it" }) { code ->
                        CurrencyRow(code, false, code in mine, table, onSelect) { c.settings.toggleMyCurrency(code) }
                    }
                } else {
                    val hits = Currencies.search(query, all)
                    if (hits.isEmpty()) {
                        item {
                            Text(
                                "No currency matches “$query”. You can add it as your own currency below.",
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                    items(hits, key = { "hit-$it" }) { code ->
                        CurrencyRow(code, code == selected, code in mine, table, onSelect) { c.settings.toggleMyCurrency(code) }
                    }
                }
                item {
                    TextButton(onClick = { addingCustom = true }, modifier = Modifier.padding(vertical = 8.dp)) {
                        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                        Text("  Add your own currency…")
                    }
                }
            }
        }
    }

    if (addingCustom) {
        CustomCurrencyDialog(
            initial = null,
            prefillCode = query.trim().uppercase().takeIf { CustomCurrency.CODE.matches(it) },
            onDismiss = { addingCustom = false },
            onSaved = { saved -> addingCustom = false; onSelect(saved.code) },
        )
    }
}

@Composable
private fun Header(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
)

@Composable
private fun CurrencyRow(
    code: String,
    isSelected: Boolean,
    starred: Boolean,
    table: RateTable?,
    onSelect: (String) -> Unit,
    onToggleStar: () -> Unit,
) {
    val custom = Currencies.custom[code]
    val hasRate = table == null || table.has(code) // before the first download, don't alarm anyone
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .clickable { onSelect(code) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Text(Currencies.symbol(code)?.take(4) ?: code, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("$code · ${Currencies.name(code)}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when {
                custom != null -> custom.rate?.let { "Your currency · 1 $code = ${it.toPlainString()} ${custom.rateRef}" } ?: "Your currency · no rate set"
                !hasRate -> "No live rate: entries won't be converted"
                else -> Currencies.countriesByCode[code].orEmpty().take(3).joinToString(", ")
            }
            if (sub.isNotEmpty()) {
                Text(
                    sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (!hasRate && custom == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onToggleStar) {
            Icon(
                if (starred) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = if (starred) "Remove from my currencies" else "Add to my currencies",
                tint = if (starred) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Create or edit a user-defined currency: code, name, symbol, an optional manual rate
 * ("1 MILES = 0.015 SGD") and words quick entry should recognise.
 */
@Composable
fun CustomCurrencyDialog(
    initial: CustomCurrency?,
    prefillCode: String? = null,
    onDismiss: () -> Unit,
    onSaved: (CustomCurrency) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val c = appContainer()
    val main by c.settings.mainCurrency.collectAsState()
    var code by remember { mutableStateOf(initial?.code ?: prefillCode.orEmpty()) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var symbol by remember { mutableStateOf(initial?.symbol.orEmpty()) }
    var rate by remember { mutableStateOf(initial?.rate?.toPlainString().orEmpty()) }
    var ref by remember { mutableStateOf(initial?.rateRef ?: main) }
    var words by remember { mutableStateOf(initial?.aliases?.joinToString(", ").orEmpty()) }

    val codeOk = CustomCurrency.CODE.matches(code)
    val takenByIso = initial == null && code in Currencies.allCodes
    val rateValue = rate.replace(",", "").toBigDecimalOrNull()
    val valid = codeOk && name.isNotBlank() && (rate.isBlank() || (rateValue != null && rateValue.signum() > 0))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add your own currency" else "Edit ${initial.code}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    code, { code = it.uppercase().filter(Char::isLetter).take(6) },
                    label = { Text("Code (3–6 letters)") }, singleLine = true, enabled = initial == null,
                    isError = code.isNotEmpty() && !codeOk,
                    supportingText = {
                        Text(if (takenByIso) "$code is a real currency; your rate will replace the live one." else "e.g. MILES, PTS, VES")
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true,
                    placeholder = { Text("KrisFlyer miles") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(symbol, { symbol = it.take(4) }, label = { Text("Symbol (optional)") }, singleLine = true,
                    placeholder = { Text("✈") }, modifier = Modifier.fillMaxWidth())
                Text("Value (optional, needed to convert)", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1 ${code.ifBlank { "…" }} =")
                    OutlinedTextField(
                        rate, { rate = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                        singleLine = true, placeholder = { Text("0.015") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    CurrencyPicker(ref, { ref = it }, extra = listOf(main))
                }
                OutlinedTextField(
                    words, { words = it }, label = { Text("Quick-entry words (optional)") },
                    placeholder = { Text("miles, kf") }, singleLine = true,
                    supportingText = { Text("Comma-separated. “2000 miles upgrade” will then use this currency.") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Delete currency", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val saved = CustomCurrency(
                    code = code, name = name.trim(), symbol = symbol.trim().ifBlank { null },
                    rate = rateValue?.takeIf { rate.isNotBlank() }, rateRef = ref.takeIf { rate.isNotBlank() },
                    aliases = words.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() },
                )
                c.settings.saveCustomCurrency(saved)
                // Entries already in this currency pick up the new rate (app scope: the dialog closes now).
                c.appScope.launch { c.ledger.reconvertCurrency(saved.code) }
                onSaved(saved)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
