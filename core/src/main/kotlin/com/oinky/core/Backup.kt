package com.oinky.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** RFC 4180 CSV: fields with commas, quotes or line breaks are quoted, quotes doubled. */
object Csv {
    fun row(values: List<Any?>): String = values.joinToString(",") { field(it?.toString().orEmpty()) }

    fun field(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || s != s.trim()) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else {
            s
        }

    /** Parses one CSV document (used to check exports round-trip). */
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row += cur.toString(); cur.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += cur.toString(); cur.clear(); rows += row; row = mutableListOf()
                }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row += cur.toString(); rows += row }
        return rows
    }
}

/** Naming and retention for automatic backups. */
object BackupFiles {
    const val PREFIX = "oinky-backup-"
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

    fun name(at: LocalDateTime): String = PREFIX + at.format(stamp) + ".zip"

    /** Backup files to delete so that only the newest [keep] remain. Ignores files Oinky didn't name. */
    fun toDelete(names: List<String>, keep: Int): List<String> =
        names.filter { it.startsWith(PREFIX) && it.endsWith(".zip") }
            .sortedDescending() // the timestamp sorts lexically
            .drop(keep)

    /** Whether an automatic backup is due: never made, or older than [everyDays]. */
    fun isDue(lastBackup: LocalDate?, today: LocalDate, everyDays: Long = 7): Boolean =
        lastBackup == null || !lastBackup.plusDays(everyDays).isAfter(today)
}

/**
 * Photos, stickers and receipts are stored as absolute paths inside the app's files folder,
 * which can differ on another phone or user profile. On restore the old root is swapped
 * for the new one.
 */
object PathRewrite {
    fun rewrite(path: String?, oldRoot: String, newRoot: String): String? {
        if (path == null || oldRoot == newRoot) return path
        val from = oldRoot.trimEnd('/') + "/"
        return if (path.startsWith(from)) newRoot.trimEnd('/') + "/" + path.removePrefix(from) else path
    }

    /** Rejects zip entry names that would escape the target folder ("zip slip"). */
    fun isSafeEntry(name: String): Boolean =
        name.isNotBlank() && !name.startsWith("/") && !name.contains('\\') &&
            name.split('/').none { it == ".." }
}
