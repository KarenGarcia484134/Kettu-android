package sh.kettu.kit.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.str
import sh.kettu.kit.core.strVal
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 主机配对码（对应二维码与 `https://kettu.sh/pair#<fragment>` 链接，对照 iOS `Remote/Pairing.swift`）：
 * - 版本 1：仅含主机 X25519 公钥、32 字节预共享密钥（PSK）与最多 16 个直连地址；
 * - 版本 2：追加 16 字节中继主机 ID 与最多 4 个中继源地址；
 * - 版本 3：追加首个 https 自建中继的 32 字节证书 SPKI 指纹（pin）。
 */
data class PairingCode(
    val version: Int,
    val hostKey: ByteArray,
    val secret: ByteArray,
    val addresses: List<DirectAddress>,
    val relay: HostRelay? = null,
) {
    /** 是否仅能通过中继连通主机（无直连地址且包含中继配置）。 */
    val needsRelay: Boolean
        get() = addresses.isEmpty() && relay != null

    /** 是否必须登录 Kettu 账号才能通过官方中继完成配对（自建中继无需账号）。 */
    fun needsAccount(main: String = Relay.MAIN): Boolean {
        val r = relay ?: return false
        return needsRelay && !r.isOwn(main)
    }

    /** 将配对码编码回无填充 base64url 片段。 */
    fun encode(): String {
        val out = ByteArrayOutputStream(128)
        out.write(version and 0xff)
        out.write(hostKey)
        out.write(secret)
        if (version != DIRECT_VERSION && relay != null) {
            val idBytes = requireNotNull(Relay.idBytes(relay.id)) { "非法中继主机 ID" }
            out.write(idBytes)
            val keptUrls = relay.urls.take(MAX_RELAYS)
            out.write(keptUrls.size)
            for (url in keptUrls) {
                val urlBytes = url.toByteArray(Charsets.ISO_8859_1)
                out.write(urlBytes.size)
                out.write(urlBytes)
            }
            if (version == PINNED_VERSION) {
                val pinBytes = requireNotNull(relay.pin?.let { Base64Url.decode(it) }) { "v3 配对码必须提供 32 字节 pin" }
                out.write(pinBytes)
            }
        }
        for (addr in addresses.take(MAX_ADDRESSES)) {
            val hostBytes = addr.host.toByteArray(Charsets.US_ASCII)
            out.write(hostBytes.size)
            out.write(hostBytes)
            out.write((addr.port ushr 8) and 0xff)
            out.write(addr.port and 0xff)
        }
        return Base64Url.encode(out.toByteArray())
    }

    /** 构造完整的 `https://kettu.sh/pair#<fragment>` 配对链接。 */
    fun toLink(): String = "$PAGE#${encode()}"

    override fun equals(other: Any?): Boolean =
        this === other || (other is PairingCode &&
            version == other.version &&
            hostKey.contentEquals(other.hostKey) &&
            secret.contentEquals(other.secret) &&
            addresses == other.addresses &&
            relay == other.relay)

    override fun hashCode(): Int {
        var r = version
        r = 31 * r + hostKey.contentHashCode()
        r = 31 * r + secret.contentHashCode()
        r = 31 * r + addresses.hashCode()
        r = 31 * r + (relay?.hashCode() ?: 0)
        return r
    }

    companion object {
        const val PAGE: String = "https://kettu.sh/pair"
        const val DIRECT_VERSION: Int = 1
        const val RELAY_VERSION: Int = 2
        const val PINNED_VERSION: Int = 3
        const val MAX_ADDRESSES: Int = 16
        const val MAX_RELAYS: Int = 4

        private const val KEY_BYTES = 32
        private const val SECRET_BYTES = 32
        private const val HEADER_BYTES = 1 + KEY_BYTES + SECRET_BYTES
        private const val RELAY_ID_BYTES = 16
        private const val PIN_BYTES = 32
        private const val HANDSHAKE_HASH_BYTES = 32

        /** Domain separation prefix for out-of-band link/QR pairing verification codes. */
        val LINK_PAIR_CODE_CONTEXT: ByteArray = "kettu-link-pair-code/1".toByteArray(Charsets.UTF_8)

        /**
         * Derives a deterministic 6-digit out-of-band verification code from a completed
         * `Noise_IKpsk1_25519_AESGCM_SHA256` handshake hash (32 bytes):
         * `SHA-256(UTF8("kettu-link-pair-code/1") || handshakeHash)`, first 4 bytes as an
         * unsigned big-endian 32-bit integer modulo `1_000_000`, zero-padded to 6 ASCII digits.
         */
        fun verificationCode(handshakeHash: ByteArray): String {
            require(handshakeHash.size == HANDSHAKE_HASH_BYTES) {
                "Noise handshake hash must be $HANDSHAKE_HASH_BYTES bytes"
            }
            val digest = CryptoPrimitives.sha256(LINK_PAIR_CODE_CONTEXT, handshakeHash)
            val number = ((digest[0].toLong() and 0xffL) shl 24) or
                ((digest[1].toLong() and 0xffL) shl 16) or
                ((digest[2].toLong() and 0xffL) shl 8) or
                (digest[3].toLong() and 0xffL)
            return "%06d".format(Locale.US, number % 1_000_000L)
        }

        /** Formats a 6-digit verification code as `XXX XXX` for display. */
        fun formatVerificationCode(code: String): String =
            if (code.length == 6 && code.all(Char::isDigit)) "${code.substring(0, 3)} ${code.substring(3)}" else code

        /** 便捷工厂：按是否包含中继与 pin 自动确定版本号。 */
        fun create(
            hostKey: ByteArray,
            secret: ByteArray,
            addresses: List<DirectAddress>,
            relay: HostRelay? = null,
        ): PairingCode {
            val version = when {
                relay == null -> DIRECT_VERSION
                relay.pin == null -> RELAY_VERSION
                else -> PINNED_VERSION
            }
            return PairingCode(
                version = version,
                hostKey = hostKey.copyOf(),
                secret = secret.copyOf(),
                addresses = addresses,
                relay = relay,
            )
        }

        /** 解析完整配对链接或纯片段文本（自动忽略首尾空白），非法返回 null。 */
        fun parseLink(link: String): PairingCode? {
            val text = link.trim()
            val hashIdx = text.indexOf('#')
            if (hashIdx < 0) return parseFragment(text)
            if (text.substring(0, hashIdx) != PAGE) return null
            return parseFragment(text.substring(hashIdx + 1))
        }

        /**
         * 严格解析配对码 base64url 片段，拒绝规则与主机端 `decodePairing` / iOS `PairingCode(fragment:)` 完全一致：
         * 未知版本、头部或字段截断、超过 4 个中继或非规范化源地址、非 https 的 pin、
         * 长度 0 主机名、非法主机字节、端口 0 或超过 16 个直连地址。
         */
        fun parseFragment(fragment: String): PairingCode? {
            val bytes = Base64Url.decode(fragment) ?: return null
            if (bytes.size < HEADER_BYTES) return null
            val version = bytes[0].toInt() and 0xff
            if (version !in DIRECT_VERSION..PINNED_VERSION) return null

            var offset = HEADER_BYTES
            var relay: HostRelay? = null
            if (version != DIRECT_VERSION) {
                if (offset + RELAY_ID_BYTES + 1 > bytes.size) return null
                val id = Relay.base32(bytes.copyOfRange(offset, offset + RELAY_ID_BYTES))
                offset += RELAY_ID_BYTES
                val count = bytes[offset].toInt() and 0xff
                offset += 1
                if (count > MAX_RELAYS) return null
                val urls = ArrayList<String>(count)
                repeat(count) {
                    if (offset >= bytes.size) return null
                    val length = bytes[offset].toInt() and 0xff
                    if (length == 0 || offset + 1 + length > bytes.size) return null
                    // 逐字节按 Latin-1 字符读取，与主机端和 iOS 一致。
                    val url = String(bytes, offset + 1, length, Charsets.ISO_8859_1)
                    offset += 1 + length
                    if (Relay.origin(url) != url) return null
                    urls.add(url)
                }
                var pin: String? = null
                if (version == PINNED_VERSION) {
                    if (offset + PIN_BYTES > bytes.size) return null
                    if (urls.firstOrNull()?.startsWith("https:") != true) return null
                    pin = Base64Url.encode(bytes.copyOfRange(offset, offset + PIN_BYTES))
                    offset += PIN_BYTES
                }
                relay = HostRelay(id = id, urls = urls, pin = pin)
            }

            val addresses = ArrayList<DirectAddress>()
            while (offset < bytes.size) {
                val length = bytes[offset].toInt() and 0xff
                if (length == 0 || offset + 1 + length + 2 > bytes.size) return null
                val hostStart = offset + 1
                val hostEnd = hostStart + length
                for (i in hostStart until hostEnd) {
                    if (!isHostByte(bytes[i].toInt() and 0xff)) return null
                }
                val host = String(bytes, hostStart, length, Charsets.US_ASCII)
                offset = hostEnd
                val port = ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)
                offset += 2
                if (port < 1 || addresses.size >= MAX_ADDRESSES) return null
                addresses.add(DirectAddress(host = host, port = port))
            }

            return PairingCode(
                version = version,
                hostKey = bytes.copyOfRange(1, 1 + KEY_BYTES),
                secret = bytes.copyOfRange(1 + KEY_BYTES, HEADER_BYTES),
                addresses = addresses,
                relay = relay,
            )
        }

        private fun isHostByte(byte: Int): Boolean =
            (byte in 'A'.code..'Z'.code) ||
                (byte in 'a'.code..'z'.code) ||
                (byte in '0'.code..'9'.code) ||
                byte == '.'.code || byte == ':'.code || byte == '_'.code || byte == '-'.code
    }
}

/** 扫码配对失败异常（对照 iOS `PairingError`）。 */
sealed class PairingException(message: String) : Exception(message) {
    /** 超时未能完成任何一次握手（不在同网络、远程访问关闭或无网络权限）。 */
    class Unreachable : PairingException("无法连通主机")

    /** 主机直接断开握手（配对码已过期、已使用或已被新码覆盖）。 */
    class CodeNotValid : PairingException("配对码无效或已过期")

    /** 主机在发送 welcome 前发来 `closing`（例如所有者点击拒绝）。 */
    class Closing(val reason: ClosingReason) : PairingException("主机关闭连接: ${reason.rawValue}")

    /** 等待主机所有者确认期间连接意外断开。 */
    class Dropped : PairingException("等待确认期间连接断开")

    /** 该配对码仅支持官方中继，本设备需要先登录主机所有者的 Kettu 账号。 */
    class SignedOut : PairingException("需要登录 Kettu 账号才能通过中继配对")

    /** 当前登录账号与主机账号不一致。 */
    class WrongAccount : PairingException("当前登录的账号与目标主机不一致")

    /** 账号设备数已达套餐上限，无法接入新的 daemon。 */
    class DeviceLimit(val devices: Int? = null, val maxDevices: Int? = null) :
        PairingException("账号设备数已达上限")
}

/**
 * 同账号发现与免扫码配对协议原语（对照 iOS `Remote/AccountPairing.swift` 中的 `Discovery`）：
 * - 使用独立 prologue `kettu-channel/1 discover` 运行 Noise IK 握手；
 * - 双方执行 commit-then-reveal 随机 nonce 交换，派生 6 位防中间人比对码；
 * - 支持多主机并发发现场景下的合并 6 位比对码派生；
 * - 解析中继 `GET /v1/hosts` 返回的同账号在线电脑列表。
 */
object Discovery {
    /** 发现配对专用 Noise prologue，与已配对连接和扫码配对完全隔离。 */
    val PROLOGUE: ByteArray = "kettu-channel/1 discover".toByteArray(Charsets.UTF_8)

    /** 双方交换的随机 nonce 长度（32 字节）。 */
    const val NONCE_BYTES: Int = 32

    /** 中继支持同账号主机列表查询的特性名与接口路径。 */
    const val HOSTS_FEATURE: String = "hosts"
    const val HOSTS_PATH: String = "/v1/hosts"

    /** 单次查询最多接受的主机条目数。 */
    const val MAX_LISTED: Int = 64

    /** Maximum length of a relay-verified account client id (`token_family.id`). */
    private const val MAX_CLIENT_ID: Int = 64

    /** Minimum and maximum number of computers in a single multi-host pairing group. */
    const val GROUP_HOSTS_MIN: Int = 2
    const val GROUP_HOSTS_MAX: Int = 16
    val GROUP_HOSTS_RANGE: IntRange = GROUP_HOSTS_MIN..GROUP_HOSTS_MAX

    private val CODE_CONTEXT: ByteArray = "kettu-pair-code/1".toByteArray(Charsets.UTF_8)
    private val GROUP_CODE_CONTEXT: ByteArray = "kettu-pair-code-group/1".toByteArray(Charsets.UTF_8)
    private val MULTI_CODE_CONTEXT: ByteArray = "kettu-pair-code-multi/1".toByteArray(Charsets.UTF_8)
    private val strictJson = Json { ignoreUnknownKeys = true; isLenient = false }

    /** A single host entry returned by the relay's `GET /v1/hosts` endpoint. */
    data class ListedHost(
        val id: String,
        val publicKey: ByteArray,
        val name: String,
        val platform: String,
        val clientId: String? = null,
    ) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is ListedHost &&
                id == other.id &&
                publicKey.contentEquals(other.publicKey) &&
                name == other.name &&
                platform == other.platform &&
                clientId == other.clientId)

        override fun hashCode(): Int {
            var r = id.hashCode()
            r = 31 * r + publicKey.contentHashCode()
            r = 31 * r + name.hashCode()
            r = 31 * r + platform.hashCode()
            r = 31 * r + (clientId?.hashCode() ?: 0)
            return r
        }
    }

    /** 生成 32 字节安全随机 nonce。 */
    fun nonce(): ByteArray = CryptoPrimitives.randomBytes(NONCE_BYTES)

    /** 计算设备端对 nonce 的承诺值：SHA-256 的无填充 base64url。 */
    fun commit(nonce: ByteArray): String =
        Base64Url.encode(CryptoPrimitives.sha256(nonce))

    /**
     * 派生 6 位十进制防中间人比对码：
     * `SHA-256("kettu-pair-code/1" || handshakeHash || hostNonce || deviceNonce)` 前 4 字节大端无符号整数 `% 1_000_000`，左补零至 6 位。
     */
    fun code(handshakeHash: ByteArray, hostNonce: ByteArray, deviceNonce: ByteArray): String {
        val digest = CryptoPrimitives.sha256(CODE_CONTEXT, handshakeHash, hostNonce, deviceNonce)
        val number = ((digest[0].toLong() and 0xffL) shl 24) or
            ((digest[1].toLong() and 0xffL) shl 16) or
            ((digest[2].toLong() and 0xffL) shl 8) or
            (digest[3].toLong() and 0xffL)
        return (number % 1_000_000L).toString().padStart(6, '0')
    }

    /**
     * 多主机合并 6 位防中间人比对码：
     * - 单台主机直接返回该主机 6 位比对码；
     * - 多台主机按字典序规范排序后以 `"kettu-pair-code-multi/1"` 域分离前缀哈希派生统一 6 位校验码，
     *   确保任意一台主机发生中间人替换都会导致整体比对码变化。
     */
    fun combinedCode(codes: List<String>): String {
        require(codes.isNotEmpty()) { "比对码列表不能为空" }
        if (codes.size == 1) return codes.first()
        val sorted = codes.sorted()
        val parts = ArrayList<ByteArray>(sorted.size * 2 + 1)
        parts.add(MULTI_CODE_CONTEXT)
        for (c in sorted) {
            parts.add("\n".toByteArray(Charsets.UTF_8))
            parts.add(c.toByteArray(Charsets.UTF_8))
        }
        val digest = CryptoPrimitives.sha256(*parts.toTypedArray())
        val number = ((digest[0].toLong() and 0xffL) shl 24) or
            ((digest[1].toLong() and 0xffL) shl 16) or
            ((digest[2].toLong() and 0xffL) shl 8) or
            (digest[3].toLong() and 0xffL)
        return (number % 1_000_000L).toString().padStart(6, '0')
    }

    /**
     * Derives the 6-digit verification code for a multi-host pairing batch in group order:
     * `SHA-256("kettu-pair-code-group/1" || (relayId_ascii || handshakeHash || hostNonce || deviceNonce)*)`
     * taking the first 4 bytes as an unsigned big-endian 32-bit integer modulo `1_000_000`,
     * zero-padded to 6 ASCII digits. Returns null if [parts] is empty or any transcript part is not 32 bytes.
     */
    fun groupCode(parts: List<Pair<String, DiscoveryTranscript>>): String? {
        if (parts.isEmpty()) return null
        val chunks = ArrayList<ByteArray>(1 + parts.size * 4)
        chunks.add(GROUP_CODE_CONTEXT)
        for ((relayId, transcript) in parts) {
            if (!transcript.isWhole) return null
            chunks.add(relayId.toByteArray(Charsets.UTF_8))
            chunks.add(transcript.handshakeHash)
            chunks.add(transcript.hostNonce)
            chunks.add(transcript.deviceNonce)
        }
        val digest = CryptoPrimitives.sha256(*chunks.toTypedArray())
        val number = ((digest[0].toLong() and 0xffL) shl 24) or
            ((digest[1].toLong() and 0xffL) shl 16) or
            ((digest[2].toLong() and 0xffL) shl 8) or
            (digest[3].toLong() and 0xffL)
        return (number % 1_000_000L).toString().padStart(6, '0')
    }

    /** 构造设备端发送的首条承诺消息 `pair-commit`。 */
    fun commitMessage(nonce: ByteArray, group: PairGroup? = null): JsonObject =
        if (group == null) {
            jsonObj("type" to "pair-commit", "commit" to commit(nonce))
        } else {
            jsonObj("type" to "pair-commit", "commit" to commit(nonce), "group" to group.toJson())
        }

    /** 构造设备端揭示随机数的 `pair-reveal` 消息。 */
    fun revealMessage(nonce: ByteArray): JsonObject =
        jsonObj("type" to "pair-reveal", "nonce" to Base64Url.encode(nonce))

    /** 设备用户确认双端比对码一致后发送的 `pair-confirm` 消息。 */
    val CONFIRM_MESSAGE: JsonObject = jsonObj("type" to "pair-confirm")

    /** 严格解析主机发来的 `pair-nonce` 消息（仅允许 `type` 与 `nonce` 两个字段且 nonce 为 32 字节 base64url）。 */
    fun hostNonce(value: JsonElement?): ByteArray? {
        val obj = value as? JsonObject ?: return null
        if (obj.size != 2 || obj.str("type") != "pair-nonce") return null
        val text = obj.str("nonce") ?: return null
        val decoded = Base64Url.decode(text) ?: return null
        return if (decoded.size == NONCE_BYTES) decoded else null
    }

    /** 解析并严格校验 `GET /v1/hosts` 的 JSON 响应体；任何条目不合法即整体返回 null。 */
    fun listed(data: ByteArray): List<ListedHost>? {
        val root = try {
            strictJson.parseToJsonElement(data.toString(Charsets.UTF_8)) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val hosts = root["hosts"] as? JsonArray ?: return null
        if (hosts.size > MAX_LISTED) return null
        val out = ArrayList<ListedHost>(hosts.size)
        for (entry in hosts) {
            val obj = entry as? JsonObject ?: return null
            val id = obj.str("id")?.takeIf { Relay.isHostId(it) } ?: return null
            val keyText = obj.str("key") ?: return null
            val key = Base64Url.decode(keyText)?.takeIf { it.size == 32 } ?: return null
            val name = obj.str("name")?.takeIf { isProfileName(it) } ?: return null
            val platform = obj.str("platform")?.takeIf { isPlatform(it) } ?: return null
            val clientId = parseClientId(obj.str("clientId"))
            out.add(ListedHost(id = id, publicKey = key, name = name, platform = platform, clientId = clientId))
        }
        return out
    }

    /**
     * Queries `GET /v1/hosts` across all available relays concurrently, filters out paired hosts,
     * and merges relay origins and optional relay-verified client ids per host id.
     */
    suspend fun accountHosts(
        relays: List<String>,
        token: String?,
        pairedPublicKeys: Set<String>,
        fetch: suspend (url: String, token: String) -> Pair<Int, ByteArray> = ::defaultFetch,
    ): AccountHosts {
        if (token == null) return AccountHosts.SignedOut
        data class Answer(val index: Int, val list: List<ListedHost>?, val unauthorized: Boolean)
        val answers = coroutineScope {
            relays.mapIndexed { index, relay ->
                async {
                    try {
                        val (status, body) = fetch(relay + HOSTS_PATH, token)
                        Answer(index, if (status == 200) listed(body) else null, status == 401)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        Answer(index, null, false)
                    }
                }
            }.awaitAll().sortedBy { it.index }
        }
        if (answers.none { it.list != null }) {
            return if (answers.any { it.unauthorized }) AccountHosts.SignedOut else AccountHosts.Unavailable
        }
        val byId = LinkedHashMap<String, AccountHost>()
        for (ans in answers) {
            val origin = relays[ans.index]
            for (host in ans.list.orEmpty()) {
                val keyHex = HexCodec.encode(host.publicKey)
                if (keyHex in pairedPublicKeys) continue
                val existing = byId[host.id]
                if (existing != null) {
                    val nextRelays = if (origin !in existing.relays) existing.relays + origin else existing.relays
                    val nextClientId = existing.clientId ?: host.clientId
                    if (nextRelays !== existing.relays || nextClientId != existing.clientId) {
                        byId[host.id] = existing.copy(relays = nextRelays, clientId = nextClientId)
                    }
                } else {
                    byId[host.id] = AccountHost(
                        relayId = host.id,
                        publicKey = host.publicKey,
                        name = host.name,
                        platform = host.platform,
                        relays = listOf(origin),
                        clientId = host.clientId,
                    )
                }
            }
        }
        return AccountHosts.Listed(byId.values.toList())
    }

    /** 便捷重载：直接传入已配对主机的 32 字节公钥集合。 */
    suspend fun accountHostsByKeys(
        relays: List<String>,
        token: String?,
        paired: Collection<ByteArray>,
        fetch: suspend (url: String, token: String) -> Pair<Int, ByteArray> = ::defaultFetch,
    ): AccountHosts = accountHosts(
        relays = relays,
        token = token,
        pairedPublicKeys = paired.map { HexCodec.encode(it) }.toSet(),
        fetch = fetch,
    )

    private fun isProfileName(name: String): Boolean {
        if (name.isEmpty() || name.length > 64) return false
        if (name != name.trim { it == ' ' || it == '\t' }) return false
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 0x20 || cp in 0x7f..0x9f) return false
        }
        return true
    }

    private fun isPlatform(text: String): Boolean =
        text.isNotEmpty() && text.length <= 32 && text.all { ch ->
            (ch in 'a'..'z') || (ch in '0'..'9') || ch == '_' || ch == '-'
        }

    /** Accepts trimmed non-empty token-family-safe client ids and ignores empty or malformed values. */
    private fun parseClientId(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed.length > MAX_CLIENT_ID) return null
        return trimmed.takeIf { id ->
            id.all { ch ->
                (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') || ch == '_' || ch == '-'
            }
        }
    }

    @Volatile
    private var defaultHttpClientInitialized: Boolean = false

    private val defaultHttpClient: OkHttpClient by lazy {
        defaultHttpClientInitialized = true
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** Evicts idle pooled discovery connections after a network transition. */
    fun evictConnections() {
        if (defaultHttpClientInitialized) {
            defaultHttpClient.connectionPool.evictAll()
        }
    }

    private suspend fun defaultFetch(url: String, token: String): Pair<Int, ByteArray> {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return defaultHttpClient.executeCancellable(req) { resp ->
            resp.code to (resp.body?.bytes() ?: ByteArray(0))
        }
    }
}

/**
 * Cryptographic transcript settled by one discovery exchange: handshake hash and both nonces.
 * Used to derive the single-host code or combine transcripts into a multi-host group code.
 */
data class DiscoveryTranscript(
    val handshakeHash: ByteArray,
    val hostNonce: ByteArray,
    val deviceNonce: ByteArray,
) {
    /** True when all three transcript components are exact 32-byte values. */
    val isWhole: Boolean
        get() = handshakeHash.size == HASH_BYTES &&
            hostNonce.size == Discovery.NONCE_BYTES &&
            deviceNonce.size == Discovery.NONCE_BYTES

    /** Six-digit verification code derived from this exchange alone. */
    val code: String
        get() = Discovery.code(handshakeHash = handshakeHash, hostNonce = hostNonce, deviceNonce = deviceNonce)

    override fun equals(other: Any?): Boolean =
        this === other || (other is DiscoveryTranscript &&
            handshakeHash.contentEquals(other.handshakeHash) &&
            hostNonce.contentEquals(other.hostNonce) &&
            deviceNonce.contentEquals(other.deviceNonce))

    override fun hashCode(): Int {
        var result = handshakeHash.contentHashCode()
        result = 31 * result + hostNonce.contentHashCode()
        result = 31 * result + deviceNonce.contentHashCode()
        return result
    }

    companion object {
        private const val HASH_BYTES: Int = 32

        /** Parses a transcript object carrying base64url `hash`, `hostNonce`, and `deviceNonce`. */
        fun fromJson(json: JsonElement?): DiscoveryTranscript? {
            val obj = json as? JsonObject ?: return null
            val hash = obj.str("hash")?.let(Base64Url::decode) ?: return null
            val hostNonce = obj.str("hostNonce")?.let(Base64Url::decode) ?: return null
            val deviceNonce = obj.str("deviceNonce")?.let(Base64Url::decode) ?: return null
            val transcript = DiscoveryTranscript(
                handshakeHash = hash,
                hostNonce = hostNonce,
                deviceNonce = deviceNonce,
            )
            return transcript.takeIf { it.isWhole }
        }
    }
}

/**
 * Multi-host pairing group shared across computers paired together with one verification code:
 * a 16-byte random base64url [id] and 2..16 sorted unique relay host IDs in [hosts].
 */
data class PairGroup(
    val id: String,
    val hosts: List<String>,
) {
    /** Serializes this group to the wire JSON shape `{ "id": ..., "hosts": [...] }`. */
    fun toJson(): JsonObject = JsonObject(
        mapOf(
            "id" to JsonPrimitive(id),
            "hosts" to JsonArray(hosts.map { JsonPrimitive(it) }),
        ),
    )

    companion object {
        private const val GROUP_ID_BYTES: Int = 16

        /** Creates a new group with a random 16-byte base64url id for the given relay host IDs. */
        fun create(hosts: List<String>): PairGroup? {
            val id = Base64Url.encode(CryptoPrimitives.randomBytes(GROUP_ID_BYTES))
            val sorted = hosts.distinct().sorted()
            return validate(id, sorted)
        }

        /** Validates a wire [id] and strictly sorted unique [hosts] list. */
        fun validate(id: String, hosts: List<String>): PairGroup? {
            val idBytes = Base64Url.decode(id) ?: return null
            if (idBytes.size != GROUP_ID_BYTES) return null
            if (hosts.size !in Discovery.GROUP_HOSTS_RANGE) return null
            if (!hosts.all(Relay::isHostId)) return null
            for (i in 1 until hosts.size) {
                if (hosts[i - 1] >= hosts[i]) return null
            }
            return PairGroup(id = id, hosts = hosts.toList())
        }

        /** Parses a wire group object `{ "id": ..., "hosts": [...] }`, returning null if invalid. */
        fun fromJson(json: JsonElement?): PairGroup? {
            val obj = json as? JsonObject ?: return null
            val id = obj.str("id") ?: return null
            val items = obj["hosts"] as? JsonArray ?: return null
            val hosts = items.mapNotNull { it.strVal() }
            if (hosts.size != items.size) return null
            return validate(id, hosts)
        }
    }
}

/** An online computer of the same account available for discovery pairing. */
data class AccountHost(
    val relayId: String,
    val publicKey: ByteArray,
    val name: String,
    val platform: String,
    val relays: List<String>,
    /** Optional relay-verified account client id (`token_family.id`) for deduplicating renamed hosts. */
    val clientId: String? = null,
) {
    val id: String
        get() = relayId

    override fun equals(other: Any?): Boolean =
        this === other || (other is AccountHost &&
            relayId == other.relayId &&
            publicKey.contentEquals(other.publicKey) &&
            name == other.name &&
            platform == other.platform &&
            relays == other.relays &&
            clientId == other.clientId)

    override fun hashCode(): Int {
        var r = relayId.hashCode()
        r = 31 * r + publicKey.contentHashCode()
        r = 31 * r + name.hashCode()
        r = 31 * r + platform.hashCode()
        r = 31 * r + relays.hashCode()
        r = 31 * r + (clientId?.hashCode() ?: 0)
        return r
    }
}

/** 查询同账号在线电脑列表的结果。 */
sealed class AccountHosts {
    data class Listed(val hosts: List<AccountHost>) : AccountHosts()
    data object SignedOut : AccountHosts()
    data object Unavailable : AccountHosts()
}

/** 同账号发现配对失败原因枚举。 */
enum class AccountPairingFailure(val rawValue: String) {
    SIGNED_OUT("signed_out"),
    WRONG_ACCOUNT("wrong_account"),
    HOST_OFFLINE("host_offline"),
    UNREACHABLE("unreachable"),
    REJECTED("rejected"),
    BUSY("busy"),
    COOLING_DOWN("cooling_down"),
    UPDATE_CLIENT("update_client"),
    UPDATE_HOST("update_host"),
    VOID("void");

    companion object {
        /** 将主机端发来的 `closing.reason` 映射为发现配对失败原因。 */
        fun fromClosingReason(reason: String?): AccountPairingFailure = when (reason) {
            "rejected" -> REJECTED
            "busy" -> BUSY
            "cooling_down" -> COOLING_DOWN
            "update_client" -> UPDATE_CLIENT
            "update_host" -> UPDATE_HOST
            "remote_off", "stopping", "unavailable" -> HOST_OFFLINE
            else -> VOID
        }
    }
}

/**
 * 同账号发现配对流程状态机（对照 iOS `Remote/AccountPairing.swift`）：
 * 1. 通过中继连接目标主机并执行 `Discovery.PROLOGUE` 的 Noise IK 握手；
 * 2. 执行 `pair-commit` -> `pair-nonce` -> `pair-reveal` 交换并计算 6 位比对码；
 * 3. 发送配对 `hello` 并向 UI 发射 [Step.Compare]；
 * 4. 用户确认比对码一致后调用 [match] 发送 `pair-confirm`；
 * 5. 收到主机 `welcome` 后保存主机到 [KnownHostStore] 并结束本次临时配对连接。
 */
class AccountPairing(
    private val host: AccountHost,
    private val device: PairingDevice,
    private val client: ClientInfo,
    private val deviceKey: () -> NoiseKeyPair,
    private val store: KnownHostStore? = null,
    private val accountId: String? = null,
    private val connect: suspend () -> Pair<Transport, String>,
) {
    /** 同账号发现配对交互步骤。 */
    sealed class Step {
        data object Connecting : Step()
        data class Compare(val code: String, val matched: Boolean) : Step()
        data class Added(val host: KnownHost) : Step()
        data class Failed(val failure: AccountPairingFailure) : Step()
    }

    /** 建立传输层阶段即可确定归因的错误封装。 */
    class UnreachedException(val failure: AccountPairingFailure) : Exception(failure.rawValue)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val _steps = MutableSharedFlow<Step>(replay = 16, extraBufferCapacity = 16)

    private var runJob: Job? = null
    private var transport: Transport? = null
    private var channel: NoiseChannel? = null
    private var code: String? = null
    private var matched: Boolean = false
    private var done: Boolean = false
    private var lastClosing: String? = null

    /** 启动配对流程并返回步骤事件流（重复调用返回同一流程流）。 */
    fun steps(): Flow<Step> {
        scope.launch { start() }
        return _steps.asSharedFlow()
    }

    /** 用户确认双端 6 位比对码是否一致；传 false 将立即终止本次配对。 */
    suspend fun match(isMatch: Boolean) {
        if (!isMatch) {
            fail(AccountPairingFailure.VOID)
            return
        }
        val toEmit: Step? = mutex.withLock {
            if (done) return
            val currentCode = code ?: return
            if (matched) return
            val ch = channel ?: return
            val tr = transport ?: return
            matched = true
            try {
                for (frame in ch.seal(NoiseChannel.Message.Json(Discovery.CONFIRM_MESSAGE))) {
                    tr.send(frame)
                }
                Step.Compare(code = currentCode, matched = true)
            } catch (_: Throwable) {
                null
            }
        }
        if (toEmit != null) {
            _steps.emit(toEmit)
        } else {
            fail(AccountPairingFailure.UNREACHABLE)
        }
    }

    /** 取消配对并关闭底层连接。 */
    fun cancel() {
        scope.launch {
            val tr = mutex.withLock {
                if (done) return@withLock null
                done = true
                runJob?.cancel()
                transport
            }
            tr?.close()
            scope.cancel()
        }
    }

    private suspend fun start() {
        val shouldStart = mutex.withLock {
            if (runJob != null || done) false else {
                _steps.tryEmit(Step.Connecting)
                runJob = scope.launch { run() }
                true
            }
        }
        if (!shouldStart) return
    }

    private suspend fun run() {
        val (tr, origin) = try {
            connect()
        } catch (e: UnreachedException) {
            fail(e.failure)
            return
        } catch (e: CancellationException) {
            return
        } catch (_: Throwable) {
            fail(AccountPairingFailure.UNREACHABLE)
            return
        }

        val aborted = mutex.withLock {
            if (done) {
                true
            } else {
                transport = tr
                false
            }
        }
        if (aborted) {
            tr.close()
            return
        }

        try {
            val handshake = NoiseHandshake(
                pattern = NoisePattern.IK,
                role = NoiseHandshake.Role.Initiator(host.publicKey),
                staticKey = deviceKey(),
                prologue = Discovery.PROLOGUE,
            )
            tr.send(handshake.writeMessage())
            val reply = try {
                tr.receive()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                fail(AccountPairingFailure.HOST_OFFLINE)
                return
            }
            handshake.readMessage(reply)
            val hash = handshake.handshakeHash()
            val ch = NoiseChannel(handshake.split())

            val deviceNonce = Discovery.nonce()
            for (frame in ch.seal(NoiseChannel.Message.Json(Discovery.commitMessage(deviceNonce)))) {
                tr.send(frame)
            }

            var hostNonce: ByteArray? = null
            while (hostNonce == null) {
                val frame = tr.receive()
                val msg = ch.open(frame) as? NoiseChannel.Message.Json ?: continue
                if (msg.value.str("type") == "closing") {
                    lastClosing = msg.value.str("reason")
                    continue
                }
                val parsed = Discovery.hostNonce(msg.value)
                if (parsed == null) {
                    fail(AccountPairingFailure.VOID)
                    return
                }
                hostNonce = parsed
            }

            for (frame in ch.seal(NoiseChannel.Message.Json(Discovery.revealMessage(deviceNonce)))) {
                tr.send(frame)
            }
            val derivedCode = Discovery.code(handshakeHash = hash, hostNonce = hostNonce, deviceNonce = deviceNonce)
            for (frame in ch.seal(NoiseChannel.Message.Json(helloMessage(client, pairing = device)))) {
                tr.send(frame)
            }

            val shouldProceed = mutex.withLock {
                if (done) {
                    false
                } else {
                    channel = ch
                    code = derivedCode
                    true
                }
            }
            if (!shouldProceed) return
            _steps.emit(Step.Compare(code = derivedCode, matched = false))
            waitForWelcome(tr, origin)
        } catch (e: CancellationException) {
            tr.close()
        } catch (_: Throwable) {
            val reason = lastClosing
            fail(if (reason != null) AccountPairingFailure.fromClosingReason(reason) else AccountPairingFailure.VOID)
        }
    }

    private suspend fun waitForWelcome(tr: Transport, origin: String) {
        while (true) {
            val isDone = mutex.withLock { done }
            if (isDone) return
            val frame = tr.receive()
            val msg = mutex.withLock {
                val ch = channel ?: return
                ch.open(frame)
            } as? NoiseChannel.Message.Json ?: continue
            if (msg.value.str("type") == "closing") {
                lastClosing = msg.value.str("reason")
                continue
            }
            val welcome = Welcome.fromJson(msg.value) ?: continue
            added(welcome, origin)
            return
        }
    }

    private suspend fun added(welcome: Welcome, origin: String) {
        val known = KnownHost(
            name = welcome.name,
            publicKey = host.publicKey,
            addresses = welcome.addresses,
            platform = welcome.platform,
            version = welcome.hostVersion,
            deviceName = welcome.deviceName,
            relay = welcome.relay ?: HostRelay(id = host.relayId, urls = host.relays),
            lastRelay = origin,
            accountId = accountId,
        )
        try {
            store?.save(known)
        } catch (_: Throwable) {
            fail(AccountPairingFailure.VOID)
            return
        }
        val tr = mutex.withLock {
            if (done) return
            done = true
            transport
        }
        tr?.close()
        _steps.emit(Step.Added(known))
    }

    private suspend fun fail(failure: AccountPairingFailure) {
        val tr = mutex.withLock {
            if (done) return
            done = true
            runJob?.cancel()
            transport
        }
        tr?.close()
        _steps.emit(Step.Failed(failure))
    }

    companion object {
        /** 便捷工厂：通过 [RemoteChannel.RelayAccess] 拨号同账号主机所在的中继集合。 */
        fun viaRelay(
            host: AccountHost,
            device: PairingDevice,
            client: ClientInfo,
            deviceKey: () -> NoiseKeyPair,
            store: KnownHostStore? = null,
            accountId: String? = null,
            relayAccess: RemoteChannel.RelayAccess,
            timeoutMs: Long = 15_000L,
        ): AccountPairing {
            val endpoints = host.relays.map { RelayEndpoint(origin = it) }
            val id = host.relayId
            return AccountPairing(
                host = host,
                device = device,
                client = client,
                deviceKey = deviceKey,
                store = store,
                accountId = accountId,
            ) {
                if (!relayAccess.allowed()) throw UnreachedException(AccountPairingFailure.UNREACHABLE)
                val firstToken = relayAccess.token(null) ?: throw UnreachedException(AccountPairingFailure.SIGNED_OUT)
                suspend fun dialWith(token: String) = RelayDial.dial(
                    relays = endpoints,
                    id = id,
                    token = token,
                    timeoutMs = timeoutMs,
                    staggerMs = relayAccess.staggerMs,
                    open = relayAccess.open,
                )
                var result = dialWith(firstToken)
                if (result is RelayDialResult.Forbidden ||
                    (result is RelayDialResult.Refused && result.refusal == RelayRefusal.UNAUTHORIZED)
                ) {
                    val fresh = relayAccess.token(firstToken)
                    if (fresh != null && fresh != firstToken) {
                        result = dialWith(fresh)
                    }
                }
                when (result) {
                    is RelayDialResult.Joined -> RelayTransport(result.socket) to result.relay
                    RelayDialResult.Offline -> throw UnreachedException(AccountPairingFailure.HOST_OFFLINE)
                    RelayDialResult.Forbidden -> throw UnreachedException(AccountPairingFailure.WRONG_ACCOUNT)
                    is RelayDialResult.Refused -> {
                        if (result.refusal == RelayRefusal.UNAUTHORIZED) {
                            throw UnreachedException(AccountPairingFailure.WRONG_ACCOUNT)
                        }
                        throw UnreachedException(AccountPairingFailure.UNREACHABLE)
                    }
                    RelayDialResult.PinMismatch, RelayDialResult.Unreachable ->
                        throw UnreachedException(AccountPairingFailure.UNREACHABLE)
                }
            }
        }
    }
}
