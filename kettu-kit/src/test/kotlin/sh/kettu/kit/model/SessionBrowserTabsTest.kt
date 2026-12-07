package sh.kettu.kit.model

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

class SessionBrowserTabsTest {

    @Test
    fun `decodes SessionBrowserTab with lenient opener and derives display fields`() {
        val json = """
            {"id":"tab-abcdef123456","url":"https://www.github.com/KettuAI/android/pull/42/","title":"Fix session bar","active":true,"opener":"user"}
        """.trimIndent()
        val tab = ModelJson.decodeFromString<SessionBrowserTab>(json)
        assertEquals("tab-abcdef123456", tab.id)
        assertEquals("Fix session bar", tab.displayName)
        assertEquals("github.com/KettuAI/android/pull/42", tab.shortAddress)
        assertEquals("github.com/KettuAI/android/pull/42", tab.subtitle)
        assertEquals("abcdef12", tab.shortId)
        assertEquals("@page:abcdef12", tab.mentionToken)
        assertEquals(ContentRef.Page(tabId = "tab-abcdef123456", name = "Fix session bar"), tab.ref)
        assertEquals(SessionBrowserTab.Opener.USER, tab.opener)
        assertTrue(tab.active)
        assertEquals("https://www.github.com/KettuAI/android/pull/42/", tab.webUrl)

        val unknownOpener = ModelJson.decodeFromString<SessionBrowserTab>(
            """{"id":"t1","url":"about:blank","title":"","opener":"future-source"}""",
        )
        assertEquals(SessionBrowserTab.Opener.OTHER, unknownOpener.opener)
        assertEquals("New tab", unknownOpener.displayName)
        assertNull(unknownOpener.webUrl)
        assertNull(unknownOpener.subtitle)
    }

    @Test
    fun `matches handles empty, keyword, page prefix, title, url, and shortId queries`() {
        val tab = SessionBrowserTab(
            id = "tab-9f8e7d6c5b",
            url = "https://docs.kettu.sh/guide/sessions",
            title = "Session Architecture",
        )
        assertTrue(tab.matches(""))
        assertTrue(tab.matches("page"))
        assertTrue(tab.matches("browser"))
        assertTrue(tab.matches("tab"))
        assertTrue(tab.matches("page:"))
        assertTrue(tab.matches("page:9f8e"))
        assertTrue(tab.matches("architecture"))
        assertTrue(tab.matches("docs.kettu.sh"))
        assertFalse(tab.matches("unrelated-term"))
    }

    @Test
    fun `HostEventMessage parses browser tabs event`() {
        val payload = buildJsonObject {
            put("type", "browser.tabs")
            put("sessionId", "s1")
            put(
                "tabs",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "tab-1")
                            put("url", "http://localhost:3000/dashboard")
                            put("title", "Dashboard")
                            put("active", true)
                            put("opener", "agent")
                        },
                    )
                },
            )
        }
        val parsed = HostEventMessage.fromJson(payload)
        assertTrue(parsed is HostEventMessage.BrowserTabs)
        val ev = parsed as HostEventMessage.BrowserTabs
        assertEquals("s1", ev.sessionId)
        assertEquals(1, ev.tabs.size)
        assertEquals("Dashboard", ev.tabs.first().displayName)
        assertEquals(SessionBrowserTab.Opener.AGENT, ev.tabs.first().opener)
    }

    @Test
    fun `HostClient browserTabs calls browser tabs RPC and tracker enforces revision and unknown_method fallback`() =
        runBlocking {
            val channel = object : HostChannel {
                override val events: Flow<HostEvent> = emptyFlow()
                override suspend fun request(method: String, params: JsonObject): JsonElement {
                    assertEquals("browser.tabs", method)
                    assertEquals("s1", (params["sessionId"] as? JsonPrimitive)?.contentOrNull)
                    return buildJsonObject {
                        put(
                            "tabs",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("id", "tab-rpc1")
                                        put("url", "https://kettu.sh")
                                        put("title", "Kettu")
                                    },
                                )
                            },
                        )
                    }
                }
            }
            val tabs = HostClient(channel).browserTabs("s1")
            assertEquals(1, tabs.size)
            assertEquals("tab-rpc1", tabs.first().id)

            val tracker = SessionBrowserTabsTracker()
            val token = tracker.beginFetch("s1")!!
            // Live push arrives before RPC finishes -> stale RPC result must be ignored.
            val liveTab = SessionBrowserTab(id = "tab-live", url = "https://live.example", title = "Live")
            tracker.applyEvent("s1", listOf(liveTab))
            assertFalse(tracker.applyFetchSuccess("s1", token, tabs))
            assertEquals(listOf(liveTab), tracker.tabs("s1"))

            // Older host responding unknown_method disables further probes until reconnect.
            val token2 = tracker.beginFetch("s2")!!
            tracker.applyFetchFailure(token2, HostRpcException("unknown_method", "Unknown method"))
            assertFalse(tracker.isSupported)
            assertNull(tracker.beginFetch("s2"))

            // Reconnect resets capability so updated host is probed again.
            tracker.resetForConnectionChange()
            assertTrue(tracker.isSupported)
            assertTrue(tracker.tabs("s1").isEmpty())
        }
}
