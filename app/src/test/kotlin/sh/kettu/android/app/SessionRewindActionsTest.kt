package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.str
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.ContentRef
import sh.kettu.kit.model.RewoundView
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.remote.KnownHost

/** Unit tests for Edit from here (`sessions.rewind`) and Put back (`sessions.putBack`) on [SessionModel]. */
class SessionRewindActionsTest {

    private class RecordingChannel(
        private val handler: suspend (method: String, params: JsonObject) -> JsonElement? = { _, _ -> null },
    ) : HostChannel {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        val eventFlow = MutableSharedFlow<HostEvent>(extraBufferCapacity = 32)
        override val events: Flow<HostEvent> = eventFlow

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            calls += method to params
            return handler(method, params)
        }

        override suspend fun request(
            method: String,
            params: JsonObject,
            binaryUploads: Map<String, ByteArray>,
        ): JsonElement? = request(method, params)
    }

    private fun knownHost() = KnownHost(
        name = "Work Mac",
        publicKey = ByteArray(32) { (it + 7).toByte() },
        platform = "darwin",
        version = "0.1.37",
    )

    private fun initialSnapshotJson(): JsonObject = buildJsonObject {
        put(
            "session",
            buildJsonObject {
                put("id", "sess-1")
                put("agentId", "pi")
                put("projectPath", "/repo")
                put("status", "ready")
                put("origin", "user")
            },
        )
        put(
            "entries",
            JsonArray(
                listOf(
                    buildJsonObject {
                        put("id", "u-1")
                        put("kind", "user")
                        put("content", KettuJson.encodeToJsonElement(listOf<UserContent>(UserContent.Text("first prompt"))))
                    },
                    buildJsonObject {
                        put("id", "a-1")
                        put("kind", "agent")
                        put("markdown", "first reply")
                        put("streaming", false)
                    },
                ),
            ),
        )
        put("seq", 1)
    }

    @Test
    fun `editFromMessage sends current draft, prepends rewound content, and putBackRewound restores saved draft`() {
        val prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
        val returnedAttachment = Attachment(id = "att-rewound", type = "image", name = "before.png")
        val existingAttachment = Attachment(id = "att-draft", type = "file", name = "notes.md")
        lateinit var channel: RecordingChannel
        channel = RecordingChannel { method, _ ->
            when (method) {
                "host.info" -> buildJsonObject { put("name", "Work Mac") }
                "sessions.list", "projects.list", "agents.list", "agents.options", "tasks.list",
                "artifacts.list", "workflows.list",
                -> JsonArray(emptyList())
                "sessions.open", "sessions.snapshot" -> initialSnapshotJson()
                "sessions.watch", "sessions.unwatch", "sessions.show" -> JsonNull
                "sessions.rewind" -> {
                    channel.eventFlow.tryEmit(
                        HostEvent(
                            name = "session.patches",
                            payload = buildJsonObject {
                                put(
                                    "batch",
                                    buildJsonObject {
                                        put("sessionId", "sess-1")
                                        put("seq", 2)
                                        put(
                                            "patches",
                                            JsonArray(
                                                listOf(
                                                    buildJsonObject {
                                                        put("op", "thread.truncate")
                                                        put("id", "u-1")
                                                    },
                                                    buildJsonObject {
                                                        put("op", "session.update")
                                                        put(
                                                            "changes",
                                                            buildJsonObject {
                                                                put("rewound", buildJsonObject { put("turns", 1) })
                                                            },
                                                        )
                                                    },
                                                ),
                                            ),
                                        )
                                    },
                                )
                            },
                        ),
                    )
                    buildJsonObject {
                        put(
                            "content",
                            KettuJson.encodeToJsonElement(
                                listOf(
                                    UserContent.Text("first prompt"),
                                    UserContent.Ref(ContentRef.AttachmentRef(returnedAttachment)),
                                    UserContent.Ref(ContentRef.Link(uri = "src/Main.kt", name = "Main.kt")),
                                ),
                            ),
                        )
                    }
                }
                "sessions.putBack" -> {
                    channel.eventFlow.tryEmit(
                        HostEvent(
                            name = "session.patches",
                            payload = buildJsonObject {
                                put(
                                    "batch",
                                    buildJsonObject {
                                        put("sessionId", "sess-1")
                                        put("seq", 3)
                                        put(
                                            "patches",
                                            JsonArray(
                                                listOf(
                                                    buildJsonObject {
                                                        put("op", "entry.add")
                                                        put(
                                                            "entry",
                                                            buildJsonObject {
                                                                put("id", "u-1")
                                                                put("kind", "user")
                                                                put(
                                                                    "content",
                                                                    KettuJson.encodeToJsonElement(
                                                                        listOf<UserContent>(UserContent.Text("first prompt")),
                                                                    ),
                                                                )
                                                            },
                                                        )
                                                    },
                                                    buildJsonObject {
                                                        put("op", "session.update")
                                                        put("changes", buildJsonObject { put("rewound", JsonNull) })
                                                    },
                                                ),
                                            ),
                                        )
                                    },
                                )
                            },
                        ),
                    )
                    buildJsonObject {
                        put(
                            "draft",
                            KettuJson.encodeToJsonElement(
                                listOf(
                                    UserContent.Text("draft in box"),
                                    UserContent.Ref(ContentRef.AttachmentRef(existingAttachment)),
                                    UserContent.Ref(ContentRef.Link(uri = "README.md", name = "README.md")),
                                ),
                            ),
                        )
                    }
                }
                else -> JsonNull
            }
        }
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-1")
            session.open()
            session.updateDraft("draft in box")
            session.addSharedFile("README.md")
            session.addPaste("long paste")
            session.addAnnotation("quoted", "note")
            channel.calls.clear()

            session.editFromMessage("u-1")

            val rewindCall = channel.calls.single { it.first == "sessions.rewind" }
            assertEquals("sess-1", rewindCall.second.str("sessionId"))
            assertEquals("u-1", rewindCall.second.str("entryId"))
            val sentDraft = rewindCall.second["draft"]!!.jsonArray
            assertTrue(sentDraft[0].jsonObject.str("text")!!.contains("draft in box"))

            val afterRewind = session.state.value
            assertFalse(afterRewind.rewinding)
            assertEquals("first prompt\n\ndraft in box", afterRewind.draft)
            assertEquals(listOf(returnedAttachment), afterRewind.attachments)
            assertEquals(listOf("src/Main.kt", "README.md"), afterRewind.pendingFiles)
            assertTrue(afterRewind.entries.isEmpty())
            assertEquals(RewoundView(turns = 1), afterRewind.rewound)

            session.putBackRewound()

            val afterPutBack = session.state.value
            assertFalse(afterPutBack.puttingBack)
            assertNull(afterPutBack.rewound)
            assertEquals(1, afterPutBack.entries.size)
            assertEquals("draft in box", afterPutBack.draft)
            assertTrue(afterPutBack.pasted.isEmpty())
            assertTrue(afterPutBack.annotations.isEmpty())
            assertEquals(listOf(existingAttachment), afterPutBack.attachments)
            assertEquals(listOf("README.md"), afterPutBack.pendingFiles)
        } finally {
            KettuStrings.currentLocale = prevLocale
            host.stop()
        }
    }

    @Test
    fun `editFromMessage and putBackRewound guard concurrent calls and surface localized errors on failure`() {
        val prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "zh-CN"
        val rewindGate = CompletableDeferred<Unit>()
        val channel = RecordingChannel { method, _ ->
            when (method) {
                "sessions.rewind" -> {
                    rewindGate.await()
                    error("host refused")
                }
                "sessions.putBack" -> error("nothing rewound")
                else -> JsonNull
            }
        }
        val host = HostModel(
            knownHost = knownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val session = host.sessionModel("sess-1")
            session.updateDraft("keep this")
            channel.calls.clear()

            session.editFromMessage("u-1")
            // Concurrent duplicate rewind call must be ignored while the first RPC is in flight.
            session.editFromMessage("u-2")
            assertTrue(session.state.value.rewinding)
            assertEquals(1, channel.calls.count { it.first == "sessions.rewind" })

            rewindGate.complete(Unit)
            assertFalse(session.state.value.rewinding)
            assertEquals("keep this", session.state.value.draft)
            assertEquals("没能从这里重新编辑：host refused", host.state.value.actionError)

            host.clearActionError()
            session.putBackRewound()
            assertFalse(session.state.value.puttingBack)
            assertEquals("keep this", session.state.value.draft)
            assertEquals("没能放回原处：nothing rewound", host.state.value.actionError)
        } finally {
            KettuStrings.currentLocale = prevLocale
            host.stop()
        }
    }
}
