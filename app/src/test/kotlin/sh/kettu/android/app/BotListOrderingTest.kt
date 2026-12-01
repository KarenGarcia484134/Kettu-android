package sh.kettu.android.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.bots.buildOrderedScopedBots
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.PreparedInfo
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.KnownHost

/**
 * Verifies deterministic Bot pinning, last-conversation sorting, missing-timestamp fallbacks,
 * multi-host Bot key isolation, Home visible slicing, and preference persistence round-trips.
 */
class BotListOrderingTest {

    private class InMemoryBotPreferencesBackend : BotPreferencesBackend {
        var pinned: Set<String> = emptySet()
        var sortModeRaw: String? = null
        var writePinnedCount: Int = 0

        override fun readPinnedBots(): Set<String> = pinned.toSet()

        override fun writePinnedBots(keys: Set<String>) {
            writePinnedCount++
            pinned = keys.toSet()
        }

        override fun readSortMode(): String? = sortModeRaw

        override fun writeSortMode(rawValue: String) {
            sortModeRaw = rawValue
        }
    }

    private fun bot(
        id: String,
        name: String = id,
        mainSessionId: String? = null,
        lastActivityAt: Double? = null,
        updatedAt: Double = 0.0,
        createdAt: Double = 0.0,
        status: BotStatus = BotStatus.IDLE,
        activeCount: Int = 0,
        needsYouCount: Int = 0,
        paused: Boolean = false,
    ): BotView = BotView(
        id = id,
        name = name,
        handle = id.lowercase(),
        mainSessionId = mainSessionId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        status = status,
        activeCount = activeCount,
        needsYouCount = needsYouCount,
        paused = paused,
        lastActivityAt = lastActivityAt,
    )

    private fun session(
        id: String,
        origin: SessionOrigin,
        botId: String,
        role: BotSessionRef.Role = BotSessionRef.Role.MAIN,
        updatedAt: Double = 0.0,
        createdAt: Double = 0.0,
        prepared: PreparedInfo? = null,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = "",
        status = SessionStatus.READY,
        origin = origin,
        bot = BotSessionRef(botId = botId, role = role),
        prepared = prepared,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun request(
        id: String,
        botId: String,
        updatedAt: Double = 0.0,
        createdAt: Double = 0.0,
        startedAt: Double? = null,
        endedAt: Double? = null,
    ): BotRequest = BotRequest(
        id = id,
        botId = botId,
        title = "Request $id",
        status = BotRequestStatus.Delivered,
        createdAt = createdAt,
        updatedAt = updatedAt,
        startedAt = startedAt,
        endedAt = endedAt,
    )

    private fun entry(
        hostId: String,
        botView: BotView,
        lastConversationAt: Double? = botView.lastActivityAt,
    ): BotSortEntry<String> = BotSortEntry(
        hostId = hostId,
        bot = botView,
        lastConversationAt = lastConversationAt,
        payload = botPinKey(hostId, botView.id),
    )

    @Test
    fun `pinned bots stay ahead of unpinned regardless of timestamp or status in both sort modes`() {
        val pinnedOldPaused = bot(
            id = "bot-old-pinned",
            name = "Old Pinned",
            lastActivityAt = 1_000.0,
            paused = true,
            status = BotStatus.PAUSED,
        )
        val pinnedNoActivity = bot(
            id = "bot-fresh-pinned",
            name = "Fresh Pinned",
            lastActivityAt = null,
            updatedAt = 500.0,
        )
        val unpinnedNeedsYou = bot(
            id = "bot-urgent",
            name = "Urgent Bot",
            lastActivityAt = 9_000.0,
            needsYouCount = 3,
            status = BotStatus.NEEDS_YOU,
        )
        val unpinnedRunning = bot(
            id = "bot-running",
            name = "Running Bot",
            lastActivityAt = 8_000.0,
            activeCount = 2,
            status = BotStatus.RUNNING,
        )

        val entries = listOf(
            entry("h1", unpinnedNeedsYou),
            entry("h1", pinnedNoActivity, lastConversationAt = null),
            entry("h1", unpinnedRunning),
            entry("h1", pinnedOldPaused),
        )
        val pinnedKeys = setOf(botPinKey("h1", "bot-old-pinned"), botPinKey("h1", "bot-fresh-pinned"))

        val byConversation = orderBots(entries, pinnedKeys, BotSortMode.LastConversation).map { it.bot.id }
        assertEquals(
            listOf("bot-old-pinned", "bot-fresh-pinned", "bot-urgent", "bot-running"),
            byConversation,
        )

        val byStatus = orderBots(entries, pinnedKeys, BotSortMode.StatusPriority).map { it.bot.id }
        assertEquals(
            listOf("bot-fresh-pinned", "bot-old-pinned", "bot-urgent", "bot-running"),
            byStatus,
        )
    }

    @Test
    fun `pinned bots sort among themselves by last conversation time descending`() {
        val entries = listOf(
            entry("h1", bot("p-older", lastActivityAt = 2_000.0)),
            entry("h1", bot("u-newest", lastActivityAt = 9_999.0)),
            entry("h1", bot("p-newer", lastActivityAt = 5_000.0)),
            entry("h1", bot("u-older", lastActivityAt = 3_000.0)),
        )
        val pinned = setOf(botPinKey("h1", "p-older"), botPinKey("h1", "p-newer"))

        val ordered = orderBots(entries, pinned, BotSortMode.LastConversation).map { it.bot.id }
        assertEquals(listOf("p-newer", "p-older", "u-newest", "u-older"), ordered)
    }

    @Test
    fun `resolves and sorts by latest conversation timestamp across main session, work session, requests, and bot view`() {
        val botMainOnly = bot(id = "bot-main", name = "Main Chat", mainSessionId = "s-main-1", lastActivityAt = null)
        val botReqNewer = bot(id = "bot-req", name = "Request Ledger", lastActivityAt = 4_000.0)
        val botViewOnly = bot(id = "bot-view", name = "View Activity", lastActivityAt = 7_000.0)
        val botWorkOnly = bot(id = "bot-work", name = "Work Session", lastActivityAt = null)
        val botPreparedIgnored = bot(id = "bot-prep", name = "Prepared Only", mainSessionId = "s-prep", lastActivityAt = Double.NaN)

        val sessions = listOf(
            session("s-main-1", SessionOrigin.BOT_MAIN, "bot-main", updatedAt = 9_500.0),
            session("s-work-1", SessionOrigin.BOT_WORK, "bot-work", role = BotSessionRef.Role.WORK, updatedAt = 6_200.0),
            session(
                id = "s-prep",
                origin = SessionOrigin.BOT_MAIN,
                botId = "bot-prep",
                updatedAt = 99_999.0,
                prepared = PreparedInfo(openedAt = 99_999.0),
            ),
        )
        val requests = listOf(
            request("r-1", "bot-req", updatedAt = 8_100.0),
            request("r-2", "bot-main", updatedAt = 3_000.0),
        )

        val allBots = listOf(botWorkOnly, botViewOnly, botPreparedIgnored, botReqNewer, botMainOnly)
        val entries = allBots.map { b ->
            BotSortEntry(
                hostId = "host-1",
                bot = b,
                lastConversationAt = resolveBotLastConversationAt(b, sessions, requests),
                payload = b.id,
            )
        }

        val resolvedById = entries.associate { it.bot.id to it.lastConversationAt }
        assertEquals(9_500.0, resolvedById["bot-main"])
        assertEquals(8_100.0, resolvedById["bot-req"])
        assertEquals(7_000.0, resolvedById["bot-view"])
        assertEquals(6_200.0, resolvedById["bot-work"])
        assertNull(resolvedById["bot-prep"])

        val ordered = orderBots(entries, emptySet(), BotSortMode.LastConversation).map { it.bot.id }
        assertEquals(listOf("bot-main", "bot-req", "bot-view", "bot-work", "bot-prep"), ordered)
    }

    @Test
    fun `missing and equal timestamps fall back deterministically regardless of input order`() {
        val withActivity = bot(id = "b-active", name = "Zebra", lastActivityAt = 1_000.0, updatedAt = 100.0)
        val missingNewerUpdated = bot(id = "b-upd-new", name = "Gamma", lastActivityAt = null, updatedAt = 9_000.0, createdAt = 500.0)
        val missingOlderUpdated = bot(id = "b-upd-old", name = "Alpha", lastActivityAt = null, updatedAt = 2_000.0, createdAt = 1_500.0)
        val missingSameTimesB = bot(id = "b-same-2", name = "beta", lastActivityAt = null, updatedAt = 2_000.0, createdAt = 1_500.0)
        val missingSameNameTieA = bot(id = "b-id-a", name = "Delta", lastActivityAt = null, updatedAt = 0.0, createdAt = 0.0)
        val missingSameNameTieB = bot(id = "b-id-b", name = "delta", lastActivityAt = null, updatedAt = 0.0, createdAt = 0.0)

        val entries = listOf(
            entry("h1", missingSameNameTieB, lastConversationAt = null),
            entry("h1", missingSameTimesB, lastConversationAt = null),
            entry("h1", missingOlderUpdated, lastConversationAt = null),
            entry("h1", missingNewerUpdated, lastConversationAt = null),
            entry("h1", withActivity, lastConversationAt = 1_000.0),
            entry("h1", missingSameNameTieA, lastConversationAt = null),
        )

        val expected = listOf(
            "b-active",
            "b-upd-new",
            "b-upd-old",
            "b-same-2",
            "b-id-a",
            "b-id-b",
        )
        assertEquals(expected, orderBots(entries, emptySet(), BotSortMode.LastConversation).map { it.bot.id })
        assertEquals(expected, orderBots(entries.reversed(), emptySet(), BotSortMode.LastConversation).map { it.bot.id })
    }

    @Test
    fun `multi-host bots with identical bot IDs pin, sort, and prune independently`() {
        val hostABot = bot(id = "shared-bot", name = "Deploy Bot", lastActivityAt = 1_000.0)
        val hostBBot = bot(id = "shared-bot", name = "Deploy Bot", lastActivityAt = 5_000.0)
        val hostBOther = bot(id = "other-bot", name = "Review Bot", lastActivityAt = 4_000.0)

        val entries = listOf(
            entry("host-b", hostBBot),
            entry("host-a", hostABot),
            entry("host-b", hostBOther),
        )

        // Pin only host-a's copy of shared-bot; host-b's copy stays unpinned.
        val pinned = setPinnedBotKey(emptySet(), hostId = "host-a", botId = "shared-bot", pinned = true)
        assertTrue(isBotPinned(pinned, "host-a", "shared-bot"))
        assertFalse(isBotPinned(pinned, "host-b", "shared-bot"))

        val ordered = orderBots(entries, pinned, BotSortMode.LastConversation).map { it.pinKey }
        assertEquals(
            listOf("host-a/shared-bot", "host-b/shared-bot", "host-b/other-bot"),
            ordered,
        )

        // Removing host-a prunes only host-a pins while preserving host-b pins.
        val bothPinned = setPinnedBotKey(pinned, hostId = "host-b", botId = "other-bot", pinned = true)
        val afterPrune = prunePinnedBotsForHost(bothPinned, hostId = "host-a")
        assertEquals(setOf("host-b/other-bot"), afterPrune)
    }

    @Test
    fun `pin toggle and sort preference persist across store reloads`() {
        val backend = InMemoryBotPreferencesBackend()
        val store = BotPreferencesStore(backend)

        assertTrue(store.pinnedBots().isEmpty())
        assertEquals(BotSortMode.LastConversation, store.sortMode())

        // Toggle pin on and verify a freshly constructed store sees it persisted.
        val afterPin = store.togglePin("host-1", "bot-alpha")
        assertEquals(setOf("host-1/bot-alpha"), afterPin)
        assertTrue(BotPreferencesStore(backend).isPinned("host-1", "bot-alpha"))

        // Idempotent explicit setPinned does not issue redundant writes.
        val writesBefore = backend.writePinnedCount
        store.setPinned("host-1", "bot-alpha", pinned = true)
        assertEquals(writesBefore, backend.writePinnedCount)

        // Toggle pin off and verify persistence across reload.
        val afterUnpin = store.togglePin("host-1", "bot-alpha")
        assertTrue(afterUnpin.isEmpty())
        assertFalse(BotPreferencesStore(backend).isPinned("host-1", "bot-alpha"))

        // Persist sort mode and verify fallback for unknown stored values.
        store.setSortMode(BotSortMode.StatusPriority)
        assertEquals(BotSortMode.StatusPriority, BotPreferencesStore(backend).sortMode())

        backend.sortModeRaw = "legacy_unknown_mode"
        assertEquals(BotSortMode.LastConversation, BotPreferencesStore(backend).sortMode())

        // Host removal cleans up persisted pins for that host only.
        store.setPinned("host-1", "bot-a", true)
        store.setPinned("host-2", "bot-b", true)
        store.removeHost("host-1")
        assertEquals(setOf("host-2/bot-b"), BotPreferencesStore(backend).pinnedBots())
    }

    @Test
    fun `selectHomeVisibleBots keeps default cap up to 3 and expands when more bots are pinned`() {
        val items = listOf("b1", "b2", "b3", "b4", "b5")

        val twoPinned = setOf("b1", "b2")
        assertEquals(
            listOf("b1", "b2", "b3"),
            selectHomeVisibleBots(items, isPinned = { it in twoPinned }, defaultLimit = 3),
        )

        val fourPinned = setOf("b1", "b2", "b3", "b4")
        assertEquals(
            listOf("b1", "b2", "b3", "b4"),
            selectHomeVisibleBots(items, isPinned = { it in fourPinned }, defaultLimit = 3),
        )
    }

    @Test
    fun `buildOrderedScopedBots integrates multi-host states, main session timestamps, and pinned overrides`() = runBlocking {
        val hostA = HostModel(
            knownHost = KnownHost(
                name = "Mac A",
                publicKey = ByteArray(32) { (it + 11).toByte() },
                platform = "darwin",
            ),
            channel = FixtureChannel()
                .respond(
                    "sessions.list",
                    KettuJson.encodeToJsonElement(
                        listOf(
                            session("main-a", SessionOrigin.BOT_MAIN, "bot-1", updatedAt = 9_000.0),
                        ),
                    ),
                )
                .respond("projects.list", KettuJson.encodeToJsonElement(emptyList<Project>()))
                .respond("agents.list", KettuJson.encodeToJsonElement(emptyList<AgentStatus>()))
                .respond("agents.options", KettuJson.encodeToJsonElement(emptyList<AgentOptions>()))
                .respond("tasks.list", KettuJson.encodeToJsonElement(emptyList<TaskSummary>()))
                .respond(
                    "bots.list",
                    buildJsonObject {
                        put("bots", KettuJson.encodeToJsonElement(listOf(bot("bot-1", name = "Alpha", mainSessionId = "main-a"))))
                        put("requests", KettuJson.encodeToJsonElement(emptyList<BotRequest>()))
                        put("channels", KettuJson.encodeToJsonElement(emptyList<sh.kettu.kit.model.BotChannelView>()))
                    },
                ),
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val hostB = HostModel(
            knownHost = KnownHost(
                name = "Linux B",
                publicKey = ByteArray(32) { (it + 22).toByte() },
                platform = "linux",
            ),
            channel = FixtureChannel()
                .respond("sessions.list", KettuJson.encodeToJsonElement(emptyList<SessionSummary>()))
                .respond("projects.list", KettuJson.encodeToJsonElement(emptyList<Project>()))
                .respond("agents.list", KettuJson.encodeToJsonElement(emptyList<AgentStatus>()))
                .respond("agents.options", KettuJson.encodeToJsonElement(emptyList<AgentOptions>()))
                .respond("tasks.list", KettuJson.encodeToJsonElement(emptyList<TaskSummary>()))
                .respond(
                    "bots.list",
                    buildJsonObject {
                        put("bots", KettuJson.encodeToJsonElement(listOf(bot("bot-1", name = "Beta", lastActivityAt = 2_000.0))))
                        put("requests", KettuJson.encodeToJsonElement(emptyList<BotRequest>()))
                        put("channels", KettuJson.encodeToJsonElement(emptyList<sh.kettu.kit.model.BotChannelView>()))
                    },
                ),
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        try {
            val pairs = listOf(hostA to hostA.state.value, hostB to hostB.state.value)

            // Unpinned: hostA's bot wins via main session updatedAt = 9000 > hostB's 2000.
            val unpinnedOrder = buildOrderedScopedBots(pairs, emptySet(), BotSortMode.LastConversation)
            assertEquals(listOf(botPinKey(hostA.id, "bot-1"), botPinKey(hostB.id, "bot-1")), unpinnedOrder.map { it.stableKey })
            assertEquals(9_000.0, unpinnedOrder.first().lastConversationAt)
            assertFalse(unpinnedOrder.first().isPinned)

            // Pin hostB's bot-1: it jumps ahead of hostA's more recently active bot-1.
            val pinnedB = setOf(botPinKey(hostB.id, "bot-1"))
            val pinnedOrder = buildOrderedScopedBots(pairs, pinnedB, BotSortMode.LastConversation)
            assertEquals(listOf(botPinKey(hostB.id, "bot-1"), botPinKey(hostA.id, "bot-1")), pinnedOrder.map { it.stableKey })
            assertTrue(pinnedOrder[0].isPinned)
            assertFalse(pinnedOrder[1].isPinned)
        } finally {
            hostA.stop()
            hostB.stop()
        }
    }
}
