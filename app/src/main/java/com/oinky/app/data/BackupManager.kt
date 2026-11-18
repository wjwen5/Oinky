package com.oinky.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import androidx.sqlite.db.SimpleSQLiteQuery
import com.oinky.core.BackupFiles
import com.oinky.core.Csv
import com.oinky.core.PathRewrite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** What a backup file contains, read from its manifest before restoring. */
data class BackupInfo(val createdAt: Instant?, val entries: Int, val days: Int, val files: Int, val dbVersion: Int)

/**
 * Full backups as a single .zip:
 *
 * ```
 * manifest.properties     format, app, database version, files folder, counts, settings
 * database/oinky.db       the Room database, checkpointed so it is self-contained
 * files/photos|stickers|receipts|covers/…   images referenced by the database
 * export/transactions.csv, export/diary.csv  human-readable copies (open in any spreadsheet)
 * ```
 *
 * Restoring replaces the database and images, fixes image paths if the files folder differs
 * (another phone or user profile), restores settings, then the app restarts.
 */
class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: Settings,
) {
    private val filesRoot: File get() = context.filesDir
    private val dbFile: File get() = context.getDatabasePath(AppDatabase.FILE_NAME)

    // ---- Writing --------------------------------------------------------------------------

    /** Writes a full backup to [out]. Runs on the IO dispatcher. */
    suspend fun writeBackup(out: OutputStream) = withContext(Dispatchers.IO) {
        // Fold the write-ahead log into the main file so a single file holds everything.
        db.query(SimpleSQLiteQuery("PRAGMA wal_checkpoint(TRUNCATE)")).use { it.moveToFirst() }

        val txns = db.txns().all()
        val days = db.days().all()
        val images = IMAGE_DIRS.flatMap { dir -> File(filesRoot, dir).walkTopDown().filter { it.isFile }.toList() }

        ZipOutputStream(out.buffered()).use { zip ->
            val manifest = Properties().apply {
                setProperty("format", FORMAT.toString())
                setProperty("app", context.packageName)
                setProperty("dbVersion", AppDatabase.VERSION.toString())
                setProperty("createdAt", Instant.now().toString())
                setProperty("filesRoot", filesRoot.absolutePath)
                setProperty("entries", txns.size.toString())
                setProperty("days", days.size.toString())
                setProperty("files", images.size.toString())
                settings.snapshot().forEach { (k, v) -> setProperty("setting.$k", v) }
            }
            zip.putNextEntry(ZipEntry(MANIFEST))
            manifest.store(zip, "Oinky backup")
            zip.closeEntry()

            zip.putNextEntry(ZipEntry(DB_ENTRY))
            dbFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()

            images.forEach { f ->
                zip.putNextEntry(ZipEntry("files/" + f.relativeTo(filesRoot).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }

            zip.putNextEntry(ZipEntry("export/transactions.csv"))
            zip.write(transactionsCsv(txns).toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("export/diary.csv"))
            zip.write(diaryCsv(days).toByteArray())
            zip.closeEntry()
        }
    }

    /** "Back up now": the user picked [uri] in the system save dialog (Downloads, Drive…). */
    suspend fun backupTo(uri: Uri) {
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { writeBackup(it) }
        }
        settings.markBackedUp()
    }

    /** Spending as a spreadsheet-friendly CSV (UTF-8 with BOM so Excel shows emoji/currency symbols). */
    suspend fun exportCsv(uri: Uri) = withContext(Dispatchers.IO) {
        val csv = transactionsCsv(db.txns().all())
        context.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            out.write(csv.toByteArray())
        }
    }

    /**
     * Weekly automatic backup into the folder the user chose; keeps the newest [keep] backups.
     * Returns the file name written.
     */
    suspend fun autoBackup(keep: Int = 5): String = withContext(Dispatchers.IO) {
        val tree = Uri.parse(settings.autoBackupFolder.value ?: error("No backup folder chosen"))
        val resolver = context.contentResolver
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
        val name = BackupFiles.name(LocalDateTime.now())
        val doc = DocumentsContract.createDocument(resolver, dir, "application/zip", name)
            ?: error("Couldn't create a file in the backup folder")
        resolver.openOutputStream(doc, "wt")!!.use { writeBackup(it) }

        // Prune older automatic backups; files Oinky didn't name are never touched.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val existing = mutableMapOf<String, String>() // name -> documentId
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c -> while (c.moveToNext()) existing[c.getString(1)] = c.getString(0) }
        BackupFiles.toDelete(existing.keys.toList(), keep).forEach { old ->
            runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, existing.getValue(old))) }
        }
        settings.markBackedUp()
        name
    }

    /** Runs the automatic backup if a folder is set and the last backup is a week old. */
    suspend fun autoBackupIfDue(): Boolean {
        if (settings.autoBackupFolder.value == null) return false
        val last = settings.lastBackupAt.value?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        if (!BackupFiles.isDue(last, LocalDate.now())) return false
        autoBackup()
        return true
    }

    // ---- Restoring ------------------------------------------------------------------------

    /** Reads a backup's manifest so the user can confirm what they're restoring. */
    suspend fun inspect(uri: Uri): BackupInfo = withContext(Dispatchers.IO) {
        withLocalCopy(uri) { zip -> info(readManifest(zip)) }
    }

    /**
     * Replaces everything with the backup at [uri]. The current data is first saved to
     * files/backups/before-restore.zip. The database is closed afterwards, so the caller must
     * restart the app (see [com.oinky.app.restartApp]).
     */
    suspend fun restore(uri: Uri) = withContext(Dispatchers.IO) {
        withLocalCopy(uri) { zip ->
            val manifest = readManifest(zip)
            check(zip.getEntry(DB_ENTRY) != null) { "This backup has no database in it." }

            // Safety net: keep what's on the phone now, in case this was the wrong file.
            File(filesRoot, "backups").mkdirs()
            File(filesRoot, "backups/before-restore.zip").outputStream().use { writeBackup(it) }

            db.close()
            listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
            zip.getInputStream(zip.getEntry(DB_ENTRY)).use { input -> dbFile.outputStream().use { input.copyTo(it) } }

            IMAGE_DIRS.forEach { File(filesRoot, it).deleteRecursively() }
            val rootCanonical = filesRoot.canonicalPath + File.separator
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith("files/") && PathRewrite.isSafeEntry(it.name) }
                .forEach { entry ->
                    val target = File(filesRoot, entry.name.removePrefix("files/"))
                    // Belt and braces against zip-slip: the resolved path must stay inside files/.
                    if (!target.canonicalPath.startsWith(rootCanonical)) return@forEach
                    target.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }

            val oldRoot = manifest.getProperty("filesRoot") ?: filesRoot.absolutePath
            val newRoot = filesRoot.absolutePath
            rewriteImagePaths(oldRoot, newRoot)
            settings.restore(
                manifest.stringPropertyNames().filter { it.startsWith("setting.") }
                    .associate { it.removePrefix("setting.") to manifest.getProperty(it) },
            ) { PathRewrite.rewrite(it, oldRoot, newRoot) }
        }
    }

    private fun readManifest(zip: ZipFile): Properties {
        val entry = zip.getEntry(MANIFEST) ?: error("This isn't an Oinky backup file.")
        val p = Properties().apply { zip.getInputStream(entry).use { load(it) } }
        check(p.getProperty("app") == context.packageName) { "This backup is from a different app." }
        val version = p.getProperty("dbVersion")?.toIntOrNull() ?: error("This backup is damaged.")
        // Older backups are fine: Room migrates them when the database opens.
        check(version <= AppDatabase.VERSION) { "This backup was made with a newer version of Oinky. Update the app first." }
        return p
    }

    private fun info(p: Properties) = BackupInfo(
        createdAt = p.getProperty("createdAt")?.let { runCatching { Instant.parse(it) }.getOrNull() },
        entries = p.getProperty("entries")?.toIntOrNull() ?: 0,
        days = p.getProperty("days")?.toIntOrNull() ?: 0,
        files = p.getProperty("files")?.toIntOrNull() ?: 0,
        dbVersion = p.getProperty("dbVersion")?.toIntOrNull() ?: 0,
    )

    /** ZipFile needs random access, so copy the picked document to the cache first. */
    private inline fun <T> withLocalCopy(uri: Uri, block: (ZipFile) -> T): T {
        val tmp = File(context.cacheDir, "restore-${System.nanoTime()}.zip")
        try {
            context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            return ZipFile(tmp).use(block)
        } catch (e: java.util.zip.ZipException) {
            error("This file isn't a valid backup (${e.message}).")
        } finally {
            tmp.delete()
        }
    }

    /** Image paths are absolute; point them at this install's files folder. Runs before Room reopens. */
    private fun rewriteImagePaths(oldRoot: String, newRoot: String) {
        if (oldRoot == newRoot) return
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { sql ->
            listOf(
                "photos" to "path", "stickers" to "path",
                "transactions" to "receiptPath", "trips" to "coverPhotoPath",
            ).forEach { (table, column) ->
                sql.rawQuery("SELECT id, $column FROM $table WHERE $column IS NOT NULL", null).use { c ->
                    while (c.moveToNext()) {
                        val fixed = PathRewrite.rewrite(c.getString(1), oldRoot, newRoot)
                        sql.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf(fixed, c.getLong(0)))
                    }
                }
            }
        }
    }

    // ---- CSV ------------------------------------------------------------------------------

    private suspend fun transactionsCsv(txns: List<TxnEntity>): String {
        val trips = db.trips().all().associateBy { it.id }
        val header = listOf(
            "date", "type", "category", "note", "merchant", "amount", "currency",
            "amount_main", "main_currency", "trip", "recurring",
        )
        return buildString {
            appendLine(Csv.row(header))
            txns.sortedWith(compareBy({ it.epochDay }, { it.createdAt })).forEach { t ->
                appendLine(
                    Csv.row(
                        listOf(
                            LocalDate.ofEpochDay(t.epochDay), t.type.name.lowercase(), t.category.label, t.note, t.merchant,
                            t.amount.toPlainString(), t.currency,
                            if (t.converted) t.baseAmount.toPlainString() else "", t.baseCurrency,
                            t.tripId?.let { trips[it]?.name }, if (t.recurringId != null) "yes" else "",
                        ),
                    ),
                )
            }
        }
    }

    private fun diaryCsv(days: List<DayEntry>): String = buildString {
        appendLine(Csv.row(listOf("date", "mood", "mood_score", "note")))
        days.filter { it.moodScore != null || it.note.isNotBlank() }.forEach { d ->
            appendLine(Csv.row(listOf(d.date, d.mood?.label, d.moodScore, d.note)))
        }
    }

    companion object {
        const val FORMAT = 1
        private const val MANIFEST = "manifest.properties"
        private const val DB_ENTRY = "database/oinky.db"

        /** Folders under files/ holding images referenced by the database. */
        val IMAGE_DIRS = listOf("photos", "stickers", "receipts", "covers")
    }
}
