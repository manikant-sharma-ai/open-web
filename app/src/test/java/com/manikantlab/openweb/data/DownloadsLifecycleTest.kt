package com.manikantlab.openweb.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for download sandbox paths, name allocation and job IDs. */
class DownloadsLifecycleTest {

    @Test
    fun sandboxFileRejectsTraversalAndSeparators() {
        val dir = Files.createTempDirectory("openweb-dl-test").toFile()
        try {
            val valid = File(dir, "report.pdf")
            valid.writeText("x")
            assertEquals(valid.canonicalFile, Downloads.sandboxFile(dir, "report.pdf")?.canonicalFile)

            listOf("", ".", "..", "../escape.txt", "sub/file.txt", "sub\\file.txt", "a\u0000b", "a\nb").forEach { name ->
                assertNull("Expected unsafe sandbox name rejected: $name", Downloads.sandboxFile(dir, name))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun uniqueFileAccountsForInFlightPartFiles() {
        val dir = Files.createTempDirectory("openweb-dl-unique").toFile()
        try {
            assertEquals("a.txt", Downloads.uniqueFile(dir, "a.txt").name)
            File(dir, "a.txt.part").writeText("")
            assertEquals("a (1).txt", Downloads.uniqueFile(dir, "a.txt").name)
            File(dir, "a (1).txt.part").writeText("")
            assertEquals("a (2).txt", Downloads.uniqueFile(dir, "a.txt").name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun downloadJobIdsAreStrictlyIncreasingForSameMillisecond() {
        val now = 1_700_000_000_000L
        val ids = (0 until 200).map { Downloads.nextJobId(now) }
        assertNotNull(ids)
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.first() >= now)
        for (i in 1 until ids.size) {
            assertTrue("IDs must increase: ${ids[i - 1]} -> ${ids[i]}", ids[i] > ids[i - 1])
        }
        assertTrue(Downloads.nextJobId(now - 10_000L) > ids.last())
    }
}
