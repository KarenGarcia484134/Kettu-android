package sh.kettu.kit.remote

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.arr
import sh.kettu.kit.core.int
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.obj
import sh.kettu.kit.core.str
import java.io.File
import java.nio.file.Files
import java.util.Base64

class PairingAndDiscoveryTest {

    @Test
    fun `pairing-codes 标准向量全部 12 组有效码与全部拒绝用例通过`() {
        val root = loadTestResourceJson("pairing-codes.json")
        assertTrue(root.str("source")!!.startsWith("KettuAI/Kettu "))
        val codes = root.arr("codes")!!
        val refused = root.arr("refused")!!
        assertEquals(12, codes.size)
        assertTrue(refused.size >= 28)

        for (item in codes) {
            val name = item.str("name")!!
            val text = item.str("text")!!
            val link = item.str("link")!!
            val expectedVersion = item.int("version")!!
            val expectedHostKey = item.str("hostKey")!!
            val expectedSecret = item.str("secret")!!
            val expectedAddrs = item.arr("addresses")!!.map {
                DirectAddress(it.str("host")!!, it.int("port")!!)
            }
            val expectedRelay = item.obj("relay")?.let { r ->
                HostRelay(
                    id = r.str("id")!!,
                    urls = r.arr("urls")!!.map { it.jsonPrimitive.content },
                    pin = r.str("pin"),
                )
            }

            for (input in listOf(text, link, "  $link\n")) {
                val parsed = PairingCode.parseLink(input)
                assertNotNull(parsed, "应成功解析配对码: $name")
                parsed!!
                assertEquals(expectedVersion, parsed.version, name)
                assertEquals(expectedHostKey, HexCodec.encode(parsed.hostKey), name)
                assertEquals(expectedSecret, HexCodec.encode(parsed.secret), name)
                assertEquals(expectedAddrs, parsed.addresses, name)
                assertEquals(expectedRelay, parsed.relay, name)
                assertEquals(expectedAddrs.isEmpty() && expectedRelay != null, parsed.needsRelay, name)
            }
            val parsedFragment = PairingCode.parseFragment(text)!!
            assertEquals(text, parsedFragment.encode(), "往返重编码应与原码逐字符一致: $name")
        }

        for (bad in refused) {
            val name = bad.str("name")!!
            val text = bad.str("text")!!
            assertNull(PairingCode.parseLink(text), "应拒绝非法配对码: $name")
        }
    }

    @Test
    fun `discovery-vectors 同账号发现握手、承诺与全部 6 位比对码向量验证`() {
        val vec = loadTestResourceJson("discovery-vectors.json")
        assertTrue(vec.str("source")!!.startsWith("KettuAI/Kettu "))
        assertArrayEquals(vec.str("prologue")!!.toByteArray(Charsets.UTF_8), Discovery.PROLOGUE)

        val device = NoiseKeyPair.fromRawPrivateKey(HexCodec.decode(vec.str("deviceStatic")!!))
        val host = NoiseKeyPair.fromRawPrivateKey(HexCodec.decode(vec.str("hostStatic")!!))
        val msgs = vec.arr("messages")!!

        val initiator = NoiseHandshake(
            pattern = NoisePattern.IK,
            role = NoiseHandshake.Role.Initiator(host.publicKey),
            staticKey = device,
            prologue = Discovery.PROLOGUE,
            fixedEphemeral = NoiseKeyPair.fromRawPrivateKey(HexCodec.decode(vec.str("deviceEphemeral")!!)),
        )
        assertEquals(msgs[0].jsonPrimitive.content, HexCodec.encode(initiator.writeMessage()))
        initiator.readMessage(HexCodec.decode(msgs[1].jsonPrimitive.content))
        assertEquals(vec.str("handshakeHash"), HexCodec.encode(initiator.handshakeHash()))

        // 常规 prologue 应产生完全不同的握手消息，防止与已配对会话混用
        val paired = NoiseHandshake(
            pattern = NoisePattern.IK,
            role = NoiseHandshake.Role.Initiator(host.publicKey),
            staticKey = device,
            fixedEphemeral = NoiseKeyPair.fromRawPrivateKey(HexCodec.decode(vec.str("deviceEphemeral")!!)),
        )
        assertNotEquals(msgs[0].jsonPrimitive.content, HexCodec.encode(paired.writeMessage()))

        // commit 与主 6 位比对码验证
        val deviceNonce = HexCodec.decode(vec.str("deviceNonce")!!)
        val hostNonce = HexCodec.decode(vec.str("hostNonce")!!)
        assertEquals(vec.str("commit"), Discovery.commit(deviceNonce))
        assertEquals(
            vec.str("code"),
            Discovery.code(HexCodec.decode(vec.str("handshakeHash")!!), hostNonce, deviceNonce),
        )

        // 全部 8 组独立比对码向量验证
        val codeFixtures = vec.arr("codes")!!
        assertEquals(8, codeFixtures.size)
        val derivedCodes = ArrayList<String>()
        for (fixture in codeFixtures) {
            val code = Discovery.code(
                handshakeHash = HexCodec.decode(fixture.str("handshakeHash")!!),
                hostNonce = HexCodec.decode(fixture.str("hostNonce")!!),
                deviceNonce = HexCodec.decode(fixture.str("deviceNonce")!!),
            )
            assertEquals(fixture.str("code"), code)
            assertEquals(6, code.length)
            assertTrue(code.all(Char::isDigit))
            derivedCodes.add(code)
        }

        // 多主机合并 6 位比对码：单主机返回原码，多主机顺序无关且任意一位变动均改变合并码
        assertEquals(derivedCodes[0], Discovery.combinedCode(listOf(derivedCodes[0])))
        val combined1 = Discovery.combinedCode(listOf(derivedCodes[0], derivedCodes[1]))
        val combined2 = Discovery.combinedCode(listOf(derivedCodes[1], derivedCodes[0]))
        val combinedChanged = Discovery.combinedCode(listOf(derivedCodes[0], derivedCodes[2]))
        assertEquals(6, combined1.length)
        assertTrue(combined1.all(Char::isDigit))
        assertEquals(combined1, combined2)
        assertNotEquals(combined1, combinedChanged)

        // pair-nonce 严格形状校验
        val n = ByteArray(32) { 7 }
        val text = Base64Url.encode(n)
        assertArrayEquals(n, Discovery.hostNonce(jsonObj("type" to "pair-nonce", "nonce" to text)))
        assertNull(Discovery.hostNonce(jsonObj("type" to "pair-nonce", "nonce" to text, "extra" to 1)))
        assertNull(Discovery.hostNonce(jsonObj("type" to "pair-reveal", "nonce" to text)))
        assertNull(Discovery.hostNonce(jsonObj("type" to "pair-nonce", "nonce" to Base64Url.encode(ByteArray(31)))))
    }

    @Test
    fun `normalizedDeviceName 完整边界校验`() {
        assertEquals("Pocket", normalizedDeviceName("  Pocket\n"))
        assertEquals("abc", normalizedDeviceName("a\u0007b\u007fc"))
        assertEquals("Amigo's Phone", normalizedDeviceName("\ufeff\u3000Amigo's Phone\u00a0"))
        assertEquals("x".repeat(64), normalizedDeviceName("x".repeat(70)))
        assertEquals("y".repeat(63), normalizedDeviceName("y".repeat(63) + "  z"))
        val foxes = normalizedDeviceName("🦊".repeat(65))!!
        assertEquals(64, foxes.codePointCount(0, foxes.length))
        assertNull(normalizedDeviceName(" \n\t "))
        assertNull(normalizedDeviceName("a".repeat(1025)))
    }

    @Test
    fun `DeviceKeyStore 并发唯一性与 FileSecretStore 持久化`() = runBlocking {
        val dir = Files.createTempDirectory("kettu-secret-test").toFile()
        try {
            val secrets = FileSecretStore(dir)
            val store = DeviceKeyStore(secrets)
            assertNull(store.existingKey())
            val keys = (1..8).map { async { HexCodec.encode(store.key().publicKey) } }.map { it.await() }.toSet()
            assertEquals(1, keys.size)
            // 重新打开同一目录应读回相同密钥
            val reopened = DeviceKeyStore(FileSecretStore(dir))
            assertEquals(keys.first(), HexCodec.encode(reopened.existingKey()!!.publicKey))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `KnownHostStore 持久化、iOS 格式兼容与按账号折叠隔离`() {
        val dir = Files.createTempDirectory("kettu-hosts-test").toFile()
        val file = File(dir, "known-hosts.json")
        try {
            // 兼容 iOS 写入的旧版 known-hosts.json（无 wasRemoved / accountId）
            val rawKey = ByteArray(32) { 1 }
            val b64 = Base64.getEncoder().encodeToString(rawKey)
            file.writeText("""{"version":1,"hosts":[{"name":"Studio","publicKey":"$b64","addresses":[],"platform":"darwin"}]}""")
            val legacy = KnownHostStore(file)
            assertEquals(listOf("Studio"), legacy.hosts.map { it.name })
            assertEquals("72cd6e8422c407fb6d098690f1130b7d", legacy.hosts.first().id)
            assertFalse(legacy.hosts.first().wasRemoved)
            assertNull(legacy.hosts.first().accountId)

            // 按账号折叠隔离测试
            val hostA = KnownHost(name = "Mac A", publicKey = NoiseKeyPair.generate().publicKey, accountId = "acc-a")
            val hostB = KnownHost(name = "Mac B", publicKey = NoiseKeyPair.generate().publicKey, accountId = "acc-b")
            legacy.save(hostA)
            legacy.save(hostB)

            val groupsForA = legacy.accountGroups("acc-a")
            assertEquals(listOf("Studio", "Mac A"), groupsForA.current.map { it.name })
            assertEquals(listOf("acc-b"), groupsForA.otherAccounts.keys.toList())
            assertEquals(listOf("Mac B"), groupsForA.otherAccounts["acc-b"]?.map { it.name })

            assertEquals(listOf("Studio", "Mac B"), legacy.hostsForAccount("acc-b").map { it.name })

            // 重新加载并验证落盘持久化与移除账号
            val reopened = KnownHostStore(file)
            assertEquals(3, reopened.hosts.size)
            reopened.removeAccount("acc-b")
            assertEquals(listOf("Studio", "Mac A"), KnownHostStore(file).hosts.map { it.name })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `AccountPairing 完整同账号发现配对握手与确认流程`() = runBlocking {
        val dir = Files.createTempDirectory("kettu-acc-pair").toFile()
        val storeFile = File(dir, "known-hosts.json")
        try {
            val hostKey = NoiseKeyPair.generate()
            val deviceKey = NoiseKeyPair.generate()
            val (deviceEnd, hostEnd) = MemoryTransport.pair()

            var hostDerivedCode: String? = null
            val hostJob = launch {
                val hs = NoiseHandshake(
                    pattern = NoisePattern.IK,
                    role = NoiseHandshake.Role.Responder { true },
                    staticKey = hostKey,
                    prologue = Discovery.PROLOGUE,
                )
                hs.readMessage(hostEnd.receive())
                hostEnd.send(hs.writeMessage())
                val hash = hs.handshakeHash()
                val ch = NoiseChannel(hs.split())
                suspend fun nextJson(): JsonObject {
                    while (true) {
                        val msg = ch.open(hostEnd.receive())
                        if (msg is NoiseChannel.Message.Json) return msg.value.jsonObject
                    }
                }
                fun sendJson(obj: JsonObject) {
                    for (f in ch.seal(NoiseChannel.Message.Json(obj))) hostEnd.send(f)
                }

                val commit = nextJson()
                val hostNonce = ByteArray(32) { 0x5e }
                sendJson(jsonObj("type" to "pair-nonce", "nonce" to Base64Url.encode(hostNonce)))
                val reveal = nextJson()
                val deviceNonce = Base64Url.decode(reveal.str("nonce")!!)!!
                assertEquals(Discovery.commit(deviceNonce), commit.str("commit"))
                hostDerivedCode = Discovery.code(hash, hostNonce, deviceNonce)

                val hello = nextJson()
                assertEquals("hello", hello.str("type"))
                val confirm = nextJson()
                assertEquals("pair-confirm", confirm.str("type"))
                sendJson(
                    jsonObj(
                        "type" to "welcome",
                        "protocol" to 4,
                        "host" to jsonObj("name" to "Mac Studio", "platform" to "darwin", "version" to "0.2.1"),
                        "features" to emptyList<String>(),
                        "terminal" to false,
                        "addresses" to listOf(jsonObj("host" to "192.168.1.20", "port" to 47123)),
                        "device" to jsonObj("id" to "dev-1", "name" to "Pixel 9"),
                    ),
                )
            }

            val accountHost = AccountHost(
                relayId = Relay.hostId(ByteArray(32) { 3 }),
                publicKey = hostKey.publicKey,
                name = "Mac Studio",
                platform = "darwin",
                relays = listOf("https://relay.kettu.sh"),
            )
            val pairing = AccountPairing(
                host = accountHost,
                device = PairingDevice("Pixel 9", "Pixel"),
                client = ClientInfo(version = "0.1.0", platform = "android"),
                deviceKey = { deviceKey },
                store = KnownHostStore(storeFile),
                accountId = "acc-1",
            ) { deviceEnd to "https://relay.kettu.sh" }

            val collected = ArrayList<AccountPairing.Step>()
            val collectJob = launch {
                pairing.steps().collect { step ->
                    collected.add(step)
                    if (step is AccountPairing.Step.Compare && !step.matched) {
                        pairing.match(true)
                    }
                    if (step is AccountPairing.Step.Added || step is AccountPairing.Step.Failed) {
                        throw kotlinx.coroutines.CancellationException("done")
                    }
                }
            }
            hostJob.join()
            collectJob.join()

            assertNotNull(hostDerivedCode)
            assertEquals(AccountPairing.Step.Connecting, collected.first())
            assertTrue(collected.contains(AccountPairing.Step.Compare(hostDerivedCode!!, false)))
            assertTrue(collected.contains(AccountPairing.Step.Compare(hostDerivedCode!!, true)))
            val added = collected.last() as AccountPairing.Step.Added
            assertEquals("Mac Studio", added.host.name)
            assertEquals("Pixel 9", added.host.deviceName)
            assertEquals("acc-1", added.host.accountId)
            assertEquals(1, KnownHostStore(storeFile).hosts.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `link pairing verificationCode matches all host test vectors and rejects non-32-byte hashes`() {
        assertEquals(22, PairingCode.LINK_PAIR_CODE_CONTEXT.size)
        assertArrayEquals(
            "kettu-link-pair-code/1".toByteArray(Charsets.UTF_8),
            PairingCode.LINK_PAIR_CODE_CONTEXT,
        )

        val vectors = listOf(
            ByteArray(32) { 0x01 } to "275808",
            ByteArray(32) { it.toByte() } to "573037",
            ByteArray(32) { 0x00 } to "497576",
            ByteArray(32) { 0x04 } to "098632",
        )
        for ((hash, expected) in vectors) {
            val actual = PairingCode.verificationCode(hash)
            assertEquals(expected, actual)
            assertEquals(6, actual.length)
            assertTrue(actual.all(Char::isDigit))
        }

        assertEquals("098 632", PairingCode.formatVerificationCode("098632"))
        assertEquals("275 808", PairingCode.formatVerificationCode("275808"))

        // Distinct domain separation from same-account discovery codes.
        val sampleHash = ByteArray(32) { 0x01 }
        assertNotEquals(
            PairingCode.verificationCode(sampleHash),
            Discovery.code(sampleHash, ByteArray(0), ByteArray(0)),
        )

        // Non-32-byte handshake hashes must be rejected.
        for (badLength in listOf(0, 16, 31, 33, 64)) {
            assertThrows(IllegalArgumentException::class.java) {
                PairingCode.verificationCode(ByteArray(badLength))
            }
        }
    }

    @Test
    fun `RemoteChannel pair surfaces matching 6-digit verification code from Noise IKpsk1 handshake`() = runBlocking {
        val dir = Files.createTempDirectory("kettu-link-pair-code").toFile()
        val storeFile = File(dir, "known-hosts.json")
        try {
            val hostKey = NoiseKeyPair.generate()
            val deviceKey = NoiseKeyPair.generate()
            val secret = ByteArray(32) { (it * 3 + 7).toByte() }
            val (deviceEnd, hostEnd) = MemoryTransport.pair()

            var hostCode: String? = null
            val hostJob = launch {
                val hs = NoiseHandshake(
                    pattern = NoisePattern.IKpsk1,
                    role = NoiseHandshake.Role.Responder { true },
                    staticKey = hostKey,
                    psk = secret,
                )
                hs.readMessage(hostEnd.receive())
                hostEnd.send(hs.writeMessage())
                hostCode = PairingCode.verificationCode(hs.handshakeHash())
                val ch = NoiseChannel(hs.split())
                while (true) {
                    val msg = ch.open(hostEnd.receive())
                    if (msg is NoiseChannel.Message.Json && msg.value.str("type") == "hello") break
                }
                val welcome = jsonObj(
                    "type" to "welcome",
                    "protocol" to 4,
                    "host" to jsonObj("name" to "VerifyMac", "platform" to "darwin", "version" to "0.2.2"),
                    "features" to emptyList<String>(),
                    "terminal" to false,
                    "addresses" to listOf(jsonObj("host" to "192.168.1.50", "port" to 47123)),
                    "device" to jsonObj("id" to "dev-1", "name" to "Pixel 9"),
                )
                for (frame in ch.seal(NoiseChannel.Message.Json(welcome))) {
                    hostEnd.send(frame)
                }
            }

            val pairingCode = PairingCode.create(
                hostKey = hostKey.publicKey,
                secret = secret,
                addresses = listOf(DirectAddress("192.168.1.50", 47123)),
            )
            val channel = RemoteChannel(
                pairingCode = pairingCode,
                device = PairingDevice("Pixel 9", "Pixel"),
                client = ClientInfo(version = "0.1.0", platform = "android"),
                deviceKey = { deviceKey },
                store = KnownHostStore(storeFile),
                connect = { deviceEnd },
            )
            var clientCode: String? = null
            try {
                val paired = channel.pair { code -> clientCode = code }
                assertEquals("VerifyMac", paired.name)
            } finally {
                channel.stop()
            }
            hostJob.join()

            assertNotNull(hostCode)
            assertEquals(hostCode, clientCode)
            assertEquals(6, clientCode!!.length)
            assertTrue(clientCode!!.all(Char::isDigit))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `Discovery listed parses optional clientId and ignores empty or malformed values`() {
        val key1 = ByteArray(32) { 0x11 }
        val key2 = ByteArray(32) { 0x22 }
        val key3 = ByteArray(32) { 0x33 }
        val key4 = ByteArray(32) { 0x44 }
        val key5 = ByteArray(32) { 0x55 }
        val key6 = ByteArray(32) { 0x66 }
        val key7 = ByteArray(32) { 0x77 }
        val id1 = Relay.hostId(key1)
        val id2 = Relay.hostId(key2)
        val id3 = Relay.hostId(key3)
        val id4 = Relay.hostId(key4)
        val id5 = Relay.hostId(key5)
        val id6 = Relay.hostId(key6)
        val id7 = Relay.hostId(key7)

        fun hostJson(id: String, key: ByteArray, name: String, clientIdJson: String? = null): String {
            val extra = clientIdJson?.let { ""","clientId":$it""" } ?: ""
            return """{"id":"$id","key":"${Base64Url.encode(key)}","name":"$name","platform":"win32"$extra}"""
        }

        val payload = """{"hosts":[""" + listOf(
            hostJson(id1, key1, "company-windows", "\"fam-1\""),
            hostJson(id2, key2, "trimmed-host", "\"  550e8400-e29b-41d4-a716-446655440000  \""),
            hostJson(id3, key3, "legacy-host", null),
            hostJson(id4, key4, "blank-id", "\"   \""),
            hostJson(id5, key5, "bad-chars", "\"bad id/1\""),
            hostJson(id6, key6, "too-long", "\"${"a".repeat(65)}\""),
            hostJson(id7, key7, "wrong-type", "123"),
        ).joinToString(",") + "]}"

        val parsed = Discovery.listed(payload.toByteArray(Charsets.UTF_8))
        assertNotNull(parsed)
        parsed!!
        assertEquals(7, parsed.size)
        assertEquals("fam-1", parsed[0].clientId)
        assertEquals("550e8400-e29b-41d4-a716-446655440000", parsed[1].clientId)
        assertNull(parsed[2].clientId)
        assertNull(parsed[3].clientId)
        assertNull(parsed[4].clientId)
        assertNull(parsed[5].clientId)
        assertNull(parsed[6].clientId)
    }

    @Test
    fun `Discovery accountHosts preserves non-null clientId when merging across relays`() = runBlocking {
        val keyA = ByteArray(32) { 0x1a }
        val keyB = ByteArray(32) { 0x2b }
        val idA = Relay.hostId(keyA)
        val idB = Relay.hostId(keyB)
        val relay1 = "https://relay-1.example"
        val relay2 = "https://relay-2.example"

        val body1 = """{"hosts":[""" +
            """{"id":"$idA","key":"${Base64Url.encode(keyA)}","name":"Host A","platform":"win32"},""" +
            """{"id":"$idB","key":"${Base64Url.encode(keyB)}","name":"Host B","platform":"darwin","clientId":"fam-b"}""" +
            """]}"""
        val body2 = """{"hosts":[""" +
            """{"id":"$idA","key":"${Base64Url.encode(keyA)}","name":"Host A","platform":"win32","clientId":"fam-a"},""" +
            """{"id":"$idB","key":"${Base64Url.encode(keyB)}","name":"Host B","platform":"darwin"}""" +
            """]}"""

        val result = Discovery.accountHosts(
            relays = listOf(relay1, relay2),
            token = "tok",
            pairedPublicKeys = emptySet(),
        ) { url, _ ->
            when (url) {
                relay1 + Discovery.HOSTS_PATH -> 200 to body1.toByteArray(Charsets.UTF_8)
                relay2 + Discovery.HOSTS_PATH -> 200 to body2.toByteArray(Charsets.UTF_8)
                else -> 404 to ByteArray(0)
            }
        }

        val listed = (result as AccountHosts.Listed).hosts
        assertEquals(2, listed.size)
        assertEquals(idA, listed[0].relayId)
        assertEquals(listOf(relay1, relay2), listed[0].relays)
        assertEquals("fam-a", listed[0].clientId)
        assertEquals(idB, listed[1].relayId)
        assertEquals(listOf(relay1, relay2), listed[1].relays)
        assertEquals("fam-b", listed[1].clientId)
    }
}
