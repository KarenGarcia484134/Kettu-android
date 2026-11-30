package sh.kettu.kit.client

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import sh.kettu.kit.model.QuosparrReadResult

suspend fun HostClient.readQuosparr(
    refresh: Boolean = false,
    provider: String? = null,
): QuosparrReadResult = call(
    "quosparr.read",
    buildJsonObject {
        if (refresh) put("refresh", true)
        if (provider in setOf("codex", "gemini", "grok", "claude")) put("provider", provider)
    },
)
