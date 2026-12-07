package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.hosts.filterUndiscoveredAccountComputers
import sh.kettu.kit.remote.AccountComputer
import sh.kettu.kit.remote.AccountHost
import sh.kettu.kit.remote.Base64Url
import sh.kettu.kit.remote.ClientInfo
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostRelay
import sh.kettu.kit.remote.HostRelayPreference
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.KnownHostStore
import sh.kettu.kit.remote.NoiseKeyPair
import sh.kettu.kit.remote.OwnRelayEndpoint
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RemoteChannel
import java.io.File
import java.nio.file.Files

/**
 * Unit tests for Phase 2 Android UI/model wiring (Frames 6-9):
 * - per-host HostRelayPreference wiring through HostModel -> RemoteChannel -> KnownHostStore
 * - HostUiState dual-relay, pinned own-relay, and primary direct address properties
 * - Frame 6 account computer discovery deduplication against already-paired hosts
 * - bilingual EN/zh-CN string formatting for key Phase 2 templates
 */
class ConnectionRelayPhase2AppTest {

    private val previousLocale = KettuStrings.currentLocale

    @AfterEach
    fun restoreLocale() {
        KettuStrings.currentLocale = previousLocale
    }

    @Test
    fun `HostModel setRelayRoutePreference persists via RemoteChannel and updates HostUiState immediately`() = runBlocking {
        val dir = Files.createTempDirectory("kettu-phase2-pref").toFile()
        val storeFile = File(dir, "known_hosts.json")
        try {
            val store = KnownHostStore(storeFile)
            val deviceKey = NoiseKeyPair.generate()
            val hostKey = NoiseKeyPair.generate().publicKey
            val relayId = Relay.hostId(hostKey)
            val ownPin = Base64Url.encode(ByteArray(32) { 0x42 })
            val host = KnownHost(
                name = "Mac Studio",
                publicKey = hostKey,
                addresses = listOf(DirectAddress("192.168.1.42", 47821)),
                relay = HostRelay(
                    id = relayId,
                    urls = listOf(Relay.MAIN),
                    own = OwnRelayEndpoint(url = "https://own.example.com:7443", pin = ownPin),
                ),
                relayRoutePreference = HostRelayPreference.AUTO,
            )
            store.save(host)

            val channel = RemoteChannel(
                host = host,
                client = ClientInfo(version = "0.0.20"),
                deviceKey = { deviceKey },
                store = store,
            )
            val model = HostModel(
                knownHost = host,
                channel = channel,
                deviceCache = null,
                dispatcher = Dispatchers.Unconfined,
            )
            try {
                assertTrue(model.state.value.hasDualRelay)
                assertTrue(model.state.value.ownRelayPinned)
                assertEquals(DirectAddress("192.168.1.42", 47821), model.state.value.primaryDirectAddress)
                assertEquals(HostRelayPreference.AUTO, model.state.value.relayRoutePreference)

                model.setRelayRoutePreference(HostRelayPreference.OWN)
                assertEquals(HostRelayPreference.OWN, model.state.value.relayRoutePreference)
                assertEquals(HostRelayPreference.OWN, channel.host.relayRoutePreference)
                assertEquals(HostRelayPreference.OWN, store.hosts.single().relayRoutePreference)

                model.setRelayRoutePreference(HostRelayPreference.OFFICIAL)
                assertEquals(HostRelayPreference.OFFICIAL, model.state.value.relayRoutePreference)
                assertEquals(HostRelayPreference.OFFICIAL, channel.host.relayRoutePreference)
                assertEquals(HostRelayPreference.OFFICIAL, store.hosts.single().relayRoutePreference)
            } finally {
                model.stop()
                channel.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `filterUndiscoveredAccountComputers deduplicates against paired hosts by publicKey and relayId`() {
        val pairedKey1 = NoiseKeyPair.generate().publicKey
        val pairedKey2 = NoiseKeyPair.generate().publicKey
        val freshKey1 = NoiseKeyPair.generate().publicKey
        val freshKey2 = NoiseKeyPair.generate().publicKey

        val pairedHost1 = KnownHost(
            name = "MacBook Pro",
            publicKey = pairedKey1,
            relay = HostRelay(id = Relay.hostId(pairedKey1), urls = listOf(Relay.MAIN)),
        )
        val pairedHost2 = KnownHost(
            name = "Linux Box",
            publicKey = pairedKey2,
            relay = HostRelay(id = "relay-existing-2", urls = listOf(Relay.MAIN)),
        )

        val rows = listOf(
            // Marked Added already -> excluded.
            AccountComputer(
                id = "added-1",
                name = "Already Added",
                platform = "darwin",
                client = null,
                state = AccountComputer.State.Added(pairedHost1.id),
            ),
            // Matches pairedHost1 by derived public-key host ID.
            AccountComputer(
                id = "relay-changed-1",
                name = "MacBook Pro",
                platform = "darwin",
                client = null,
                state = AccountComputer.State.Connect(
                    AccountHost(
                        relayId = "relay-changed-1",
                        publicKey = pairedKey1,
                        name = "MacBook Pro",
                        platform = "darwin",
                        relays = listOf(Relay.MAIN),
                    ),
                ),
            ),
            // Matches pairedHost2 by relayId.
            AccountComputer(
                id = "relay-existing-2",
                name = "Linux Box",
                platform = "linux",
                client = null,
                state = AccountComputer.State.Connect(
                    AccountHost(
                        relayId = "relay-existing-2",
                        publicKey = NoiseKeyPair.generate().publicKey,
                        name = "Linux Box",
                        platform = "linux",
                        relays = listOf(Relay.MAIN),
                    ),
                ),
            ),
            // Unpaired host #1.
            AccountComputer(
                id = Relay.hostId(freshKey1),
                name = "Studio Ultra",
                platform = "darwin",
                client = null,
                state = AccountComputer.State.Connect(
                    AccountHost(
                        relayId = Relay.hostId(freshKey1),
                        publicKey = freshKey1,
                        name = "Studio Ultra",
                        platform = "darwin",
                        relays = listOf(Relay.MAIN),
                    ),
                ),
            ),
            // Unpaired host #2.
            AccountComputer(
                id = Relay.hostId(freshKey2),
                name = "Dev Server",
                platform = "linux",
                client = null,
                state = AccountComputer.State.Connect(
                    AccountHost(
                        relayId = Relay.hostId(freshKey2),
                        publicKey = freshKey2,
                        name = "Dev Server",
                        platform = "linux",
                        relays = listOf(Relay.MAIN),
                    ),
                ),
            ),
        )

        val result = filterUndiscoveredAccountComputers(
            rows = rows,
            pairedHostIds = setOf(pairedHost1.id, pairedHost2.id),
            pairedRelayIds = setOfNotNull(pairedHost1.relay?.id, pairedHost2.relay?.id),
        )
        assertEquals(listOf("Studio Ultra", "Dev Server"), result.map { it.name })
    }

    @Test
    fun `Phase 2 bilingual KettuStrings templates render cleanly in both English and Simplified Chinese`() {
        KettuStrings.currentLocale = "en"
        assertEquals(
            "Allow iPhone 17 to connect to Mac Studio?",
            KettuStrings.tf("Allow %@ to connect to %@?", "iPhone 17", "Mac Studio"),
        )
        assertEquals(
            "One-way authorization: Allowing only lets iPhone 17 control Mac Studio, never the reverse.",
            KettuStrings.tf(
                "%@ Allowing only lets %@ control %@, never the reverse.",
                KettuStrings.t("One-way authorization:"),
                "iPhone 17",
                "Mac Studio",
            ),
        )
        assertEquals(
            "One-way connection: This device can access Mac Studio. Mac Studio does not gain access to this device.",
            KettuStrings.tf(
                "%@ This %@ can access %@. %@ does not gain access to this %@.",
                KettuStrings.t("One-way connection:"),
                "device",
                "Mac Studio",
                "Mac Studio",
                "device",
            ),
        )

        KettuStrings.currentLocale = "zh-CN"
        val zhApproveTitle = KettuStrings.tf("Allow %@ to connect to %@?", "iPhone 17", "Mac Studio")
        assertEquals("允许 iPhone 17 连接到 Mac Studio？", zhApproveTitle)
        assertFalse(zhApproveTitle.contains("%"))

        val zhOneWay = KettuStrings.tf(
            "%@ This %@ can access %@. %@ does not gain access to this %@.",
            KettuStrings.t("One-way connection:"),
            "设备",
            "Mac Studio",
            "Mac Studio",
            "设备",
        )
        assertEquals("单向连接： 此 设备 可以访问 Mac Studio；Mac Studio 不会获得访问此 设备 的权限。", zhOneWay)
        assertFalse(zhOneWay.contains("%"))

        val zhOfflineWarn = KettuStrings.tf(
            "%lld paired devices are currently offline (%@). Turning off either relay on %@ before they reconnect may prevent them from reaching this computer remotely.",
            2,
            "iPhone 17, iPad Pro",
            "Mac Studio",
        )
        assertTrue(zhOfflineWarn.contains("2"))
        assertTrue(zhOfflineWarn.contains("iPhone 17, iPad Pro"))
        assertTrue(zhOfflineWarn.contains("Mac Studio"))
        assertFalse(zhOfflineWarn.contains("%"))
    }
}
