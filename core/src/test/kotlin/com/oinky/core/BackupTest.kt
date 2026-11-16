package com.oinky.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupTest {

    @Test fun `csv quotes only when needed and round-trips`() {
        assertEquals("Dinner,135.00,MYR", Csv.row(listOf("Dinner", "135.00", "MYR")))
        assertEquals("\"Dinner, with Mei\",\"She said \"\"hi\"\"\",", Csv.row(listOf("Dinner, with Mei", "She said \"hi\"", null)))
        val tricky = listOf("line one\nline two", " padded ", "🍜 ramen", "a,b", "\"q\"")
        val doc = Csv.row(listOf("note", "x", "y", "z", "w")) + "\n" + Csv.row(tricky) + "\n"
        assertEquals(listOf(listOf("note", "x", "y", "z", "w"), tricky), Csv.parse(doc))
    }

    @Test fun `backup names sort by time and old ones are pruned`() {
        val names = listOf(
            BackupFiles.name(LocalDateTime.of(2026, 11, 1, 9, 0)),
            BackupFiles.name(LocalDateTime.of(2026, 11, 15, 9, 0)),
            BackupFiles.name(LocalDateTime.of(2026, 10, 25, 21, 30)),
            BackupFiles.name(LocalDateTime.of(2026, 11, 8, 9, 0)),
            "my-notes.zip", // not ours: never deleted
        )
        assertEquals("oinky-backup-2026-11-15-0900.zip", names[1])
        assertEquals(listOf("oinky-backup-2026-11-01-0900.zip", "oinky-backup-2026-10-25-2130.zip"), BackupFiles.toDelete(names, keep = 2))
        assertEquals(emptyList(), BackupFiles.toDelete(names, keep = 5))
    }

    @Test fun `weekly backups are due after seven days or when never made`() {
        val today = LocalDate.of(2026, 11, 16)
        assertTrue(BackupFiles.isDue(null, today))
        assertFalse(BackupFiles.isDue(today.minusDays(6), today))
        assertTrue(BackupFiles.isDue(today.minusDays(7), today))
    }

    @Test fun `paths move to the new files folder`() {
        val old = "/data/user/0/com.oinky.app/files"
        val new = "/data/user/10/com.oinky.app/files"
        assertEquals("$new/photos/a.jpg", PathRewrite.rewrite("$old/photos/a.jpg", old, new))
        assertEquals("/sdcard/elsewhere.jpg", PathRewrite.rewrite("/sdcard/elsewhere.jpg", old, new))
        assertEquals("$old/x.png", PathRewrite.rewrite("$old/x.png", old, old))
        assertNull(PathRewrite.rewrite(null, old, new))
        // A sibling folder that merely shares the prefix is left alone.
        assertEquals("${old}2/a.jpg", PathRewrite.rewrite("${old}2/a.jpg", old, new))
    }

    @Test fun `zip slip entries are rejected`() {
        assertTrue(PathRewrite.isSafeEntry("files/photos/a.jpg"))
        assertTrue(PathRewrite.isSafeEntry("database/oinky.db"))
        assertFalse(PathRewrite.isSafeEntry("../../shared_prefs/x.xml"))
        assertFalse(PathRewrite.isSafeEntry("files/../../evil"))
        assertFalse(PathRewrite.isSafeEntry("/etc/passwd"))
        assertFalse(PathRewrite.isSafeEntry("files\\..\\evil"))
    }
}
