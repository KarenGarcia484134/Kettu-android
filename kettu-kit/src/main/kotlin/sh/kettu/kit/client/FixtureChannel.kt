package sh.kettu.kit.client

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str
import java.util.concurrent.CopyOnWriteArrayList

// ============================================================================
// 可注入测试与离线演示数据的 HostChannel 实现（FixtureChannel）
// ============================================================================

/** 已录制的一条客户端 RPC 调用记录（供单元测试断言方法名与参数）。 */
data class RecordedRequest(
    val method: String,
    val params: JsonObject,
    val binaryUploads: Map<String, ByteArray> = emptyMap(),
)

/**
 * 面向单元测试、UI 预览与离线 Demo 模式的 [HostChannel] 内存实现。
 * 支持：
 * - 按方法名注册静态 JSON 响应、动态 lambda 处理器或模拟 [HostRpcException]；
 * - 记录全部发出请求的顺序与参数；
 * - 主动向 [events] 推送模拟主机实时事件；
 * - 提供 [FixtureChannel.demo] 开箱即用的离线演示主机数据集。
 */
class FixtureChannel(
    private val features: Set<String> = setOf("load", "image-refs", "tool-digests"),
    private val fallback: (suspend (method: String, params: JsonObject) -> JsonElement?)? = null,
) : HostChannel {

    private val handlers = LinkedHashMap<String, suspend (JsonObject) -> JsonElement?>()
    private val _recorded = CopyOnWriteArrayList<RecordedRequest>()
    private val _events = MutableSharedFlow<HostEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 截至目前已接收的全部请求记录快照。 */
    val recorded: List<RecordedRequest> get() = _recorded.toList()

    /** 最近一次发出的请求记录。 */
    val lastRequest: RecordedRequest? get() = _recorded.lastOrNull()

    override val events: Flow<HostEvent> = _events.asSharedFlow()

    override fun hasFeature(feature: String): Boolean = feature in features

    /** 注册静态 JSON 响应（已解析的 [JsonElement]）。 */
    fun respond(method: String, result: JsonElement?): FixtureChannel = apply {
        synchronized(handlers) { handlers[method] = { result } }
    }

    /** 注册静态 JSON 字符串响应（解析失败时立即抛错，便于测试暴露语法问题）。 */
    fun respondJson(method: String, rawJson: String): FixtureChannel = apply {
        val parsed = KettuJson.parseToJsonElement(rawJson)
        respond(method, parsed)
    }

    /** 注册返回 `null` 的无结果成功响应。 */
    fun respondOk(method: String): FixtureChannel = respond(method, JsonNull)

    /** 注册动态处理器，可基于请求参数实时计算响应或抛出异常。 */
    fun handle(method: String, block: suspend (JsonObject) -> JsonElement?): FixtureChannel = apply {
        synchronized(handlers) { handlers[method] = block }
    }

    /** 为指定方法注册模拟 RPC 错误。 */
    fun fail(method: String, code: String, message: String = code): FixtureChannel = apply {
        handle(method) { throw HostRpcException(code, message) }
    }

    /** 清空已录制的请求历史。 */
    fun clearRecorded() {
        _recorded.clear()
    }

    /** 向事件流推送一条模拟主机事件。 */
    suspend fun emitEvent(name: String, payload: JsonElement? = null) {
        _events.emit(HostEvent(name = name, payload = payload))
    }

    /** 非挂起尝试向事件流推送一条模拟主机事件（测试同步注入时便捷使用）。 */
    fun tryEmitEvent(name: String, payload: JsonElement? = null): Boolean =
        _events.tryEmit(HostEvent(name = name, payload = payload))

    override suspend fun request(method: String, params: JsonObject): JsonElement? =
        request(method, params, emptyMap())

    override suspend fun request(
        method: String,
        params: JsonObject,
        binaryUploads: Map<String, ByteArray>,
    ): JsonElement? {
        _recorded.add(RecordedRequest(method = method, params = params, binaryUploads = binaryUploads))
        val handler = synchronized(handlers) { handlers[method] }
        if (handler != null) return handler(params)
        if (fallback != null) return fallback.invoke(method, params)
        throw HostRpcException("unknown_method", "FixtureChannel 未注册方法: $method")
    }

    companion object {
        /**
         * 创建一个内置完整离线演示数据的 [FixtureChannel]，覆盖会话列表、快照、
         * Agents、Projects、Git 状态、文件树、Artifacts、Tasks、Routines、Usage、
         * HostDetails 与 HostLoad，便于 UI 预览与集成冒烟验证。
         */
        fun demo(nowMs: Double = 1_764_000_000_000.0, bench: Boolean = false): FixtureChannel {
            val channel = FixtureChannel()
            val projectPath = "/Users/demo/Projects/KettuApp"
            val sessionId = "sess-demo-1"

            channel.respondJson(
                "host.info",
                """
                {
                  "name": "Demo Mac Studio",
                  "version": "0.1.22",
                  "system": "macOS 15.3 (arm64)",
                  "sharing": true,
                  "updates": true,
                  "remoteUpdateFlow": true,
                  "remoteSwitch": true,
                  "remoteReset": true,
                  "ownRelay": true
                }
                """.trimIndent(),
            )
            channel.respondOk("remote.pendingDiscovery")

            channel.respondJson(
                "agents.list",
                """
                [
                  {
                    "id": "claude-code",
                    "name": "Claude Code",
                    "state": "ready",
                    "version": "2.0.14",
                    "capabilities": { "rewind": true },
                    "account": { "kind": "account", "label": "Claude Max", "email": "demo@kettu.sh", "tier": "5x" },
                    "limits": [
                      { "window": "five_hour", "label": "5-hour", "usedPercent": 32.0, "resetsAt": ${nowMs + 7_200_000.0}, "state": "ok", "observedAt": $nowMs },
                      { "window": "seven_day", "label": "Weekly", "usedPercent": 48.0, "resetsAt": ${nowMs + 259_200_000.0}, "state": "ok", "observedAt": $nowMs }
                    ]
                  },
                  {
                    "id": "codex",
                    "name": "Codex",
                    "state": "ready",
                    "version": "0.9.4",
                    "capabilities": { "rewind": true },
                    "account": { "kind": "account", "label": "ChatGPT Pro", "email": "demo@kettu.sh" },
                    "limits": []
                  }
                ]
                """.trimIndent(),
            )

            channel.respondJson(
                "agents.options",
                """
                [
                  {
                    "agentId": "claude-code",
                    "config": [
                      {
                        "id": "model",
                        "name": "Model",
                        "category": "model",
                        "type": "select",
                        "value": "claude-sonnet-4-6",
                        "choices": [
                          { "value": "claude-opus-4-6", "name": "Claude Opus 4.6", "description": "Deepest reasoning for complex architecture" },
                          { "value": "claude-sonnet-4-6", "name": "Claude Sonnet 4.6", "description": "Balanced speed and coding quality" },
                          { "value": "claude-haiku-4-5", "name": "Claude Haiku 4.5", "description": "Fastest for quick edits and searches" }
                        ]
                      },
                      {
                        "id": "mode",
                        "name": "Permission mode",
                        "category": "mode",
                        "type": "select",
                        "value": "ask",
                        "choices": [
                          { "value": "ask", "name": "Ask before edits" },
                          { "value": "auto-edit", "name": "Auto-accept edits" },
                          { "value": "plan", "name": "Plan mode" }
                        ]
                      },
                      {
                        "id": "thought",
                        "name": "Thinking effort",
                        "category": "thought_level",
                        "type": "select",
                        "value": "medium",
                        "choices": [
                          { "value": "low", "name": "Low" },
                          { "value": "medium", "name": "Medium" },
                          { "value": "high", "name": "High" }
                        ]
                      }
                    ]
                  },
                  {
                    "agentId": "codex",
                    "config": [
                      {
                        "id": "model",
                        "name": "Model",
                        "category": "model",
                        "type": "select",
                        "value": "gpt-5.3-codex",
                        "choices": [
                          { "value": "gpt-5.3-codex", "name": "GPT-5.3 Codex" },
                          { "value": "gpt-5.2-codex", "name": "GPT-5.2 Codex" }
                        ]
                      },
                      {
                        "id": "mode",
                        "name": "Permission mode",
                        "category": "mode",
                        "type": "select",
                        "value": "ask",
                        "choices": [
                          { "value": "ask", "name": "Ask before edits" },
                          { "value": "auto-edit", "name": "Auto-accept edits" }
                        ]
                      }
                    ]
                  }
                ]
                """.trimIndent(),
            )

            var demoProjectIcon: JsonElement = JsonNull
            channel.handle("projects.list") {
                buildJsonObject {
                    put("path", projectPath)
                    put("name", "KettuApp")
                    put("missing", false)
                    put("lastOpenedAt", nowMs)
                    if (demoProjectIcon !is JsonNull) {
                        put("icon", demoProjectIcon)
                    }
                }.let { JsonArray(listOf(it)) }
            }
            channel.handle("projects.update") { params ->
                val targetPath = params.str("path") ?: projectPath
                val requestedName = params.str("name")?.takeIf { it.isNotBlank() } ?: "KettuApp"
                if (params.containsKey("icon")) {
                    demoProjectIcon = params["icon"] ?: JsonNull
                }
                val updated = buildJsonObject {
                    put("path", targetPath)
                    put("name", requestedName)
                    put("missing", false)
                    put("lastOpenedAt", nowMs)
                    if (demoProjectIcon !is JsonNull) {
                        put("icon", demoProjectIcon)
                    }
                }
                channel.tryEmitEvent(
                    "projects.changed",
                    buildJsonObject {
                        put("projects", JsonArray(listOf(updated)))
                    },
                )
                updated
            }

            val sessions = KettuJson.parseToJsonElement(
                """
                [
                  {
                    "id": "$sessionId",
                    "agentId": "claude-code",
                    "projectPath": "$projectPath",
                    "scratch": false,
                    "title": "重构 Android 原生协议层",
                    "status": "ready",
                    "attention": "none",
                    "permissionCount": 0,
                    "createdAt": ${nowMs - 3_600_000.0},
                    "updatedAt": $nowMs,
                    "origin": "user",
                    "branch": "feat/native-kotlin",
                    "model": "claude-sonnet-4-6",
                    "pinnedAt": ${nowMs - 1_800_000.0}
                  }
                ]
                """.trimIndent(),
            ) as JsonArray
            channel.respond("sessions.list", if (bench) JsonArray(listOf(BenchThread.summary(nowMs)) + sessions) else sessions)

            val snapshotJson = buildJsonObject {
                put("session", buildJsonObject {
                    put("id", sessionId)
                    put("agentId", "claude-code")
                    put("projectPath", projectPath)
                    put("status", "ready")
                    put("title", "重构 Android 原生协议层")
                    put(
                        "config",
                        KettuJson.parseToJsonElement(
                            """
                            [
                              {
                                "id": "model",
                                "name": "Model",
                                "category": "model",
                                "type": "select",
                                "value": "claude-sonnet-4-6",
                                "choices": [
                                  { "value": "claude-opus-4-6", "name": "Claude Opus 4.6", "description": "Deepest reasoning for complex architecture" },
                                  { "value": "claude-sonnet-4-6", "name": "Claude Sonnet 4.6", "description": "Balanced speed and coding quality" },
                                  { "value": "claude-haiku-4-5", "name": "Claude Haiku 4.5", "description": "Fastest for quick edits and searches" }
                                ]
                              },
                              {
                                "id": "mode",
                                "name": "Permission mode",
                                "category": "mode",
                                "type": "select",
                                "value": "ask",
                                "choices": [
                                  { "value": "ask", "name": "Ask before edits" },
                                  { "value": "auto-edit", "name": "Auto-accept edits" },
                                  { "value": "plan", "name": "Plan mode" }
                                ]
                              },
                              {
                                "id": "thought",
                                "name": "Thinking effort",
                                "category": "thought_level",
                                "type": "select",
                                "value": "medium",
                                "choices": [
                                  { "value": "low", "name": "Low" },
                                  { "value": "medium", "name": "Medium" },
                                  { "value": "high", "name": "High" }
                                ]
                              }
                            ]
                            """.trimIndent(),
                        ),
                    )
                    put("commands", JsonArray(emptyList()))
                    put("usage", KettuJson.parseToJsonElement("""{ "used": 42800, "size": 200000 }"""))
                    put("createdAt", nowMs - 3_600_000.0)
                    put("updatedAt", nowMs)
                    put("origin", "user")
                    put("queue", JsonArray(emptyList()))
                    put("queuePaused", false)
                })
                put(
                    "entries",
                    KettuJson.parseToJsonElement(
                        """
                        [
                          {
                            "id": "e-1",
                            "kind": "user",
                            "content": [{ "kind": "text", "text": "帮我检查 KettuKit 模型与 RPC 协议，确认和 iOS 端字节级一致。" }],
                            "at": ${nowMs - 120_000.0}
                          },
                          {
                            "id": "e-2",
                            "kind": "agent",
                            "markdown": "已核对完毕，全部模型和主机 RPC 方法均与桌面/iOS 协议保持一致：\n\n- **Noise_IK / IKpsk1**：6 份标准测试向量全部逐字节通过\n- **增量流式补丁**：`ThreadState` 浅合并保留未知字段\n\n```bash\n./gradlew :kettu-kit:test --console=plain\n```",
                            "streaming": false,
                            "at": ${nowMs - 60_000.0}
                          }
                        ]
                        """.trimIndent(),
                    ),
                )
                put("seq", 2)
            }
            val demoEntries = (snapshotJson["entries"] as JsonArray)
                .map { it as JsonObject }
                .toMutableList()
            var demoSeq = 2
            var demoSetAside: List<JsonObject>? = null
            var demoSavedDraft: JsonArray = JsonArray(emptyList())
            val demoRewindLock = Any()

            fun buildDemoSnapshot(): JsonObject = synchronized(demoRewindLock) {
                val baseSession = snapshotJson["session"] as JsonObject
                val sessionObj = if (demoSetAside != null) {
                    val turns = demoSetAside!!.count { it.str("kind") == "user" }
                    JsonObject(baseSession + ("rewound" to buildJsonObject { put("turns", turns) }))
                } else {
                    baseSession
                }
                buildJsonObject {
                    put("session", sessionObj)
                    put("entries", JsonArray(demoEntries.toList()))
                    put("seq", demoSeq)
                }
            }

            val benchSnapshot = if (bench) BenchThread.snapshot(nowMs) else null
            channel.handle("sessions.open") { params ->
                if (benchSnapshot != null && params.str("sessionId") == BenchThread.SESSION_ID) benchSnapshot else buildDemoSnapshot()
            }
            channel.handle("sessions.snapshot") { params ->
                if (benchSnapshot != null && params.str("sessionId") == BenchThread.SESSION_ID) benchSnapshot else buildDemoSnapshot()
            }
            channel.handle("sessions.rewind") { params ->
                val sid = params.str("sessionId") ?: sessionId
                val entryId = params.str("entryId") ?: throw HostRpcException("invalid", "Missing entryId")
                val incomingDraft = params["draft"] as? JsonArray ?: JsonArray(emptyList())
                val (content, nextSeq, turns) = synchronized(demoRewindLock) {
                    val idx = demoEntries.indexOfFirst { it.str("id") == entryId }
                    if (idx < 0) throw HostRpcException("restricted", "Entry cannot be rewound")
                    val targetContent = demoEntries[idx]["content"] as? JsonArray ?: JsonArray(emptyList())
                    val removed = demoEntries.subList(idx, demoEntries.size).toList()
                    demoEntries.subList(idx, demoEntries.size).clear()
                    if (demoSetAside == null) demoSavedDraft = incomingDraft
                    demoSetAside = removed + (demoSetAside ?: emptyList())
                    demoSeq += 1
                    val totalTurns = demoSetAside!!.count { it.str("kind") == "user" }
                    Triple(targetContent, demoSeq, totalTurns)
                }
                channel.tryEmitEvent(
                    "session.patches",
                    buildJsonObject {
                        put(
                            "batch",
                            buildJsonObject {
                                put("sessionId", sid)
                                put("seq", nextSeq)
                                put(
                                    "patches",
                                    JsonArray(
                                        listOf(
                                            buildJsonObject {
                                                put("op", "thread.truncate")
                                                put("id", entryId)
                                            },
                                            buildJsonObject {
                                                put("op", "session.update")
                                                put(
                                                    "changes",
                                                    buildJsonObject {
                                                        put("rewound", buildJsonObject { put("turns", turns) })
                                                    },
                                                )
                                            },
                                        ),
                                    ),
                                )
                            },
                        )
                    },
                )
                buildJsonObject { put("content", content) }
            }
            channel.handle("sessions.putBack") { params ->
                val sid = params.str("sessionId") ?: sessionId
                val (restoredEntries, restoredDraft, nextSeq) = synchronized(demoRewindLock) {
                    val aside = demoSetAside ?: throw HostRpcException("restricted", "Nothing to put back")
                    demoEntries.addAll(aside)
                    val draft = demoSavedDraft
                    demoSetAside = null
                    demoSavedDraft = JsonArray(emptyList())
                    demoSeq += 1
                    Triple(aside, draft, demoSeq)
                }
                val patches = restoredEntries.map { entry ->
                    buildJsonObject {
                        put("op", "entry.add")
                        put("entry", entry)
                    }
                } + buildJsonObject {
                    put("op", "session.update")
                    put("changes", buildJsonObject { put("rewound", JsonNull) })
                }
                channel.tryEmitEvent(
                    "session.patches",
                    buildJsonObject {
                        put(
                            "batch",
                            buildJsonObject {
                                put("sessionId", sid)
                                put("seq", nextSeq)
                                put("patches", JsonArray(patches))
                            },
                        )
                    },
                )
                buildJsonObject { put("draft", restoredDraft) }
            }
            channel.respondOk("sessions.watch")
            channel.respondOk("sessions.unwatch")
            channel.respondOk("sessions.show")
            channel.respondOk("sessions.attachEarly")

            channel.respondJson(
                "git.status",
                """
                {
                  "projectPath": "$projectPath",
                  "repo": { "root": "$projectPath", "gitDir": "$projectPath/.git" },
                  "head": { "branch": "feat/native-kotlin", "oid": "abcdef1234567890", "detached": false },
                  "upstream": { "name": "origin/feat/native-kotlin", "ahead": 2, "behind": 0 },
                  "base": { "name": "main", "ahead": 2, "behind": 0 },
                  "changes": { "staged": 0, "unstaged": 3, "untracked": 1, "conflicted": 0, "insertions": 120, "deletions": 8 },
                  "commits": [
                    { "oid": "abcdef1234567890", "subject": "feat(android): add domain models", "authoredAt": $nowMs, "pushed": false }
                  ],
                  "remote": { "name": "origin", "url": "https://github.com/KettuAI/Kettu.git", "github": { "owner": "KettuAI", "repo": "Kettu" } },
                  "defaultBranch": "main",
                  "push": { "kind": "remote", "remote": "origin", "branch": "feat/native-kotlin", "setUpstream": false, "github": { "owner": "KettuAI", "repo": "Kettu" } },
                  "updatedAt": $nowMs,
                  "stale": false
                }
                """.trimIndent(),
            )
            channel.respondOk("git.unwatch")

            channel.respondJson(
                "files.list",
                """
                {
                  "paths": ["README.md", "src/main/kotlin/App.kt", "src/test/kotlin/AppTest.kt"],
                  "truncated": false
                }
                """.trimIndent(),
            )

            channel.respondJson("artifacts.list", "[]")
            channel.respondJson("tasks.list", "[]")
            channel.respondJson("workflows.list", "[]")
            channel.respondJson("routines.list", """{ "routines": [], "active": [] }""")
            channel.respondJson("sessions.outline", """{ "entries": [] }""")
            channel.respondJson("sessions.requests", """{ "entries": [] }""")
            channel.respondJson("sessions.outputs", """{ "sessions": [] }""")
            channel.respondJson("sessions.context", "null")
            channel.respondJson("usage.status", """{ "running": false, "agents": [] }""")
            channel.respondJson(
                "usage.total",
                """{ "total": 1842600, "byAgent": { "claude-code": 1342600, "codex": 500000 }, "requests": 146, "turns": 42, "cost": 18.45, "unpricedTokens": 0, "cacheSaved": 9.82 }""",
            )
            channel.handle("usage.summary") { params ->
                val dayCount = (params["dayStarts"] as? JsonArray)?.size ?: 30
                val lastIdx = (dayCount - 1).coerceAtLeast(0)
                val daysJson = (0 until minOf(12, dayCount)).joinToString(",") { offset ->
                    val d = (lastIdx - offset).coerceAtLeast(0)
                    val base = 35_000 + ((offset * 17_321) % 85_000)
                    """{"day":$d,"agentId":"claude-code","input":$base,"output":${base / 4},"reasoning":${base / 10},"cacheRead":${base * 3},"cacheWrite":${base / 2},"requests":${6 + offset % 9},"turns":${2 + offset % 4},"cost":${"%.2f".format(0.75 + (offset % 5) * 0.42)},"cacheSaved":0.64}"""
                }
                KettuJson.parseToJsonElement(
                    """
                    {
                      "days": [$daysJson],
                      "clock": [
                        {"hour":9,"agentId":"claude-code","input":82000,"output":24000,"cacheRead":210000,"requests":18,"turns":6,"cost":2.4},
                        {"hour":11,"agentId":"claude-code","input":124000,"output":36000,"cacheRead":310000,"requests":24,"turns":8,"cost":3.8},
                        {"hour":14,"agentId":"codex","input":96000,"output":28000,"cacheRead":180000,"requests":20,"turns":7,"cost":2.9},
                        {"hour":16,"agentId":"claude-code","input":142000,"output":41000,"cacheRead":390000,"requests":31,"turns":11,"cost":4.6},
                        {"hour":21,"agentId":"claude-code","input":68000,"output":19000,"cacheRead":160000,"requests":15,"turns":5,"cost":1.9}
                      ],
                      "models": [
                        {"agentId":"claude-code","model":"claude-sonnet-4-6","input":320000,"output":112000,"reasoning":24000,"cacheRead":740000,"cacheWrite":146600,"requests":98,"turns":29,"cost":12.6,"cacheSaved":7.1},
                        {"agentId":"codex","model":"gpt-5.3-codex","input":180000,"output":64000,"reasoning":32000,"cacheRead":190000,"cacheWrite":34000,"requests":48,"turns":13,"cost":5.85,"cacheSaved":2.72}
                      ],
                      "projects": [
                        {"path":"$projectPath","agentId":"claude-code","input":500000,"output":176000,"reasoning":56000,"cacheRead":930000,"cacheWrite":180600,"requests":146,"turns":42,"cost":18.45,"cacheSaved":9.82}
                      ],
                      "sources": { "claude-code": "kettu", "codex": "log" },
                      "first": ${nowMs - 86_400_000.0 * 30},
                      "agents": ["claude-code", "codex"],
                      "pricesAsOf": "2026-11-24"
                    }
                    """.trimIndent(),
                )
            }
            channel.respondJson(
                "host.load.watch",
                """
                {
                  "load": {
                    "at": $nowMs,
                    "cpu": { "percent": 24.5, "cores": 12.0 },
                    "memory": { "used": 17179869184.0, "total": 68719476736.0, "state": "plenty" },
                    "disk": { "name": "Macintosh HD", "free": 250000000000.0, "total": 1000000000000.0 },
                    "network": { "receivePerSecond": 412000.0, "sendPerSecond": 86400.0 },
                    "battery": { "percent": 86.0, "charging": false, "onBattery": true, "minutesLeft": 310.0 }
                  }
                }
                """.trimIndent(),
            )
            channel.respondOk("host.load.unwatch")
            channel.handle("sessions.prompt") { params ->
                val sid = params.str("sessionId") ?: sessionId
                channel.tryEmitEvent(
                    "session.patches",
                    buildJsonObject {
                        put("sessionId", sid)
                        put("seq", 3)
                        put("patches", JsonArray(emptyList()))
                    },
                )
                JsonNull
            }
            return channel
        }
    }
}
