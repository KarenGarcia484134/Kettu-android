package sh.kettu.kit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.remote.NoiseChannel
import sh.kettu.kit.remote.RawDeflate
import java.io.File

class LongSessionSyncTest {

    private fun obj(raw: String): JsonObject = KettuJson.parseToJsonElement(raw).jsonObject

    @Test
    fun `decodes long session snapshot and session update patch with 64-bit token totals`() {
        val snapshotJson = obj(
            """
            {
              "session": {
                "id": "long-1",
                "agentId": "claude-code",
                "projectPath": "/work/repo",
                "status": "ready",
                "title": "Long desktop session",
                "config": [],
                "commands": [],
                "usage": {
                  "used": 185000,
                  "size": 200000,
                  "tokens": {
                    "total": 3845123987,
                    "input": 2400000000,
                    "output": 45123987,
                    "thought": 12000000,
                    "cacheRead": 2950000000,
                    "cacheWrite": 195000000
                  }
                },
                "turnStartUsed": 184200.5,
                "speed": {
                  "last": { "tokens": 1240, "ms": 18000 },
                  "recent": [{ "rate": 68.8 }],
                  "turn": { "tokens": 9200, "ms": 120000, "requests": 14 },
                  "session": { "tokens": 2500000000, "ms": 42000000, "requests": 620 }
                },
                "createdAt": 1000,
                "updatedAt": 900000,
                "origin": "user",
                "queue": [],
                "queuePaused": false
              },
              "entries": [
                { "id": "u-499", "kind": "user", "content": [{ "kind": "text", "text": "Latest prompt" }], "at": 899000 },
                { "id": "a-500", "kind": "agent", "markdown": "Latest reply", "streaming": false },
                { "id": "te-500", "kind": "turn_end", "stopReason": "end_turn", "durationMs": 4200, "used": 185000.0 }
              ],
              "seq": 1420,
              "older": 498
            }
            """.trimIndent(),
        )

        val snapshot = ModelJson.decodeFromJsonElement(SessionSnapshot.serializer(), snapshotJson)
        val thread = ThreadState.fromSnapshot(snapshot)

        assertEquals(1420, thread.seq)
        assertEquals(498, thread.older)
        assertEquals(3, thread.entries.size)
        assertEquals(Int.MAX_VALUE, thread.session.usage?.tokens?.total)
        assertEquals(Int.MAX_VALUE, thread.session.usage?.tokens?.input)
        assertEquals(Int.MAX_VALUE, thread.session.usage?.tokens?.cacheRead)
        assertEquals(45_123_987, thread.session.usage?.tokens?.output)
        assertEquals(Int.MAX_VALUE, thread.session.speed?.session?.tokens)
        assertEquals(184_201, thread.session.turnStartUsed)
        assertEquals(185_000, (thread.entries[2] as ThreadEntry.TurnEnd).entry.used)
        assertNotNull(resolvePromptCacheHit(thread.session))

        // Live session.update patches pushing totals further above Int.MAX_VALUE must also succeed.
        thread.applyPatch(
            PatchBatch(
                sessionId = "long-1",
                seq = 1421,
                patches = listOf(
                    Patch.SessionUpdate(
                        obj(
                            """
                            {
                              "usage": {
                                "used": 190000,
                                "size": 200000,
                                "tokens": {
                                  "total": 4500000000,
                                  "input": 2600000000,
                                  "output": 50000000,
                                  "cacheRead": 3400000000
                                }
                              }
                            }
                            """.trimIndent(),
                        ),
                    ),
                    Patch.EntryAdd(
                        obj("""{ "id": "a-501", "kind": "agent", "markdown": "Follow-up reply", "streaming": false }"""),
                    ),
                ),
            ),
            partial = thread.older != null,
        )

        assertEquals(1421, thread.seq)
        assertEquals(4, thread.entries.size)
        assertEquals("a-501", thread.entries.last().id)
        assertEquals(190_000, thread.session.usage?.used)
        assertEquals(Int.MAX_VALUE, thread.session.usage?.tokens?.total)
    }

    @Test
    fun `degrades malformed optional SessionView fields instead of failing snapshot decode`() {
        val snapshot = SessionSnapshot(
            session = obj(
                """
                {
                  "id": "long-evolved",
                  "agentId": "codex",
                  "status": "running",
                  "config": [
                    { "id": "model", "name": "Model", "category": "model", "type": "select", "value": "gpt-5", "options": [] },
                    { "broken": true }
                  ],
                  "queue": [
                    { "id": "q-1", "content": [{ "kind": "text", "text": "next" }], "queuedAt": 1000 },
                    { "notAValidQueueItem": 42 }
                  ],
                  "speed": { "unexpectedShape": "v2" },
                  "sideChat": "invalid-object",
                  "routine": { "missingFields": true },
                  "lastRequest": { "at": "not-a-number" },
                  "cacheDrop": { "at": 100 }
                }
                """.trimIndent(),
            ),
            entries = listOf(
                obj("""{ "id": "u-1", "kind": "user", "content": [{ "kind": "text", "text": "still visible" }] }"""),
            ),
            seq = 12,
        )

        val thread = ThreadState.fromSnapshot(snapshot)

        assertEquals("long-evolved", thread.session.id)
        assertEquals("", thread.session.projectPath)
        assertEquals(SessionStatus.RUNNING, thread.session.status)
        assertEquals(1, thread.session.config.size)
        assertEquals("model", thread.session.config.single().id)
        assertEquals(1, thread.session.queue.size)
        assertEquals("q-1", thread.session.queue.single().id)
        assertNull(thread.session.speed)
        assertNull(thread.session.sideChat)
        assertNull(thread.session.routine)
        assertNull(thread.session.lastRequest)
        assertNull(thread.session.cacheDrop)
        assertEquals(listOf("u-1"), thread.entries.map { it.id })
    }

    @Test
    fun `merges paged older entries without duplicates and ignores partial updates for unloaded entries`() {
        val sessionObj = obj(
            """{ "id": "paged-1", "agentId": "claude-code", "projectPath": "/work/repo", "status": "running" }""",
        )
        val latestEntries = (240 until 500).map { i ->
            obj("""{ "id": "e-$i", "kind": "agent", "markdown": "msg $i", "streaming": ${i == 499} }""")
        }
        val headerPlan = obj(
            """{ "id": "p-10", "kind": "plan", "entries": [{ "content": "Ship fix", "status": "in_progress" }] }""",
        )
        val thread = ThreadState.fromSnapshot(
            SessionSnapshot(
                session = sessionObj,
                entries = latestEntries,
                seq = 500,
                older = 240,
                plan = headerPlan,
            ),
        )

        assertEquals(260, thread.entries.size)
        assertEquals(240, thread.older)
        assertEquals("p-10", thread.planEntry?.id)

        // With partial = true, updates targeting unloaded older entries are skipped without error,
        // while updates to loaded entries still apply cleanly.
        thread.applyPatch(
            PatchBatch(
                sessionId = "paged-1",
                seq = 501,
                patches = listOf(
                    Patch.EntryUpdate("e-10", obj("""{ "markdown": "old edit" }""")),
                    Patch.EntryAppendText("e-499", " + tail"),
                    Patch.EntryAdd(obj("""{ "id": "e-500", "kind": "agent", "markdown": "brand new", "streaming": false }""")),
                ),
            ),
            partial = thread.older != null,
        )

        assertEquals(501, thread.seq)
        assertEquals("msg 499 + tail", (thread.entries[259] as ThreadEntry.Agent).entry.markdown)
        assertEquals("e-500", thread.entries.last().id)

        // Prepend an older page that overlaps e-240 to confirm deduplication and order preservation.
        thread.applyPage(
            OlderPage(
                entries = listOf(
                    obj("""{ "id": "e-238", "kind": "agent", "markdown": "msg 238", "streaming": false }"""),
                    obj("""{ "id": "e-239", "kind": "agent", "markdown": "msg 239", "streaming": false }"""),
                    obj("""{ "id": "e-240", "kind": "agent", "markdown": "duplicate 240", "streaming": false }"""),
                ),
                older = 180,
            ),
        )

        assertEquals(180, thread.older)
        assertEquals(263, thread.entries.size)
        assertEquals(listOf("e-238", "e-239", "e-240"), thread.entries.take(3).map { it.id })
        assertEquals("msg 240", (thread.entries[2] as ThreadEntry.Agent).entry.markdown)
    }

    @Test
    fun `DeviceCache evicts stale disk file when newest thread entry exceeds bytesPerThread`(@TempDir dir: File) {
        val cache = DeviceCache(folder = dir, limits = DeviceCache.Limits(bytesPerThread = 2_048), delayMillis = 50L)
        val sessionObj = obj(
            """{ "id": "huge-sess", "agentId": "claude-code", "projectPath": "/work/repo", "status": "ready" }""",
        )
        try {
            val smallThread = ThreadState.fromSnapshot(
                SessionSnapshot(
                    session = sessionObj,
                    entries = listOf(
                        obj("""{ "id": "old-small", "kind": "agent", "markdown": "stale message", "streaming": false }"""),
                    ),
                    seq = 1,
                ),
            )
            cache.save(smallThread, hostId = "h-1", savedAtMillis = 1_000L)
            cache.flushNow()
            assertEquals("old-small", cache.thread("huge-sess", "h-1")?.entries?.single()?.get("id")?.let { (it as JsonPrimitive).content })

            // Now save a newer snapshot whose latest entry alone exceeds bytesPerThread.
            val oversizedMarkdown = "x".repeat(4_096)
            val hugeThread = ThreadState.fromSnapshot(
                SessionSnapshot(
                    session = sessionObj,
                    entries = listOf(
                        obj("""{ "id": "old-small", "kind": "agent", "markdown": "stale message", "streaming": false }"""),
                        buildJsonObject {
                            put("id", "new-huge")
                            put("kind", "agent")
                            put("markdown", oversizedMarkdown)
                            put("streaming", false)
                        },
                    ),
                    seq = 2,
                ),
            )
            cache.save(hugeThread, hostId = "h-1", savedAtMillis = 2_000L)

            // In-memory read must not fall back to the stale pre-oversize disk cache.
            assertNull(cache.thread("huge-sess", "h-1"))

            // Flushing must remove the stale disk file so reopening after restart also avoids stale data.
            cache.flushNow()
            val reopened = DeviceCache(folder = dir, limits = DeviceCache.Limits(bytesPerThread = 2_048), delayMillis = 50L)
            try {
                assertNull(reopened.thread("huge-sess", "h-1"))
            } finally {
                reopened.close()
            }
        } finally {
            cache.close()
        }
    }

    @Test
    fun `RawDeflate inflates multi-MiB JSON payloads and rejects truncated or trailing bytes`() {
        val entries = (0 until 350).map { idx ->
            buildJsonObject {
                put("id", "entry-$idx")
                put("kind", "agent")
                put("markdown", "Turn $idx payload: " + "abcdefghij0123456789".repeat(200))
                put("streaming", false)
            }
        }
        val largeJson = buildJsonObject {
            put("entries", JsonArray(entries))
            put("seq", 900)
        }.toString().toByteArray(Charsets.UTF_8)
        assertTrue(largeJson.size > 1_200_000, "Expected test payload > 1.2 MiB, got ${largeJson.size}")

        val deflated = RawDeflate.deflate(largeJson)
        val inflated = RawDeflate.inflate(deflated, NoiseChannel.MAX_MESSAGE)
        assertEquals(largeJson.size, inflated.size)
        assertTrue(largeJson.contentEquals(inflated))

        // Exact limit succeeds; limit - 1 fails with TOO_LONG.
        val exact = RawDeflate.inflate(deflated, largeJson.size)
        assertEquals(largeJson.size, exact.size)
        val tooLong = assertThrows(NoiseChannel.Failure::class.java) {
            RawDeflate.inflate(deflated, largeJson.size - 1)
        }
        assertEquals(NoiseChannel.Failure.Reason.TOO_LONG, tooLong.reason)

        // Truncated raw deflate fails with MALFORMED_DEFLATE.
        val truncated = deflated.copyOf(deflated.size / 2)
        val truncFailure = assertThrows(NoiseChannel.Failure::class.java) {
            RawDeflate.inflate(truncated, NoiseChannel.MAX_MESSAGE)
        }
        assertEquals(NoiseChannel.Failure.Reason.MALFORMED_DEFLATE, truncFailure.reason)

        // Trailing garbage byte after a valid raw deflate stream fails with MALFORMED_DEFLATE.
        val withTrailing = deflated + byteArrayOf(0x42)
        val trailingFailure = assertThrows(NoiseChannel.Failure::class.java) {
            RawDeflate.inflate(withTrailing, NoiseChannel.MAX_MESSAGE)
        }
        assertEquals(NoiseChannel.Failure.Reason.MALFORMED_DEFLATE, trailingFailure.reason)
        assertFalse(withTrailing.contentEquals(deflated))
    }
}
