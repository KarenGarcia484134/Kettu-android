package sh.kettu.android.app

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.home.compactHeaderConnection
import sh.kettu.android.ui.main.pickerConnection
import sh.kettu.kit.model.RelayLink
import sh.kettu.kit.model.RelayRegionStatus
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.HostRelayPreference
import sh.kettu.kit.remote.ListedRegion
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayPreference
import sh.kettu.kit.remote.RelayRegionService

/**
 * Unit tests for privacy-safe relay region localization, pure-official global preference
 * normalization, active-region detection on Settings › Connection, host route pills/subtitles
 * across Frames 6-8, and Remote Access automatic region labels.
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
            ownRoundTrips = mapOf(
                "https://192.168.1.9:8443" to 16,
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
    fun `never leaks raw official hostnames, bare IPs, or raw region IDs unless explicit own fallback is allowed`() {
        val snapshot = sampleSnapshot()

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("官方中继", RelayDisplay.resolveOfficialRelayRegionName("https://198.51.100.7:8443", snapshot))
        assertEquals("官方中继", RelayDisplay.resolveOfficialRelayRegionName("https://[2001:db8::9]:8443", snapshot))
        assertEquals("官方中继", RelayDisplay.resolveOfficialRelayRegionName("https://relay.example.com", snapshot))
        assertEquals("官方中继", RelayDisplay.resolveOfficialRelayRegionName("node-deadbeef1234", snapshot, regionHint = "sh-9"))
        assertEquals("区域 SG", RelayDisplay.resolveRelayRegionName("https://sg.relay.kettu.sh", snapshot))
        assertEquals(
            "relay.example.com",
            RelayDisplay.resolveRelayRegionName("https://relay.example.com", snapshot, allowOwnFallback = true),
        )

        KettuStrings.currentLocale = "en"
        assertEquals("Official relay", RelayDisplay.resolveOfficialRelayRegionName("https://198.51.100.7:8443", snapshot))
        assertEquals("Official relay", RelayDisplay.resolveOfficialRelayRegionName("https://[2001:db8::9]:8443", snapshot))
        assertEquals("Official relay", RelayDisplay.resolveOfficialRelayRegionName("node-deadbeef1234", snapshot, regionHint = "us-west-2"))
        assertEquals("Region SG", RelayDisplay.resolveRelayRegionName("https://sg.relay.kettu.sh", snapshot))
    }

    @Test
    fun `buildConnectionRegionRows keeps pure official regions only and excludes own relays`() {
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
                // Self-hosted relay must never mark an official region in use or appear in picker rows.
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

        // Even if an own-relay origin is passed in inUseOrigins, buildConnectionRegionRows filters it out.
        val rows = RelayDisplay.buildConnectionRegionRows(
            snapshot = snapshot,
            inUseOrigins = inUse + "https://192.168.1.9:8443",
            liveMeasuredRtts = mapOf("https://203.0.113.80:24443/" to 19),
        )

        assertEquals(listOf("上海", "赞助节点 2", "香港", "主中继"), rows.map { it.name })
        assertEquals(listOf("sh-1", "node-sample000002", "hk-1", "main"), rows.map { it.regionId })
        assertTrue(rows.none { it.origin.contains("192.168.1.9") })
        assertTrue(rows[0].inUse)
        assertEquals(19, rows[0].rtt)
        assertTrue(rows[1].inUse)
        assertEquals(38, rows[1].rtt)
        assertFalse(rows[2].inUse)
        assertFalse(rows[3].inUse)
    }

    @Test
    fun `formatOfficialPreferenceSummary normalizes legacy global Own preference and formats region summaries`() {
        val snapshot = sampleSnapshot()

        KettuStrings.currentLocale = "en"
        assertEquals(
            RelayPreference.Automatic,
            RelayDisplay.normalizeGlobalOfficialPreference(RelayPreference.Own("https://192.168.1.9:8443")),
        )
        assertEquals(
            "Automatic · Current: Shanghai · 24 ms",
            RelayDisplay.formatOfficialPreferenceSummary(
                preference = RelayPreference.Own("https://192.168.1.9:8443"),
                snapshot = snapshot,
                inUseOrigins = setOf("https://203.0.113.80:24443"),
            ),
        )
        assertEquals(
            "Fixed: Hong Kong · 55 ms",
            RelayDisplay.formatOfficialPreferenceSummary(
                preference = RelayPreference.Official("hk-1"),
                snapshot = snapshot,
                inUseOrigins = emptySet(),
            ),
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals(
            "自动择优（当前：上海 · 24 ms）",
            RelayDisplay.formatOfficialPreferenceSummary(
                preference = RelayPreference.Automatic,
                snapshot = snapshot,
                inUseOrigins = setOf("https://203.0.113.80:24443"),
            ),
        )
        assertEquals(
            "固定区域：香港（55 ms）",
            RelayDisplay.formatOfficialPreferenceSummary(
                preference = RelayPreference.Official("hk-1"),
                snapshot = snapshot,
                inUseOrigins = emptySet(),
            ),
        )
    }

    @Test
    fun `formats privacy-safe host route labels, pills, and Frame 7-8 summaries without bare IP or hostname leaks`() {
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
            ownRelayPinned = true,
            usesKettuRelay = false,
        )
        val unknownOfficialBareIpHost = HostUiState(
            id = "h5",
            name = "Unknown Node",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://198.51.100.7:24443", region = null),
            ownRelay = null,
            usesKettuRelay = true,
        )
        val directHost = HostUiState(
            id = "h6",
            name = "Local Mac",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Direct(DirectAddress("192.168.1.20", 48123)),
        )
        val dualHostOnOwn = HostUiState(
            id = "h7",
            name = "Dual Mac",
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://192.168.1.9:8443", region = null),
            ownRelay = "https://192.168.1.9:8443",
            ownRelayName = "192.168.1.9:8443",
            ownRelayPinned = true,
            usesKettuRelay = true,
            relayRoutePreference = HostRelayPreference.OWN,
        )
        val offlineOfficialOnlyHost = HostUiState(
            id = "h8",
            name = "Office Mini",
            linkVisual = HostLinkVisual.Offline,
            ownRelay = null,
            usesKettuRelay = true,
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("官方中继 · 上海", pinnedOfficialHost.displayConnectionShort(snapshot))
        assertEquals("官方中继 · 上海", pinnedOfficialHost.displayReachLabel(snapshot))
        assertEquals("官方中继 · 赞助节点 2", sponsorHost.displayConnectionShort(snapshot))
        assertEquals("官方中继 · 主中继", mainRelayHost.displayConnectionShort(snapshot))
        assertEquals("自建中继 · 192.168.1.9:8443", selfHostedHost.displayConnectionShort(snapshot))
        assertEquals("自建中继 · 192.168.1.9:8443", selfHostedHost.displayReachLabel(snapshot))
        // Unknown bare-IP official node MUST NOT leak 198.51.100.7:24443.
        assertEquals("官方中继", unknownOfficialBareIpHost.displayConnectionShort(snapshot))
        assertEquals("官方中继", unknownOfficialBareIpHost.displayReachLabel(snapshot))
        assertFalse(unknownOfficialBareIpHost.displayReachLabel(snapshot).contains("198.51.100.7"))
        assertEquals("直连", directHost.displayConnectionShort(snapshot))
        assertEquals("局域网直连", directHost.displayReachLabel(snapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Official relay · Shanghai", pinnedOfficialHost.displayConnectionShort(snapshot))
        assertEquals("Official relay · Shanghai", pinnedOfficialHost.displayReachLabel(snapshot))
        assertEquals("Official relay · Sponsored 2", sponsorHost.displayConnectionShort(snapshot))
        assertEquals("Official relay · Main relay", mainRelayHost.displayConnectionShort(snapshot))
        assertEquals("Own relay · 192.168.1.9:8443", selfHostedHost.displayConnectionShort(snapshot))
        assertEquals("Own relay · 192.168.1.9:8443", selfHostedHost.displayReachLabel(snapshot))
        assertEquals("Official relay", unknownOfficialBareIpHost.displayConnectionShort(snapshot))
        assertEquals("Official relay", RelayDisplay.formatHostDetailCurrentRoute(unknownOfficialBareIpHost, snapshot))
        assertFalse(RelayDisplay.formatHostDetailCurrentRoute(unknownOfficialBareIpHost, snapshot).contains("198.51.100.7"))
        assertEquals("Direct", directHost.displayConnectionShort(snapshot))
        assertEquals("Direct (LAN)", directHost.displayReachLabel(snapshot))

        // Frame 6 pills & list lines.
        val shanghaiPill = RelayDisplay.formatHostRoutePill(pinnedOfficialHost, snapshot)
        assertNotNull(shanghaiPill)
        assertEquals("Shanghai · 24 ms", shanghaiPill!!.label)
        assertEquals(RelayDisplay.RoutePillTone.Success, shanghaiPill.tone)
        assertEquals(
            "Own relay · Prefer own · Dual relay",
            RelayDisplay.formatHostListConnectionLine(dualHostOnOwn, snapshot),
        )
        assertEquals(
            "Official relay + Own relay (pinned)",
            RelayDisplay.formatHostAvailablePaths(dualHostOnOwn),
        )
        assertEquals(
            "Official relay · Shanghai (24 ms)",
            RelayDisplay.formatHostDetailCurrentRoute(pinnedOfficialHost, snapshot),
        )

        // Frame 7: when official relay is OFF, official-only host shows Paused while own-relay host stays online.
        val pausedRow = RelayDisplay.formatConnectionHostRoute(
            hostUi = offlineOfficialOnlyHost,
            officialRelayOn = false,
            signedIn = true,
            snapshot = snapshot,
        )
        assertEquals("Official relay off (direct only)", pausedRow.detail)
        assertEquals("Paused", pausedRow.pill.label)

        val ownRowWhenOfficialOff = RelayDisplay.formatConnectionHostRoute(
            hostUi = selfHostedHost,
            officialRelayOn = false,
            signedIn = true,
            snapshot = snapshot,
        )
        assertEquals("Own relay · 192.168.1.9:8443", ownRowWhenOfficialOff.detail)
        assertEquals("16 ms", ownRowWhenOfficialOff.pill.label)
        assertEquals(RelayDisplay.RoutePillTone.Primary, ownRowWhenOfficialOff.pill.tone)
    }

    @Test
    fun `formats Remote Access automatic region names safely without leaking raw node IDs or IPs`() {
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
        assertEquals("官方中继", RelayDisplay.resolveRemoteAccessRegionName(unknownEntry, snapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Main relay", RelayDisplay.resolveRemoteAccessRegionName(mainEntry, snapshot))
        assertEquals("Sponsored 2", RelayDisplay.resolveRemoteAccessRegionName(sponsor2Entry, snapshot))
        assertEquals("Sponsored 3", RelayDisplay.resolveRemoteAccessRegionName(sponsor3Entry, snapshot))
        assertEquals("Shanghai", RelayDisplay.resolveRemoteAccessRegionName(shanghaiEntry, snapshot))
        assertEquals("Osaka", RelayDisplay.resolveRemoteAccessRegionName(hostNamedOnlyEntry, snapshot))
        assertEquals("Official relay", RelayDisplay.resolveRemoteAccessRegionName(unknownEntry, snapshot))
        assertFalse(RelayDisplay.resolveRemoteAccessRegionName(unknownEntry, snapshot).contains("deadbeef"))
        assertFalse(RelayDisplay.resolveRemoteAccessRegionName(unknownEntry, snapshot).contains("203.0.113"))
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

    @Test
    fun `dual-relay host on unknown bare-IP official node never leaks IP across all UI formatters`() {
        val snapshot = sampleSnapshot()
        val unknownBareIp = "https://198.51.100.7:24443"
        val configuredOwn = "https://192.168.1.9:8443"

        val variants = listOf(
            HostReach.Relay(origin = unknownBareIp, region = null, own = null),
            HostReach.Relay(origin = unknownBareIp, region = null, own = false),
        )

        for (reach in variants) {
            val dualHost = HostUiState(
                id = "dual-unknown",
                name = "Dual Mac",
                linkVisual = HostLinkVisual.Online,
                reach = reach,
                ownRelay = configuredOwn,
                ownRelayName = "192.168.1.9:8443",
                usesKettuRelay = true,
            )

            assertFalse(RelayDisplay.isOwnRelayRoute(reach, dualHost, snapshot))

            for (locale in listOf("en", "zh-CN")) {
                KettuStrings.currentLocale = locale
                val pill = RelayDisplay.formatHostRoutePill(dualHost, snapshot)
                val listLine = RelayDisplay.formatHostListConnectionLine(dualHost, snapshot)
                val connRoute = RelayDisplay.formatConnectionHostRoute(
                    hostUi = dualHost,
                    officialRelayOn = true,
                    signedIn = true,
                    snapshot = snapshot,
                )
                val detailRoute = RelayDisplay.formatHostDetailCurrentRoute(dualHost, snapshot)
                val shortLabel = RelayDisplay.formatHostReachShort(dualHost, snapshot)
                val reachLabel = RelayDisplay.formatHostReachLabel(dualHost, snapshot)
                val compactHeader = dualHost.compactHeaderConnection(snapshot)
                val pickerLabel = dualHost.pickerConnection(snapshot)

                val allOutputs = listOfNotNull(
                    pill?.label,
                    listLine,
                    connRoute.detail,
                    connRoute.pill.label,
                    detailRoute,
                    shortLabel,
                    reachLabel,
                    compactHeader,
                    pickerLabel,
                )
                for (text in allOutputs) {
                    assertFalse(text.contains("198.51.100.7"), "Bare IP leaked in [$locale]: $text")
                }
                if (locale == "en") {
                    assertEquals("Relay", compactHeader)
                    assertEquals("Kettu relay · Official relay", pickerLabel)
                    assertEquals("Official relay", detailRoute)
                } else {
                    assertEquals("中继", compactHeader)
                    assertEquals("Kettu 中继 · 官方中继", pickerLabel)
                    assertEquals("官方中继", detailRoute)
                }
            }

            // Active official origin detection includes the unknown bare-IP official node.
            val active = RelayDisplay.activeOfficialRelayOrigins(
                hosts = listOf(
                    RelayDisplay.HostConnectionEntry(
                        linkVisual = HostLinkVisual.Online,
                        reach = reach,
                        ownRelay = configuredOwn,
                        isOwnRelay = false,
                        usesKettuRelay = true,
                    ),
                ),
                snapshot = snapshot,
            )
            assertTrue(unknownBareIp in active)
        }
    }

    @Test
    fun `HostReach Relay regionNames provides sanitized localized fallback when snapshot lacks region`() {
        val emptySnapshot = RelayRegionService.Snapshot()
        val bareIp = "https://203.0.113.55:24443"

        val localizedReach = HostReach.Relay(
            origin = bareIp,
            region = "Osaka",
            regionNames = mapOf("en" to "Osaka", "zh-CN" to "大阪"),
            own = false,
        )
        val hostWithNames = HostUiState(
            id = "osaka-host",
            name = "Osaka Mac",
            linkVisual = HostLinkVisual.Online,
            reach = localizedReach,
            usesKettuRelay = true,
        )

        KettuStrings.currentLocale = "zh-CN"
        assertEquals("官方中继 · 大阪", RelayDisplay.formatHostReachShort(hostWithNames, emptySnapshot))
        assertEquals("官方中继 · 大阪", RelayDisplay.formatHostReachLabel(hostWithNames, emptySnapshot))
        assertEquals("官方中继 · 大阪", RelayDisplay.formatHostDetailCurrentRoute(hostWithNames, emptySnapshot))
        assertEquals("大阪", RelayDisplay.formatHostRoutePill(hostWithNames, emptySnapshot)?.label)
        assertEquals("Kettu 中继 · 大阪", hostWithNames.pickerConnection(emptySnapshot))

        KettuStrings.currentLocale = "en"
        assertEquals("Official relay · Osaka", RelayDisplay.formatHostReachShort(hostWithNames, emptySnapshot))
        assertEquals("Kettu relay · Osaka", hostWithNames.pickerConnection(emptySnapshot))

        // Unsafe values inside regionNames (bare IP, hostname, raw node ID) must be filtered out.
        val unsafeReach = HostReach.Relay(
            origin = bareIp,
            region = "node-deadbeef1234",
            regionNames = mapOf(
                "zh-CN" to "203.0.113.55:24443",
                "en" to "relay.internal.example",
            ),
            own = false,
        )
        val unsafeHost = hostWithNames.copy(reach = unsafeReach)
        KettuStrings.currentLocale = "zh-CN"
        assertEquals("官方中继", RelayDisplay.formatHostReachLabel(unsafeHost, emptySnapshot))
        KettuStrings.currentLocale = "en"
        assertEquals("Official relay", RelayDisplay.formatHostReachLabel(unsafeHost, emptySnapshot))
    }
}
