package sh.kettu.kit.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import sh.kettu.kit.core.KettuJson
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64

/** 标准 Base64 字节数组序列化器，与 iOS `JSONEncoder`/`JSONDecoder` 的 `Data` 编码格式兼容。 */
object Base64ByteArraySerializer : KSerializer<ByteArray> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Base64ByteArray", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ByteArray) {
        encoder.encodeString(Base64.getEncoder().encodeToString(value))
    }

    override fun deserialize(decoder: Decoder): ByteArray =
        Base64.getDecoder().decode(decoder.decodeString())
}

/**
 * 本设备已知的一台 Kettu 主机：记录其名称、握手校验公钥、最近可达直连地址、中继信息、
 * 推送验签公钥以及所属账号 ID（用于多账号折叠隔离）。
 */
@Serializable
data class KnownHost(
    val name: String,
    /** 主机 X25519 静态公钥（32 字节）。 */
    @Serializable(with = Base64ByteArraySerializer::class)
    val publicKey: ByteArray,
    /** 主机最近一次 welcome 公布的直连地址列表，拨号时并发尝试。 */
    val addresses: List<DirectAddress> = emptyList(),
    /** 主机操作系统平台（如 `darwin`、`linux`、`win32`）。 */
    val platform: String? = null,
    /** 主机端 Kettu 版本号。 */
    val version: String? = null,
    /** 主机给本设备起的名称。 */
    val deviceName: String? = null,
    /** 主机是否已移除本设备；为 true 时不再自动拨号，重新配对可清除。 */
    val wasRemoved: Boolean = false,
    /** 主机所在中继 ID 与中继地址列表；仅直连主机为 null。 */
    val relay: HostRelay? = null,
    /** 最近一次成功连通的中继源地址，下次优先尝试。 */
    val lastRelay: String? = null,
    /** 主机 Ed25519 签名公钥（用于端到端推送验签），首次读取通知状态后缓存。 */
    @Serializable(with = Base64ByteArraySerializer::class)
    val signingKey: ByteArray? = null,
    /** 关联的 Kettu 账号 ID；直连或自建中继等无账号绑定主机为 null。 */
    val accountId: String? = null,
) {
    /** 主机唯一标识：公钥 SHA-256 前 16 字节小写十六进制（与主机端设备 ID 算法一致）。 */
    val id: String
        get() = deviceId(publicKey)

    /** 推送通知中标识该主机的 ID（Ed25519 签名公钥的 Relay hostId）。 */
    val signingId: String?
        get() = signingKey?.let { Relay.hostId(it) }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is KnownHost) return false
        return name == other.name &&
            publicKey.contentEquals(other.publicKey) &&
            addresses == other.addresses &&
            platform == other.platform &&
            version == other.version &&
            deviceName == other.deviceName &&
            wasRemoved == other.wasRemoved &&
            relay == other.relay &&
            lastRelay == other.lastRelay &&
            ((signingKey == null && other.signingKey == null) ||
                (signingKey != null && other.signingKey != null && signingKey.contentEquals(other.signingKey))) &&
            accountId == other.accountId
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + publicKey.contentHashCode()
        result = 31 * result + addresses.hashCode()
        result = 31 * result + (platform?.hashCode() ?: 0)
        result = 31 * result + (version?.hashCode() ?: 0)
        result = 31 * result + (deviceName?.hashCode() ?: 0)
        result = 31 * result + wasRemoved.hashCode()
        result = 31 * result + (relay?.hashCode() ?: 0)
        result = 31 * result + (lastRelay?.hashCode() ?: 0)
        result = 31 * result + (signingKey?.contentHashCode() ?: 0)
        result = 31 * result + (accountId?.hashCode() ?: 0)
        return result
    }

    companion object {
        /** 派生密钥对应的主机/设备 ID（SHA-256 前 16 字节小写 hex）。 */
        fun deviceId(publicKey: ByteArray): String =
            HexCodec.encode(CryptoPrimitives.sha256(publicKey).copyOfRange(0, 16))
    }
}

/** 按当前账号折叠隔离后的主机分组视图。 */
data class AccountHostGroups(
    /** 当前登录账号可见的主机列表（含属于当前账号的主机及未绑定账号的本地/自建中继主机）。 */
    val current: List<KnownHost>,
    /** 其他账号下的主机（按账号 ID 折叠隔离，切换回对应账号前默认收起且不混入当前视图）。 */
    val otherAccounts: Map<String, List<KnownHost>>,
)

/**
 * 已知主机持久化仓库：线程安全、原子落盘、支持 [StateFlow] 观察以及按账号折叠隔离。
 */
class KnownHostStore(val file: File) {
    @Serializable
    private data class StoredFile(
        val version: Int = 1,
        val hosts: List<KnownHost> = emptyList(),
    )

    private val lock = Any()
    private val _hostsFlow: MutableStateFlow<List<KnownHost>>

    /** 当前全部已知主机列表（实时响应变更）。 */
    val hostsFlow: StateFlow<List<KnownHost>>
        get() = _hostsFlow.asStateFlow()

    /** 当前全部已知主机快照。 */
    val hosts: List<KnownHost>
        get() = synchronized(lock) { _hostsFlow.value }

    init {
        val loaded = loadFromDisk()
        _hostsFlow = MutableStateFlow(loaded)
    }

    /** 新增或按公钥 ID 覆盖已有主机。 */
    fun save(host: KnownHost) {
        update { list ->
            val index = list.indexOfFirst { it.id == host.id }
            if (index >= 0) {
                list[index] = host
            } else {
                list.add(host)
            }
        }
    }

    /** 按主机 ID 删除已知主机。 */
    fun remove(id: String) {
        update { list ->
            list.removeAll { it.id == id }
        }
    }

    /** 移除某个账号下的全部主机（例如清除旧账号本地缓存时使用）。 */
    fun removeAccount(accountId: String) {
        update { list ->
            list.removeAll { it.accountId == accountId }
        }
    }

    /** 返回属于指定账号（或无账号绑定）的可见主机列表。 */
    fun hostsForAccount(accountId: String?): List<KnownHost> = hosts.filter { host ->
        host.accountId == null || (accountId != null && host.accountId == accountId)
    }

    /** 将全部主机按 `accountId` 分组（`null` 键表示本地/无账号绑定主机）。 */
    fun groupedByAccount(): Map<String?, List<KnownHost>> = hosts.groupBy { it.accountId }

    /**
     * 按当前登录账号生成折叠隔离分组：
     * - [AccountHostGroups.current]：当前账号主机 + 本地直连/自建中继主机（`accountId == null`）
     * - [AccountHostGroups.otherAccounts]：其他非当前账号的主机，按账号 ID 折叠隔离
     */
    fun accountGroups(currentAccountId: String?): AccountHostGroups {
        val current = ArrayList<KnownHost>()
        val others = LinkedHashMap<String, MutableList<KnownHost>>()
        for (host in hosts) {
            val owner = host.accountId
            if (owner == null || owner == currentAccountId) {
                current.add(host)
            } else {
                others.getOrPut(owner) { ArrayList() }.add(host)
            }
        }
        return AccountHostGroups(current = current, otherAccounts = others)
    }

    private fun update(change: (MutableList<KnownHost>) -> Unit) {
        synchronized(lock) {
            val next = _hostsFlow.value.toMutableList()
            change(next)
            writeToDisk(next)
            _hostsFlow.value = next.toList()
        }
    }

    private fun loadFromDisk(): List<KnownHost> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText(Charsets.UTF_8)
            KettuJson.decodeFromString(StoredFile.serializer(), text).hosts
        } catch (_: Exception) {
            // 文件损坏时退回空列表，不阻塞应用启动（与 iOS 行为一致）。
            emptyList()
        }
    }

    private fun writeToDisk(list: List<KnownHost>) {
        file.parentFile?.mkdirs()
        val encoded = KettuJson.encodeToString(StoredFile.serializer(), StoredFile(version = 1, hosts = list))
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(encoded, Charsets.UTF_8)
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
