package sh.kettu.android.app

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.model.RelayLink
import sh.kettu.kit.model.RelayRegionStatus
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.ListedRegion
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayRegionService

/**
 * Unit tests for unified relay region localization, active-region detection on the Connection page,
 * host connection subtitles on You / Connection / All Computers screens, and Remote Access relay
 * node labels.
 */
class RelayDisplayTest {

    private val previousLocale = KettuStrings.currentLocale

    @AfterEach
    fun restoreLocale() {
        KettuStrings.currentLocale = previousLocale
    }

    private fun sampleSnapshot(): RelayRegionService.Snapshot {
        val main = ListedRegion(
            id = "main",
            name = "Main relay",
            names = mapOf("en" to "Main relay", "zh-CN" to "主中继"),
            origin = Relay.MAIN,
        )
        val shanghai = ListedRegion(
            id = "sh-1",
            name = "Shanghai",
            names = mapOf("en" to "Shanghai", "zh-CN" to "上海"),
            origin = "https://203.0.113.80:24443",
            pin = "A1l5acSz3nk-OfVkdXoabfGkc-1e1RuvNnxBpGujxxw",
        )
        val sponsor2 = ListedRegion(
            id = "node-sample000002",
            name = "Sponsored 2",
            names = mapOf("en" to "Sponsored 2", "zh-CN" to "赞助节点 2"),
            origin = "https://198.51.100.34:24443",
            pin = "B1l5acSz3nk-OfVkdXoabfGkc-1e1RuvNnxBpGujxxw",
        )
        val sponsor3 = ListedRegion(
            id = "node-sample000003",
            name = "Sponsored 3",
            names = mapOf("en" to "Sponsored 3", "zh-CN" to "赞助节点 3"),
            origin = "https://198.51.100.99:24443",
            pin = "C1l5acSz3nk-OfVkdXoabfGkc-1e1RuvNnxBpGujxxw",
        )
        val hongKong = ListedRegion(
            id = "hk-1",
            name = "Hong Kong",
            names = mapOf("en" to "Hong Kong", "zh-CN" to "香港", "zh-HK" to "香港"),
            origin = "https://hk.relay.kettu.sh",
        )
        val known = listOf(main, shanghai, sponsor2, sponsor3, hongKong)
        return RelayRegionService.Snapshot(
            regions = listOf(main, shanghai, sponsor2, hongKong),
            roundTrips = mapOf(
                Relay.MAIN to 110,
                shanghai.origin to 24,
                sponsor2.origin to 38,
                hongKong.origin to 55,
            ),
            names = known.filter { it.origin != Relay.MAIN }.associate { it.origin to it.name },
            localizedNames = known.filter { it.origin != Relay.MAIN }.associate { it.origin to it.names },
            serial = 12,
            knownRegions = known,
        )
    }

    @Test
    fun `resolves localized region names by region ID and normalized URL across locales`() {
        val snapshot = sampleSnapshot()

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("主中继", RelayDisplay.resolveRelayRegionName("main", snapshot))
        assertEquals("主中继", RelayDisplay.resolveRelayRegionName("wss://RELAY.KETTU.SH:443/", snapshot))
        assertEquals("上海", RelayDisplay.resolveRelayRegionName("sh-1", snapshot))
        assertEquals("上海", RelayDisplay.resolveRelayRegionName("https://203.0.113.80:24443", snapshot))
        assertEquals("上海", RelayDisplay.resolveRelayRegionName("wss://203.0.113.80:24443/", snapshot))
        assertEquals("上海", RelayDisplay.resolveRelayRegionName("203.0.113.80:24443", snapshot))
        assertEquals("赞助节点 2", RelayDisplay.resolveRelayRegionName("node-sample000002", snapshot))
        assertEquals("赞助节点 3", RelayDisplay.resolveRelayRegionName("node-sample000003", snapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Main relay", RelayDisplay.resolveRelayRegionName("main", snapshot))
        assertEquals("Shanghai", RelayDisplay.resolveRelayRegionName("https://203.0.113.80:24443/", snapshot))
        assertEquals("Sponsored 2", RelayDisplay.resolveRelayRegionName("node-sample000002", snapshot))
        assertEquals("Hong Kong", RelayDisplay.resolveRelayRegionName("HTTPS://HK.RELAY.KETTU.SH:443/", snapshot))

        // Traditional Chinese falls back cleanly to Simplified Chinese when no zh-TW entry is provided.
        assertEquals(
            "上海",
            RelayDisplay.resolveRelayRegionName(
                origin = "https://203.0.113.80:24443",
                snapshot = snapshot,
                languageTag = "zh-TW",
            ),
        )
    }

    @Test
    fun `falls back to hostname or IP port only for self-hosted or unknown relays`() {
        val snapshot = sampleSnapshot()

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("relay.example.com", RelayDisplay.resolveRelayRegionName("https://relay.example.com", snapshot))
        assertEquals("198.51.100.7:8443", RelayDisplay.resolveRelayRegionName("https://198.51.100.7:8443", snapshot))
        assertEquals("区域 SG", RelayDisplay.resolveRelayRegionName("https://sg.relay.kettu.sh", snapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Region SG", RelayDisplay.resolveRelayRegionName("https://sg.relay.kettu.sh", snapshot))
    }

    @Test
    fun `marks active official regions including pinned bare-IP nodes as in use while keeping others standby`() {
        val snapshot = sampleSnapshot()
        KettuStrings.currentLocale = "zh-CN"

        val inUse = RelayDisplay.activeOfficialRelayOrigins(
            hosts = listOf(
                // Online host connected via pinned bare-IP Shanghai node (different scheme & trailing slash).
                RelayDisplay.HostConnectionEntry(
                    linkVisual = HostLinkVisual.Online,
                    reach = HostReach.Relay(origin = "wss://203.0.113.80:24443/", region = "Shanghai"),
                    ownRelay = null,
                    isOwnRelay = false,
                ),
                // Online host matched by region ID hint.
                RelayDisplay.HostConnectionEntry(
                    linkVisual = HostLinkVisual.Online,
                    reach = HostReach.Relay(origin = "https://198.51.100.34:24443", region = "node-sample000002"),
                    ownRelay = null,
                    isOwnRelay = false,
                ),
                // Self-hosted relay must never mark an official region in use.
                RelayDisplay.HostConnectionEntry(
                    linkVisual = HostLinkVisual.Online,
                    reach = HostReach.Relay(origin = "https://192.168.1.9:8443", region = null),
                    ownRelay = "https://192.168.1.9:8443",
                    isOwnRelay = true,
                ),
                // Offline host on Hong Kong must not mark Hong Kong in use.
                RelayDisplay.HostConnectionEntry(
                    linkVisual = HostLinkVisual.Offline,
                    reach = HostReach.Relay(origin = "https://hk.relay.kettu.sh", region = "Hong Kong"),
                    ownRelay = null,
                    isOwnRelay = false,
                ),
            ),
            snapshot = snapshot,
        )

        assertEquals(
            setOf("https://203.0.113.80:24443", "https://198.51.100.34:24443"),
            inUse,
        )

        val rows = RelayDisplay.buildConnectionRegionRows(
            snapshot = snapshot,
            inUseOrigins = inUse,
            liveMeasuredRtts = mapOf("https://203.0.113.80:24443/" to 19),
        )

        // Active regions come first (ordered by RTT), followed by standby regions ordered by RTT.
        assertEquals(listOf("上海", "赞助节点 2", "香港", "主中继"), rows.map { it.name })
        assertTrue(rows[0].inUse)
        assertEquals(19, rows[0].rtt)
        assertTrue(rows[1].inUse)
        assertEquals(38, rows[1].rtt)
        assertFalse(rows[2].inUse)
        assertFalse(rows[3].inUse)
    }

    @Test
    fun `formats host subtitles for You Computers, Connection Each computer now, and detailed views`() {
        val snapshot = sampleSnapshot()

        val pinnedOfficialHost = HostUiState(
            id = "h1",
            name = "Work Mac",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://203.0.113.80:24443", region = "Shanghai"),
            ownRelay = null,
        )
        val sponsorHost = HostUiState(
            id = "h2",
            name = "Studio",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://198.51.100.34:24443", region = null),
            ownRelay = null,
        )
        val mainRelayHost = HostUiState(
            id = "h3",
            name = "Mini",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://relay.kettu.sh", region = null),
            ownRelay = null,
        )
        val selfHostedHost = HostUiState(
            id = "h4",
            name = "Home Server",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://192.168.1.9:8443", region = null),
            ownRelay = "https://192.168.1.9:8443",
            ownRelayName = "192.168.1.9:8443",
        )
        val unknownRelayHost = HostUiState(
            id = "h5",
            name = "Unknown Node",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://198.51.100.7:24443", region = null),
            ownRelay = null,
        )
        val directHost = HostUiState(
            id = "h6",
            name = "Local Mac",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Direct(DirectAddress("192.168.1.20", 48123)),
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("中继 · 上海", pinnedOfficialHost.displayConnectionShort(snapshot))
        assertEquals("Kettu 中继 · 上海", pinnedOfficialHost.displayReachLabel(snapshot))
        assertEquals("中继 · 赞助节点 2", sponsorHost.displayConnectionShort(snapshot))
        assertEquals("Kettu 中继 · 赞助节点 2", sponsorHost.displayReachLabel(snapshot))
        assertEquals("中继 · 主中继", mainRelayHost.displayConnectionShort(snapshot))
        assertEquals("Kettu 中继", mainRelayHost.displayReachLabel(snapshot))
        assertEquals("中继 · 192.168.1.9:8443", selfHostedHost.displayConnectionShort(snapshot))
        assertEquals("经 192.168.1.9:8443", selfHostedHost.displayReachLabel(snapshot))
        assertEquals("中继 · 198.51.100.7:24443", unknownRelayHost.displayConnectionShort(snapshot))
        assertEquals("内网", directHost.displayConnectionShort(snapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Relay · Shanghai", pinnedOfficialHost.displayConnectionShort(snapshot))
        assertEquals("Kettu relay · Shanghai", pinnedOfficialHost.displayReachLabel(snapshot))
        assertEquals("Relay · Sponsored 2", sponsorHost.displayConnectionShort(snapshot))
        assertEquals("Relay · Main relay", mainRelayHost.displayConnectionShort(snapshot))
        assertEquals("Kettu relay", mainRelayHost.displayReachLabel(snapshot))
        assertEquals("Relay · 192.168.1.9:8443", selfHostedHost.displayConnectionShort(snapshot))
        assertEquals("Through 192.168.1.9:8443", selfHostedHost.displayReachLabel(snapshot))
        assertEquals("Relay · 198.51.100.7:24443", unknownRelayHost.displayConnectionShort(snapshot))
        assertEquals("LAN", directHost.displayConnectionShort(snapshot))

        // Dual-relay host configured with an own relay but currently routed via official Shanghai shows Shanghai.
        val dualOnOfficial = HostUiState(
            id = "h7",
            name = "Dual Mac",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://203.0.113.80:24443", region = "Shanghai"),
            ownRelay = "https://192.168.1.9:8443",
            ownRelayName = "192.168.1.9:8443",
            usesKettuRelay = true,
        )
        assertEquals("Relay · Shanghai", dualOnOfficial.displayConnectionShort(snapshot))
        assertEquals("Kettu relay · Shanghai", dualOnOfficial.displayReachLabel(snapshot))
    }

    @Test
    fun `formats Remote Access relay status entries using signed regions and host localized names`() {
        val snapshot = sampleSnapshot()
        val connected = RelayLink(state = "connected")

        val mainEntry = RelayRegionStatus(id = "main", url = Relay.MAIN, connection = connected)
        val sponsor2Entry = RelayRegionStatus(id = "node-sample000002", url = "https://198.51.100.34:24443", connection = connected)
        val sponsor3Entry = RelayRegionStatus(id = "node-sample000003", url = "", connection = connected)
        val shanghaiEntry = RelayRegionStatus(id = "sh-1", url = "https://203.0.113.80:24443", connection = connected)
        val hostNamedOnlyEntry = RelayRegionStatus(
            id = "node-999999999999",
            url = "https://203.0.113.42:24443",
            connection = connected,
            name = "Osaka",
            names = mapOf("en" to "Osaka", "zh-CN" to "大阪"),
        )
        val unknownEntry = RelayRegionStatus(
            id = "node-deadbeef1234",
            url = "https://203.0.113.88:24443",
            connection = connected,
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("主中继", RelayDisplay.resolveRemoteAccessRegionName(mainEntry, snapshot))
        assertEquals("赞助节点 2", RelayDisplay.resolveRemoteAccessRegionName(sponsor2Entry, snapshot))
        assertEquals("赞助节点 3", RelayDisplay.resolveRemoteAccessRegionName(sponsor3Entry, snapshot))
        assertEquals("上海", RelayDisplay.resolveRemoteAccessRegionName(shanghaiEntry, snapshot))
        assertEquals("大阪", RelayDisplay.resolveRemoteAccessRegionName(hostNamedOnlyEntry, snapshot))
        assertEquals("node-deadbeef1234", RelayDisplay.resolveRemoteAccessRegionName(unknownEntry, snapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Main relay", RelayDisplay.resolveRemoteAccessRegionName(mainEntry, snapshot))
        assertEquals("Sponsored 2", RelayDisplay.resolveRemoteAccessRegionName(sponsor2Entry, snapshot))
        assertEquals("Sponsored 3", RelayDisplay.resolveRemoteAccessRegionName(sponsor3Entry, snapshot))
        assertEquals("Shanghai", RelayDisplay.resolveRemoteAccessRegionName(shanghaiEntry, snapshot))
        assertEquals("Osaka", RelayDisplay.resolveRemoteAccessRegionName(hostNamedOnlyEntry, snapshot))
        assertEquals("node-deadbeef1234", RelayDisplay.resolveRemoteAccessRegionName(unknownEntry, snapshot))
    }

    @Test
    fun `formats You page Connection relay summary with active bare-IP region and latency`() {
        val snapshot = sampleSnapshot()

        KettuStrings.currentLocale = "zh-CN"
        assertEquals(
            "上海 · 24 ms",
            RelayDisplay.formatRelaySummary(
                localMode = false,
                relayEnabled = true,
                signedIn = true,
                inUseOrigins = setOf("https://203.0.113.80:24443"),
                snapshot = snapshot,
            ),
        )
        assertEquals(
            "仅本地",
            RelayDisplay.formatRelaySummary(
                localMode = true,
                relayEnabled = true,
                signedIn = true,
                inUseOrigins = setOf("https://203.0.113.80:24443"),
                snapshot = snapshot,
            ),
        )

        KettuStrings.currentLocale = "en"
        assertEquals(
            "Shanghai · 24 ms",
            RelayDisplay.formatRelaySummary(
                localMode = false,
                relayEnabled = true,
                signedIn = true,
                inUseOrigins = setOf("wss://203.0.113.80:24443/"),
                snapshot = snapshot,
            ),
        )
    }
}
