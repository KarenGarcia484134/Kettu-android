package sh.kettu.kit.core

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Internal placeholder key marking a binary upload slot inside RPC params. */
const val BINARY_UPLOAD_REF_KEY: String = "\$kettu_upload_ref"

/**
 * Builds a placeholder object for a binary payload carried in `binaryUploads` under [key].
 * Channels replace this object with `{"$stream": id}` after streaming the bytes to the host.
 */
fun binaryUploadRef(key: String): JsonObject =
    JsonObject(mapOf(BINARY_UPLOAD_REF_KEY to JsonPrimitive(key)))

/** Extracts the upload key if [element] is a placeholder created by [binaryUploadRef]. */
fun binaryUploadRefKey(element: JsonElement): String? {
    val obj = element as? JsonObject ?: return null
    if (obj.size != 1) return null
    val prim = obj[BINARY_UPLOAD_REF_KEY] as? JsonPrimitive ?: return null
    return if (prim.isString) prim.content else null
}

/** 主机端推送来的单条协议事件。 */
data class HostEvent(
    val name: String,
    val payload: JsonElement?,
)

/** 主机 RPC 调用返回的协议级错误。 */
class HostRpcException(
    val code: String,
    override val message: String,
    /** 主机错误对象中 `data.reason` 提供的细分原因码。 */
    val reason: String? = null,
) : Exception(message)

/**
 * 客户端与 Kettu 主机之间的统一通道抽象。
 * 真实连接由 `RemoteChannel` 实现，单元测试与离线预览可由 `FixtureChannel` 替换。
 */
interface HostChannel {
    /** 向主机发送一次 RPC 请求并等待结果。 */
    suspend fun request(method: String, params: JsonObject = JsonObject(emptyMap())): JsonElement?

    /** Sends an RPC request with an explicit JSON `null` params payload when supported. */
    suspend fun requestNull(method: String): JsonElement? = request(method)

    /**
     * Sends an RPC request whose [params] contain binary upload placeholders created with
     * [binaryUploadRef], mapped to their raw byte payloads in [binaryUploads].
     *
     * Real channels stream each payload via `stream.open` -> chunked binary frames -> `stream.end`
     * and substitute `{"$stream": id}` before sending the JSON-RPC request.
     */
    suspend fun request(
        method: String,
        params: JsonObject,
        binaryUploads: Map<String, ByteArray>,
    ): JsonElement? = request(method, params)

    /** 持续接收主机推送的异步事件流。 */
    val events: Flow<HostEvent>

    /** 通知通道当前是否支持某项扩展能力（来自 welcome.features）。 */
    fun hasFeature(feature: String): Boolean = true

    /** 上传二进制块（用于附件图片/文件传输），返回上传后的标识或元数据。 */
    suspend fun sendBinary(streamId: String, data: ByteArray): JsonElement? =
        request(
            "attachments.upload",
            jsonObj("streamId" to streamId, "size" to data.size),
        )
}
