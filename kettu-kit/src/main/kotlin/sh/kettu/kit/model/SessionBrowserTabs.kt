package sh.kettu.kit.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.HostRpcException
import java.net.URI

/**
 * A browser tab currently open inside a desktop session, returned by `browser.tabs`
 * and pushed live via `browser.tabs` host events.
 */
@Serializable
data class SessionBrowserTab(
    val id: String,
    val url: String = "",
    val title: String = "",
    val active: Boolean = false,
    val opener: Opener? = null,
) {
    @Serializable(with = SessionBrowserTabOpenerSerializer::class)
    enum class Opener(val rawValue: String) {
        USER("user"),
        AGENT("agent"),
        OTHER("other");

        companion object {
            fun fromRaw(raw: String?): Opener =
                entries.firstOrNull { it.rawValue == raw } ?: OTHER
        }
    }

    /** Human-readable tab title, falling back to a concise address or `"New tab"`. */
    val displayName: String
        get() {
            val trimmedTitle = title.trim()
            if (trimmedTitle.isNotEmpty()) return trimmedTitle
            val addr = shortAddress
            if (addr.isNotEmpty()) return addr
            return "New tab"
        }

    /** Normalized http(s) URL when the tab points to a real web page, or null for internal/blank tabs. */
    val webUrl: String?
        get() {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
            return runCatching {
                val uri = URI(trimmed)
                if (uri.host.isNullOrBlank()) null else trimmed
            }.getOrNull()
        }

    /** Compact host + path address (without scheme or trailing slash) for subtitles and fallback names. */
    val shortAddress: String
        get() = formatAddress(url)

    /** Secondary subtitle shown beneath [displayName], omitted when identical to the title. */
    val subtitle: String?
        get() {
            val addr = shortAddress
            if (addr.isEmpty()) return null
            if (addr.equals(title.trim(), ignoreCase = true)) return null
            return addr
        }

    /** Short identifier embedded in `@page:<shortId>` mentions. */
    val shortId: String
        get() {
            val raw = id.trim()
            if (raw.isEmpty()) return "tab"
            val stripped = raw.removePrefix("tab-").removePrefix("page-")
            val token = stripped.ifEmpty { raw }
            return if (token.length <= 8) token else token.take(8)
        }

    /** Display token inserted into the composer when referencing this tab (`@page:<shortId>`). */
    val mentionToken: String
        get() = "@page:$shortId"

    /** Structured reference attached to `UserContent.Ref` when sending the message. */
    val ref: ContentRef.Page
        get() = ContentRef.Page(tabId = id, name = displayName)

    /** Returns true when a composer `@` mention query matches this tab. */
    fun matches(query: String): Boolean {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return true
        val normalized = if (trimmed.startsWith("page:")) trimmed.removePrefix("page:").trim() else trimmed
        if (normalized.isEmpty()) return true
        if ("page".contains(trimmed) || "browser".contains(trimmed) || "tab".contains(trimmed)) {
            return true
        }
        return title.lowercase().contains(normalized) ||
            url.lowercase().contains(normalized) ||
            shortAddress.lowercase().contains(normalized) ||
            id.lowercase().contains(normalized) ||
            shortId.lowercase().contains(normalized) ||
            mentionToken.lowercase().contains(trimmed)
    }

    companion object {
        /** Parses a `browser.tabs` event payload into `(sessionId, tabs)` or null for any other event. */
        fun fromEvent(json: JsonElement?): Pair<String, List<SessionBrowserTab>>? {
            val obj = json as? JsonObject ?: return null
            if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "browser.tabs") return null
            val sessionId = (obj["sessionId"] as? JsonPrimitive)?.contentOrNull ?: return null
            val arr = obj["tabs"] as? JsonArray ?: JsonArray(emptyList())
            val tabs = arr.mapNotNull { item: JsonElement ->
                runCatching { ModelJson.decodeFromJsonElement<SessionBrowserTab>(item) }.getOrNull()
            }
            return sessionId to tabs
        }

        /** Formats a URL into a concise `host[:port]/path` string suitable for row subtitles. */
        fun formatAddress(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.equals("about:blank", ignoreCase = true)) return ""
            return runCatching {
                val uri = URI(trimmed)
                val host = uri.host?.removePrefix("www.") ?: return trimmed
                val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                val rawPath = uri.rawPath.orEmpty().trimEnd('/')
                val pathPart = if (rawPath.isNotEmpty() && rawPath != "/") rawPath else ""
                "$host$portPart$pathPart"
            }.getOrElse { trimmed }
        }
    }
}

private object SessionBrowserTabOpenerSerializer : KSerializer<SessionBrowserTab.Opener> {
    override val descriptor = PrimitiveSerialDescriptor("SessionBrowserTabOpener", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: SessionBrowserTab.Opener) = encoder.encodeString(value.rawValue)
    override fun deserialize(decoder: Decoder): SessionBrowserTab.Opener =
        SessionBrowserTab.Opener.fromRaw(decoder.decodeString())
}

@Serializable
private data class BrowserTabsResponse(
    val tabs: List<SessionBrowserTab> = emptyList(),
)

/** Lists open desktop browser tabs attached to [sessionId]. */
suspend fun HostClient.browserTabs(sessionId: String): List<SessionBrowserTab> {
    val result = call<BrowserTabsResponse>(
        "browser.tabs",
        buildJsonObject { put("sessionId", sessionId) },
    )
    return result.tabs
}

/**
 * Pure per-host state tracker for session browser tabs with:
 * - revision guards so an older RPC response never clobbers a newer `browser.tabs` event,
 * - graceful `unknown_method` fallback on older hosts so repeated calls are skipped until reconnect,
 * - clean reset on disconnect/reconnect or session removal.
 */
class SessionBrowserTabsTracker {
    private val tabsBySession = LinkedHashMap<String, List<SessionBrowserTab>>()
    private val loadedSessions = HashSet<String>()
    private val revisions = HashMap<String, Long>()
    private var supported: Boolean = true
    private var connectionGeneration: Long = 0L

    /** Snapshot map of sessionId -> open tabs (sessions with zero tabs are omitted). */
    fun snapshot(): Map<String, List<SessionBrowserTab>> = LinkedHashMap(tabsBySession)

    /** Open tabs for [sessionId], or empty when none are open or unsupported. */
    fun tabs(sessionId: String): List<SessionBrowserTab> = tabsBySession[sessionId].orEmpty()

    /** Whether the current host supports `browser.tabs`. */
    val isSupported: Boolean get() = supported

    /** True when [sessionId] already has live data from an RPC or push event in this connection. */
    fun isLoaded(sessionId: String): Boolean = sessionId in loadedSessions

    /**
     * Begins a fetch token for [sessionId]. Returns `(generation, revision)` or null if this host
     * already responded with `unknown_method`.
     */
    fun beginFetch(sessionId: String): Pair<Long, Long>? {
        if (!supported) return null
        val rev = revisions[sessionId] ?: 0L
        return connectionGeneration to rev
    }

    /** Applies a fetched list if neither the connection nor the session's revision advanced since [beginFetch]. */
    fun applyFetchSuccess(
        sessionId: String,
        token: Pair<Long, Long>,
        tabs: List<SessionBrowserTab>,
    ): Boolean {
        val (gen, rev) = token
        if (gen != connectionGeneration) return false
        if ((revisions[sessionId] ?: 0L) != rev) return false
        loadedSessions.add(sessionId)
        setTabs(sessionId, tabs)
        return true
    }

    /** Handles a failed `browser.tabs` RPC, disabling further probes when the host returns `unknown_method`. */
    fun applyFetchFailure(token: Pair<Long, Long>, error: Throwable) {
        if (token.first != connectionGeneration) return
        if (error is HostRpcException && error.code == "unknown_method") {
            supported = false
            tabsBySession.clear()
            loadedSessions.clear()
        }
    }

    /** Applies a live `browser.tabs` push event, bumping the session's revision so stale RPCs are ignored. */
    fun applyEvent(sessionId: String, tabs: List<SessionBrowserTab>) {
        revisions[sessionId] = (revisions[sessionId] ?: 0L) + 1L
        loadedSessions.add(sessionId)
        setTabs(sessionId, tabs)
    }

    /** Removes cached state for a deleted session. */
    fun removeSession(sessionId: String) {
        tabsBySession.remove(sessionId)
        loadedSessions.remove(sessionId)
        revisions.remove(sessionId)
    }

    /** Clears transient tab lists on disconnect/reconnect so tabs are re-fetched cleanly. */
    fun resetForConnectionChange() {
        connectionGeneration += 1L
        supported = true
        tabsBySession.clear()
        loadedSessions.clear()
        revisions.clear()
    }

    private fun setTabs(sessionId: String, tabs: List<SessionBrowserTab>) {
        if (tabs.isEmpty()) {
            tabsBySession.remove(sessionId)
        } else {
            tabsBySession[sessionId] = tabs
        }
    }
}
