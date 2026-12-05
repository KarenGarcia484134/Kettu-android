package sh.kettu.kit.remote

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.measureRelays
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.model.PairedDevice
import sh.kettu.kit.model.RelayDisableWarning
import sh.kettu.kit.model.RelayLink
import sh.kettu.kit.model.RelayRegionStatus
import sh.kettu.kit.model.RemoteAccessStatus
import sh.kettu.kit.model.evaluateRelayDisableWarning

/**
 * Unit tests for Phase 2 connection & relay unification domain helpers in :kettu-kit:
 * - pure-official global preference normalization
 * - IPv4/IPv6 privacy safety in Relay.region
 * - D3 offline-device relay-disable warning evaluation
 * - host-side `remote.measureRelays` RPC
 * - localized RelayRegionStatus name resolution and own-relay RTT lookup
 */
class ConnectionRelayPhase2KitTest {

    @Test
    fun `RelayPreference normalizeOfficialOnly resets legacy Own preference to Automatic`() {
        assertEquals(RelayPreference.Automatic, RelayPreference.Automatic.normalizeOfficialOnly())
        assertEquals(RelayPreference.Official("hk-1"), RelayPreference.Official("hk-1").normalizeOfficialOnly())
        assertEquals(
            RelayPreference.Automatic,
            RelayPreference.Own("https://relay.example.com:7443").normalizeOfficialOnly(),
        )
    }

    @Test
    fun `Relay region returns null for bare IPv4 and IPv6 origins to prevent leaking address segments`() {
        assertNull(Relay.region("https://203.0.113.10:24443", Relay.MAIN))
        assertNull(Relay.region("wss://198.51.100.42:8443/", Relay.MAIN))
        assertNull(Relay.region("https://[2001:db8::1]:24443", Relay.MAIN))
        assertNull(Relay.region("https://relay.kettu.sh", Relay.MAIN))
        assertEquals("hk", Relay.region("https://hk.relay.kettu.sh", Relay.MAIN))
    }

    @Test
    fun `RelayRegionStatus localizedName resolves matching locale with zh fallback`() {
        val status = RelayRegionStatus(
            id = "sh-1",
            url = "https://203.0.113.80:24443",
            connection = RelayLink(state = "connected"),
            name = "Shanghai",
            names = mapOf("en" to "Shanghai", "zh-CN" to "上海"),
        )
        assertEquals("上海", status.localizedName("zh-CN"))
        assertEquals("上海", status.localizedName("zh-TW"))
        assertEquals("Shanghai", status.localizedName("en"))
        assertEquals("Shanghai", status.localizedName("ja"))
    }

    @Test
    fun `evaluateRelayDisableWarning triggers only when dual-relay active and same-account offline devices exist`() {
        val thisDevice = PairedDevice(id = "dev-self", name = "Pixel 9", kind = "android", platform = "android 15", account = "acct-1")
        val onlineOther = PairedDevice(id = "dev-online", name = "MacBook Air", kind = "desktop", platform = "darwin", account = "acct-1")
        val offlinePhone = PairedDevice(id = "dev-off-1", name = "iPhone 17", kind = "ios", platform = "ios 19", account = "acct-1")
        val offlineTablet = PairedDevice(id = "dev-off-2", name = "iPad Pro", kind = "ios", platform = "ipados 19", account = "acct-1")
        val otherAccountOffline = PairedDevice(id = "dev-foreign", name = "Guest Phone", kind = "android", platform = "android 15", account = "acct-2")

        val status = RemoteAccessStatus(
            state = "on",
            hostName = "Mac Studio",
            systemName = "macOS 15",
            account = "acct-1",
            devices = listOf(thisDevice, onlineOther, offlinePhone, offlineTablet, otherAccountOffline),
            online = listOf("dev-self", "dev-online"),
        )

        val offlineList = status.offlinePairedDevices(excludingDeviceId = "dev-self")
        assertEquals(listOf("dev-off-1", "dev-off-2"), offlineList.map { it.id })

        val warning = evaluateRelayDisableWarning(
            target = RelayDisableWarning.Target.OFFICIAL,
            officialEnabled = true,
            ownEnabled = true,
            status = status,
            excludingDeviceId = "dev-self",
        )
        assertNotNull(warning)
        assertEquals(RelayDisableWarning.Target.OFFICIAL, warning!!.target)
        assertEquals(listOf("iPhone 17", "iPad Pro"), warning.offlineDevices.map { it.name })

        // No warning when only one relay is active.
        assertNull(
            evaluateRelayDisableWarning(
                target = RelayDisableWarning.Target.OFFICIAL,
                officialEnabled = true,
                ownEnabled = false,
                status = status,
                excludingDeviceId = "dev-self",
            ),
        )
        assertNull(
            evaluateRelayDisableWarning(
                target = RelayDisableWarning.Target.OWN,
                officialEnabled = false,
                ownEnabled = true,
                status = status,
                excludingDeviceId = "dev-self",
            ),
        )

        // No warning when all same-account devices are online.
        val allOnlineStatus = status.copy(
            online = listOf("dev-self", "dev-online", "dev-off-1", "dev-off-2"),
        )
        assertNull(
            evaluateRelayDisableWarning(
                target = RelayDisableWarning.Target.OWN,
                officialEnabled = true,
                ownEnabled = true,
                status = allOnlineStatus,
                excludingDeviceId = "dev-self",
            ),
        )
    }

    @Test
    fun `HostClient measureRelays sends remote measureRelays RPC`() = runBlocking {
        val methods = mutableListOf<String>()
        val fakeChannel = object : HostChannel {
            override val events: Flow<HostEvent> = emptyFlow()
            override suspend fun request(method: String, params: JsonObject): JsonElement {
                methods.add(method)
                return JsonObject(mapOf("ok" to JsonPrimitive(true)))
            }
        }
        val client = HostClient(fakeChannel)
        client.measureRelays()
        assertEquals(listOf("remote.measureRelays"), methods)
    }

    @Test
    fun `Snapshot ownRoundTripFor normalizes origins across schemes and trailing slashes`() {
        val snapshot = RelayRegionService.Snapshot(
            ownRoundTrips = mapOf("https://own.example.com:7443" to 16),
        )
        assertEquals(16, snapshot.ownRoundTripFor("https://own.example.com:7443"))
        assertEquals(16, snapshot.ownRoundTripFor("wss://OWN.EXAMPLE.COM:7443/"))
        assertNull(snapshot.ownRoundTripFor("https://other.example.com:7443"))
    }
}
