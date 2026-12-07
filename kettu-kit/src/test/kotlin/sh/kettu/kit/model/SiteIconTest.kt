package sh.kettu.kit.model

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong

class SiteIconTest {

    private val samplePng = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

    @Test
    fun `resolves public registrable domains and subdomain fallbacks while rejecting local and private hosts`() {
        assertEquals(listOf("expo.dev"), SiteIcon.sites("https://expo.dev/blog?ref=x#top"))
        assertEquals(listOf("example.com"), SiteIcon.sites("https://Example.COM./a"))
        assertEquals(listOf("mcp.context7.com", "context7.com"), SiteIcon.sites("https://mcp.context7.com/mcp"))
        assertEquals(listOf("mcp.api.example.co.uk", "example.co.uk"), SiteIcon.sites("https://mcp.api.example.co.uk/v1"))
        assertEquals(listOf("mcp.example.com.cn", "example.com.cn"), SiteIcon.sites("https://mcp.example.com.cn/mcp"))
        assertEquals(
            "https://www.google.com/s2/favicons?domain=expo.dev&sz=64",
            SiteIcon.serviceUrl("https://expo.dev/docs"),
        )

        val rejected = listOf(
            "https://8.8.8.8/",
            "http://127.0.0.1:8080/mcp",
            "https://[2001:db8::1]/",
            "http://localhost:3000/",
            "http://app.localhost/",
            "http://printer.local/",
            "http://printer.home.arpa/",
            "https://wiki.internal/",
            "https://co.uk/",
            "https://com.cn/",
            "https://user:secret@expo.dev/",
            "file:///etc/hosts",
            "ftp://expo.dev/",
        )
        for (link in rejected) {
            assertNull(SiteIcon.site(link), "Expected null site for $link")
            assertNull(SiteIcon.serviceUrl(link), "Expected null serviceUrl for $link")
            assertTrue(SiteIcon.sites(link).isEmpty(), "Expected empty sites for $link")
        }
    }

    @Test
    fun `SiteIconStore falls back to registrable domain, caches hits and misses, and backs off unreachable errors`() = runTest {
        val dir = Files.createTempDirectory("kettu-site-icons-test").toFile()
        try {
            val clock = AtomicLong(1_795_737_600_000L)
            val requested = mutableListOf<String>()
            val store = SiteIconStore(
                folder = dir,
                nowMs = { clock.get() },
                scope = this,
            ) { url ->
                requested.add(url)
                if ("domain=context7.com&" in url) {
                    SiteIconFetchResult.Icon(samplePng)
                } else {
                    SiteIconFetchResult.Missing
                }
            }

            val first = store.load("https://mcp.context7.com/mcp")
            assertArrayEquals(samplePng, first)
            assertEquals(
                listOf(
                    "https://www.google.com/s2/favicons?domain=mcp.context7.com&sz=64",
                    "https://www.google.com/s2/favicons?domain=context7.com&sz=64",
                ),
                requested,
            )

            // Cached hit avoids network.
            val second = store.load("https://mcp.context7.com/other")
            assertArrayEquals(samplePng, second)
            assertEquals(2, requested.size)

            // Unreachable errors do not write sentinel files and honor 30s backoff.
            var online = false
            val flakyLog = mutableListOf<String>()
            val flakyDir = File(dir, "flaky")
            val flakyStore = SiteIconStore(
                folder = flakyDir,
                nowMs = { clock.get() },
                scope = this,
            ) { url ->
                flakyLog.add(url)
                if (!online) SiteIconFetchResult.Unreachable
                else if ("domain=flaky.com&" in url) SiteIconFetchResult.Icon(samplePng)
                else SiteIconFetchResult.Missing
            }

            assertNull(flakyStore.load("https://mcp.flaky.com/mcp"))
            assertEquals(2, flakyLog.size)
            assertFalse(File(flakyDir, "flaky.com").exists())

            clock.addAndGet(10_000L)
            assertNull(flakyStore.load("https://mcp.flaky.com/mcp"))
            assertEquals(2, flakyLog.size)

            online = true
            clock.addAndGet(25_000L)
            assertArrayEquals(samplePng, flakyStore.load("https://mcp.flaky.com/mcp"))
            assertEquals(4, flakyLog.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
