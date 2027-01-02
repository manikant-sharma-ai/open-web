package com.manikantlab.openweb.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for download URL validation and redirect hardening. */
class DownloadsTest {

    @Test
    fun allowedDownloadUrlRequiresWellFormedPublicHttps() {
        assertTrue(Downloads.isAllowedDownloadUrl("https://example.com/file.pdf"))
        assertTrue(Downloads.isAllowedDownloadUrl("http://example.com/file.pdf"))
        assertTrue(Downloads.isAllowedDownloadUrl("https://cdn.example.com:8443/a/b.zip?x=1"))
        assertTrue(Downloads.isAllowedDownloadUrl("https://8.8.8.8/file.bin"))
        assertTrue(Downloads.isAllowedDownloadUrl("https://[2001:4860:4860::8888]/file"))

        val rejected = listOf(
            "",
            "not a url",
            "ftp://example.com/file",
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "https://",
            "https:///path",
            "https://exa mple.com/file",
            "https://%zz.example.com/file",
            "https://example.com%2f.evil.com/file",
            "https://example.com\\@evil.com/file",
            "https://example.com:0/file",
            "https://example.com:99999/file",
            "https://example.com:abc/file",
            "http://localhost:6080/file",
            "https://localhost:6080/file",
            "https://127.0.0.1/file",
            "https://192.168.1.1/file",
            "https://10.0.0.1/file",
            "https://169.254.169.254/latest/meta-data",
            "https://[::1]/file",
            "https://openweb.local/p/abc",
            "https://user@example.com/file",
            "https://user:pass@example.com/file"
        )
        rejected.forEach { url ->
            assertFalse("Expected rejected download URL: $url", Downloads.isAllowedDownloadUrl(url))
        }
    }

    @Test
    fun redirectResolutionStaysOnPublicHttpsAndRejectsLocalTargets() {
        assertEquals(
            "https://example.com/b",
            Downloads.resolveRedirectUrl("https://example.com/a", "/b")
        )
        assertEquals(
            "https://example.com/b",
            Downloads.resolveRedirectUrl("https://example.com/dir/a", "../b")
        )
        assertEquals(
            "https://cdn.example.com/file.zip?x=1",
            Downloads.resolveRedirectUrl("https://example.com/a", "https://cdn.example.com/file.zip?x=1")
        )
        assertEquals(
            "https://cdn.example.com/file.zip",
            Downloads.resolveRedirectUrl("https://example.com/a", "//cdn.example.com/file.zip")
        )

        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", null))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", " "))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "http://cdn.example.com/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "ftp://cdn.example.com/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://localhost:8080/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://127.0.0.1/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://192.168.1.10/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://169.254.169.254/latest"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://openweb.local/saved/x.html"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://user@example.com/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://exa mple.com/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://[::1]/file"))
        assertNull(Downloads.resolveRedirectUrl("https://example.com/a", "https://example.com:99999/file"))
        assertNull(Downloads.resolveRedirectUrl("not a url", "https://example.com/b"))
    }
}
