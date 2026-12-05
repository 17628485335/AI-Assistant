package com.example.core.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit

class TempFileCleanerTest {

    @Test
    fun `deletes expired matching files and keeps fresh protected or nonmatching ones`(@TempDir dir: Path) {
        val now = System.currentTimeMillis()
        val cutoff = now - TimeUnit.DAYS.toMillis(7)
        val expired = dir.resolve("expired.log")
        val fresh = dir.resolve("fresh.log")
        val protected = dir.resolve("protected.log")
        val other = dir.resolve("expired.txt")
        val nested = dir.resolve("nested/nested.log")
        Files.createDirectories(nested.parent)
        listOf(expired, fresh, protected, other, nested).forEach { Files.writeString(it, "x") }
        backdate(expired, now - TimeUnit.DAYS.toMillis(8))
        backdate(protected, now - TimeUnit.DAYS.toMillis(9))
        backdate(other, now - TimeUnit.DAYS.toMillis(10))
        backdate(nested, now - TimeUnit.DAYS.toMillis(8))
        backdate(fresh, now - TimeUnit.DAYS.toMillis(1))

        val result = TempFileCleaner.deleteExpired(
            root = dir,
            retainedUntil = cutoff,
            nameMatches = { it.endsWith(".log") },
            protected = setOf(protected),
        )

        assertEquals(4, result.scanned)
        assertEquals(2, result.deleted)
        assertEquals(2, result.skipped)
        assertEquals(0, result.failed)
        assertFalse(Files.exists(expired))
        assertFalse(Files.exists(nested))
        assertTrue(Files.exists(fresh))
        assertTrue(Files.exists(other))
        assertTrue(Files.exists(protected))
    }

    @Test
    fun `maxDepth limits cleanup to direct children`(@TempDir dir: Path) {
        val now = System.currentTimeMillis()
        val expired = dir.resolve("expired.tmp")
        val nested = dir.resolve("nested/expired.tmp")
        Files.createDirectories(nested.parent)
        Files.writeString(expired, "x")
        Files.writeString(nested, "x")
        backdate(expired, now - TimeUnit.DAYS.toMillis(2))
        backdate(nested, now - TimeUnit.DAYS.toMillis(2))

        val result = TempFileCleaner.deleteExpired(
            root = dir,
            retainedUntil = now - TimeUnit.DAYS.toMillis(1),
            nameMatches = { it.endsWith(".tmp") },
            maxDepth = 1,
        )

        assertEquals(1, result.deleted)
        assertFalse(Files.exists(expired))
        assertTrue(Files.exists(nested))
    }

    @Test
    fun `missing root is a no-op`(@TempDir dir: Path) {
        val result = TempFileCleaner.deleteExpired(dir.resolve("missing"), 0L)

        assertEquals(0, result.scanned)
        assertEquals(0, result.deleted)
        assertEquals(0, result.failed)
    }

    private fun backdate(path: Path, millis: Long) {
        Files.setLastModifiedTime(path, FileTime.fromMillis(millis))
    }
}
