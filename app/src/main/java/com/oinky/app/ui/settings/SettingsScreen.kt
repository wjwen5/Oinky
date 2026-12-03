@file:OptIn(ExperimentalMaterial3Api::class)

package com.oinky.app.ui.settings

import android.appwidget.AppWidgetManager
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import com.oinky.app.ui.components.CurrencyPickerSheet
import com.oinky.app.ui.components.CustomCurrencyDialog
import com.oinky.core.CustomCurrency
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import com.oinky.app.data.BackupInfo
import com.oinky.app.restartApp
import com.oinky.core.BackupFiles
import java.time.LocalDate
import java.time.LocalDateTime
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.clip
import com.oinky.app.ui.components.FaceIcon
import com.oinky.app.ui.components.StickerPickerSheet
import com.oinky.app.ui.components.appContainer
import com.oinky.core.MoodFace
import com.oinky.core.MoodPacks
import android.content.ComponentName
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.oinky.app.AppContainer
import com.oinky.app.ui.components.CurrencyPicker
import com.oinky.app.ui.components.containerViewModel
import com.oinky.app.widget.OinkyWidgetReceiver
import com.oinky.core.Currencies
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val main = c.settings.mainCurrency
    val diaryReminder = c.settings.diaryReminder
    val lastUpdated = c.rates.observeLastUpdated().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val table = c.rates.observeTable().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val _busy = MutableStateFlow<String?>(null)
    val busy = _busy.asStateFlow()

    fun refresh() = viewModelScope.launch {
        _busy.value = "Updating rates…"
        val r = c.rates.refresh()
        c.ledger.reconvertPending()
        _busy.value = if (r.isSuccess) null else "Couldn't reach the rate service. Using cached rates."
    }

    fun changeMain(code: String) = viewModelScope.launch {
        _busy.value = "Converting all entries to $code…"
        c.ledger.changeMainCurrency(code)
        _busy.value = null
    }

    fun setDiaryReminder(on: Boolean) = c.settings.setDiaryReminder(on)
}

@Composable
fun SettingsScreen() {
    val vm = containerViewModel { SettingsViewModel(it) }
    val main by vm.main.collectAsStateWithLifecycle()
    val reminder by vm.diaryReminder.collectAsStateWithLifecycle()
    val updated by vm.lastUpdated.collectAsStateWithLifecycle()
    val table by vm.table.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Main currency", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Everything is totalled in this currency. Entries keep their original amount, " +
                            "so you can switch any time.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    // The picker searches every currency, so no separate "other code" field is needed.
                    CurrencyPicker(main, { if (it != main) confirm = it })
                    MyCurrenciesSection()
                }
            }
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Exchange rates", style = MaterialTheme.typography.titleMedium)
                    Text(
                        updated?.let { (at, source) ->
                            "Updated ${DateUtils.getRelativeTimeSpanString(at)} from $source"
                        } ?: "Not downloaded yet",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    table?.let { t ->
                        listOf("MYR", "USD", "EUR", "JPY").filter { it != main }.take(3).forEach { code ->
                            t.convert(BigDecimal.ONE, code, main)?.let {
                                Text("1 $code = ${Currencies.format(it, main)}", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    Button(onClick = { vm.refresh() }, enabled = busy == null) { Text("Refresh now") }
                }
            }
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Evening diary nudge", style = MaterialTheme.typography.titleMedium)
                        Text("After 8pm, if today is still empty", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(reminder, vm::setDiaryReminder)
                }
            }
            BackupCard()
            MoodFacesCard()
            AppearanceCard()
            WidgetCard()
            busy?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }

    confirm?.let { code ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Switch to $code?") },
            text = { Text("All entries will be re-converted to $code using the latest rates.") },
            confirmButton = { TextButton(onClick = { vm.changeMain(code); confirm = null }) { Text("Switch") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun WidgetCard() {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    var manual by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🐷 Home-screen widget", style = MaterialTheme.typography.titleMedium)
            Text(
                "Log spending and today's mood without opening the app.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = {
                if (manager.isRequestPinAppWidgetSupported) {
                    manager.requestPinAppWidget(ComponentName(context, OinkyWidgetReceiver::class.java), null, null)
                } else {
                    manual = true
                }
            }) { Text("Add to home screen") }
            if (manual) {
                Text(
                    "Your launcher doesn't support adding it from here: long-press the home screen → Widgets → Oinky.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Pick a pack or make each mood face your own: any emoji, or a sticker from your library. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodFacesCard() {
    val settings = appContainer().settings
    val faces by settings.moodFaces.collectAsState()
    var editing by remember { mutableStateOf<MoodFace?>(null) }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Mood faces", style = MaterialTheme.typography.titleLarge)
            Text("Tap a face to change it to any emoji or one of your stickers.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                faces.sortedByDescending { it.score }.forEach { face ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(MaterialTheme.shapes.large).clickable { editing = face }.padding(6.dp),
                    ) {
                        FaceIcon(face, 40.dp)
                        Text(face.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MoodPacks.all.forEach { pack ->
                    FilterChip(
                        selected = faces.sortedByDescending { it.score }.map { it.emoji to it.stickerPath } ==
                            pack.toFaces().map { it.emoji to null },
                        onClick = { settings.setMoodFaces(pack.toFaces()) },
                        label = { Text("${pack.faces.first().first} ${pack.name}") },
                    )
                }
            }
        }
    }
    editing?.let { face ->
        MoodFaceDialog(face, onDismiss = { editing = null }, onSave = { settings.setMoodFace(it); editing = null })
    }
}

@Composable
private fun MoodFaceDialog(initial: MoodFace, onDismiss: () -> Unit, onSave: (MoodFace) -> Unit) {
    var emoji by remember { mutableStateOf(initial.emoji) }
    var label by remember { mutableStateOf(initial.label) }
    var sticker by remember { mutableStateOf(initial.stickerPath) }
    var picking by remember { mutableStateOf(false) }
    val preview = MoodFace(initial.score, emoji, label, sticker)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { FaceIcon(preview, 56.dp) },
        title = { Text("Mood ${initial.score} of 5") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    emoji, { emoji = it.take(8); sticker = null }, label = { Text("Emoji") }, singleLine = true,
                    supportingText = { Text("Use your keyboard's emoji picker") }, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(label, { label = it.take(20) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { picking = true }) { Text(if (sticker == null) "Use a sticker" else "Change sticker") }
                    if (sticker != null) TextButton(onClick = { sticker = null }) { Text("Use emoji") }
                }
            }
        },
        confirmButton = { TextButton(enabled = emoji.isNotBlank() && label.isNotBlank(), onClick = { onSave(preview) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (picking) {
        StickerPickerSheet(
            title = "Choose a sticker for “$label”",
            onDismiss = { picking = false },
            onPick = { sticker = it.path; picking = false },
        )
    }
}

@Composable
private fun AppearanceCard() {
    val settings = appContainer().settings
    val wallpaper by settings.wallpaperColors.collectAsState()
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Wallpaper colours", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Use your wallpaper's colours instead of Oinky pink"
                    else "Needs Android 12 or newer",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(wallpaper, settings::setWallpaperColors, enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        }
    }
}

/**
 * Backup & restore: a full .zip you can save anywhere (Downloads, Google Drive…), weekly
 * automatic backups to a folder, a spreadsheet export, and restore with a confirmation step.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupCard() {
    val c = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lastBackup by c.settings.lastBackupAt.collectAsState()
    val folder by c.settings.autoBackupFolder.collectAsState()
    val autoError by c.settings.backupError.collectAsState()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<Pair<Uri, BackupInfo>?>(null) }

    fun launchTask(label: String, block: suspend () -> String) {
        busy = label
        message = null
        scope.launch {
            message = try { block() } catch (e: Exception) { "⚠️ ${e.message ?: "Something went wrong"}" }
            busy = null
        }
    }

    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) launchTask("Backing up…") { c.backups.backupTo(uri); "Backup saved ✓" }
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) launchTask("Exporting…") { c.backups.exportCsv(uri); "Spending exported ✓" }
    }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) launchTask("Reading backup…") { pendingRestore = uri to c.backups.inspect(uri); "" }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Keep access across restarts so the weekly worker can write here.
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            c.settings.setAutoBackupFolder(uri.toString())
            c.settings.setBackupError(null)
            launchTask("Backing up…") { "First automatic backup saved: ${c.backups.autoBackup()}" }
        }
    }

    val stale = lastBackup == null || System.currentTimeMillis() - lastBackup!! > 30L * 24 * 3600 * 1000
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Backup & export", style = MaterialTheme.typography.titleLarge)
            Text(
                lastBackup?.let { "Last backup ${DateUtils.getRelativeTimeSpanString(it)}" }
                    ?: "No backup yet. Your diary only lives on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { saveBackup.launch(BackupFiles.name(LocalDateTime.now())) }, enabled = busy == null) { Text("Back up now") }
                FilledTonalButton(onClick = { pickBackup.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = busy == null) {
                    Text("Restore…")
                }
                FilledTonalButton(onClick = { saveCsv.launch("oinky-spending-${LocalDate.now()}.csv") }, enabled = busy == null) {
                    Text("Export CSV")
                }
            }
            Text(
                "Tip: in the save dialog, choose Google Drive (or email it to yourself) so a copy survives even if you lose your phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Weekly automatic backup", style = MaterialTheme.typography.titleMedium)
                    Text(
                        folder?.let { "To ${folderName(it)} · keeps the last 5" } ?: "Saves a backup to a folder you choose every week",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = folder != null,
                    onCheckedChange = { on -> if (on) pickFolder.launch(null) else c.settings.setAutoBackupFolder(null) },
                    enabled = busy == null,
                )
            }
            if (folder != null) {
                TextButton(onClick = { pickFolder.launch(null) }, enabled = busy == null) { Text("Change folder") }
            }
            autoError?.let {
                Text("⚠️ Last automatic backup failed: $it. Try choosing the folder again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            busy?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            message?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }

    pendingRestore?.let { (uri, info) ->
        val made = info.createdAt?.let { DateUtils.getRelativeTimeSpanString(it.toEpochMilli()) } ?: "an unknown date"
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore this backup?") },
            text = {
                Text(
                    "Backup from $made: ${info.entries} money entries, ${info.days} diary days, ${info.files} photos & stickers.\n\n" +
                        "Everything on this phone will be replaced by it. Your current data is saved first " +
                        "(files/backups/before-restore.zip inside the app), and Oinky will restart.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    launchTask("Restoring…") {
                        c.backups.restore(uri)
                        restartApp(context)
                        ""
                    }
                }) { Text("Replace & restart", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }
}

/** A readable name for a chosen folder, e.g. "Documents/Oinky", from its tree URI. */
private fun folderName(uri: String): String = runCatching {
    DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfter(':').ifBlank { "the chosen folder" }
}.getOrDefault("the chosen folder")

/** Starred currencies (shown first everywhere, typeable in lowercase) and the user's own currencies. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyCurrenciesSection() {
    val c = appContainer()
    val mine by c.settings.myCurrencies.collectAsState()
    val custom by c.settings.customCurrencies.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CustomCurrency?>(null) }
    var creating by remember { mutableStateOf(false) }

    Text("My currencies", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Shown first in every currency list. In quick entry you can type their codes in lowercase, e.g. “50 aed”.",
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        mine.forEach { code ->
            InputChip(
                selected = false, onClick = {},
                label = { Text("${Currencies.symbol(code) ?: ""} $code".trim()) },
                trailingIcon = {
                    Icon(Icons.Filled.Close, "Remove $code", Modifier.size(16.dp).clickable { c.settings.toggleMyCurrency(code) })
                },
            )
        }
        AssistChip(onClick = { adding = true }, label = { Text("Add") }, leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
    }

    Text("Your own currencies", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "For anything the rate service doesn't cover, such as airline miles or loyalty points. Set what one unit is worth and Oinky converts it like any other currency.",
        style = MaterialTheme.typography.bodySmall,
    )
    custom.forEach { cur ->
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { editing = cur }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("${cur.symbol?.let { "$it " } ?: ""}${cur.code} · ${cur.name}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    cur.rate?.let { "1 ${cur.code} = ${it.toPlainString()} ${cur.rateRef}" } ?: "No rate set: entries aren't converted",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (cur.rate == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("Edit", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
    TextButton(onClick = { creating = true }) { Text("+ Add your own currency") }

    if (adding) {
        CurrencyPickerSheet(
            selected = null, suggested = emptyList(), title = "Add to my currencies",
            onDismiss = { adding = false },
            onSelect = { code -> if (code !in mine) c.settings.toggleMyCurrency(code); adding = false },
        )
    }
    if (creating) {
        CustomCurrencyDialog(initial = null, onDismiss = { creating = false }, onSaved = { creating = false })
    }
    editing?.let { cur ->
        CustomCurrencyDialog(
            initial = cur,
            onDismiss = { editing = null },
            onSaved = { editing = null },
            onDelete = { c.settings.deleteCustomCurrency(cur.code); editing = null },
        )
    }
}
