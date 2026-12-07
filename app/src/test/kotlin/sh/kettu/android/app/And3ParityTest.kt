package sh.kettu.android.app

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.home.HomeBotOrder
import sh.kettu.android.ui.main.pickerConnection
import sh.kettu.android.ui.main.shouldShowInlineAddComputerAction
import sh.kettu.android.widget.WidgetLimitSeverity
import sh.kettu.android.widget.WidgetPlanAccount
import sh.kettu.android.widget.WidgetPlanSnapshot
import sh.kettu.android.widget.WidgetSessionsSnapshot
import sh.kettu.android.widget.resolveWidgetLimitCard
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.PlanLimitDisplayMode
import sh.kettu.kit.model.PlanLimitLevel
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayRegionService

class And3ParityTest {

    // -------------------------------------------------------------------------
    // HomeBotOrder (persisted drag order across filtered & all-computer views)
    // -------------------------------------------------------------------------

    @Test
    fun `HomeBotOrder puts saved keys first then remaining oldest-created first`() {
        data class FakeBot(val key: String, val createdAt: Double)
        val items = listOf(
            FakeBot("h1/b3", 300.0),
            FakeBot("h1/b1", 100.0),
            FakeBot("h2/b2", 200.0),
            FakeBot("h2/b4", 50.0),
        )
        val ordered = HomeBotOrder.ordered(
            items = items,
            savedOrder = listOf("h2/b2", "h1/b3"),
            keyOf = { it.key },
            createdAtOf = { it.createdAt },
        )
        assertEquals(listOf("h2/b2", "h1/b3", "h2/b4", "h1/b1"), ordered.map { it.key })
    }

    @Test
    fun `HomeBotOrder move reorders visible bots while keeping hidden-host bots in place`() {
        val saved = listOf("h1/a", "h2/x", "h1/b", "h2/y", "h1/c")
        val shown = listOf("h1/a", "h1/b", "h1/c")

        val next = HomeBotOrder.move(
            movingKey = "h1/c",
            targetKey = "h1/a",
            shownKeys = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("h1/c", "h2/x", "h1/a", "h2/y", "h1/b"), next)
    }

    @Test
    fun `HomeBotOrder move returns null for no-op or unknown keys`() {
        assertNull(HomeBotOrder.move("h1/a", "h1/a", listOf("h1/a", "h1/b"), emptyList()))
        assertNull(HomeBotOrder.move("h1/z", "h1/a", listOf("h1/a", "h1/b"), emptyList()))
    }

    // -------------------------------------------------------------------------
    // ComputerPicker connection labels (HostUiState.pickerConnection)
    // -------------------------------------------------------------------------

    @Test
    fun `pickerConnection reports direct, official relay, own relay, reconnecting minutes, offline, and update required`() {
        val nowMs = 1_765_000_000_000L
        val base = HostUiState(id = "h1", name = "Work Mac")

        val direct = base.copy(
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Direct(DirectAddress(host = "192.168.1.5", port = 4321)),
        )
        assertEquals("Same network", direct.pickerConnection(nowMs = nowMs))

        val mainRelay = base.copy(
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = Relay.MAIN, region = null),
        )
        assertEquals("Kettu relay · Main relay", mainRelay.pickerConnection(nowMs = nowMs))

        val regionalRelay = base.copy(
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://tokyo.relay.kettu.sh", region = "Tokyo"),
        )
        assertEquals("Kettu relay · Tokyo", regionalRelay.pickerConnection(nowMs = nowMs))

        val ownRelay = base.copy(
            linkVisual = HostLinkVisual.Online,
            reach = HostReach.Relay(origin = "https://relay.example.com", region = null),
            ownRelay = "https://relay.example.com",
        )
        assertEquals("Your relay", ownRelay.pickerConnection(nowMs = nowMs))

        val reconnectingEarly = base.copy(
            linkVisual = HostLinkVisual.Reconnecting,
            disconnectedAtMs = nowMs - 20_000L,
        )
        assertEquals("Reconnecting…", reconnectingEarly.pickerConnection(nowMs = nowMs))

        val reconnectingMins = base.copy(
            linkVisual = HostLinkVisual.Reconnecting,
            disconnectedAtMs = nowMs - 3 * 60_000L - 5_000L,
        )
        assertEquals("Reconnecting · 3 min", reconnectingMins.pickerConnection(nowMs = nowMs))

        val needsUpdate = base.copy(
            linkVisual = HostLinkVisual.Failed,
            closingReason = ClosingReason.UPDATE_HOST,
        )
        assertTrue(needsUpdate.needsKettuUpdate)
        assertEquals("Needs a Kettu update", needsUpdate.pickerConnection(nowMs = nowMs))

        val offline = base.copy(
            linkVisual = HostLinkVisual.Offline,
            lastOnlineMs = null,
            disconnectedAtMs = null,
        )
        assertEquals("Offline", offline.pickerConnection(RelayRegionService.Snapshot(), nowMs = nowMs))
    }

    @Test
    fun `shouldShowInlineAddComputerAction only shows duplicate-free footer row when no computers exist`() {
        assertTrue(shouldShowInlineAddComputerAction(0))
        assertFalse(shouldShowInlineAddComputerAction(1))
        assertFalse(shouldShowInlineAddComputerAction(3))
    }

    // -------------------------------------------------------------------------
    // PlanLimitsWidget resolution & PlanLimitDisplayMode parity
    // -------------------------------------------------------------------------

    @Test
    fun `resolveWidgetLimitCard builds dual concentric rings and respects Used vs Left display mode`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            val nowMs = 1_765_000_000_000.0
            val account = WidgetPlanAccount(
                name = "Claude Code",
                plan = "Max",
                windowLabel = "5-hour",
                percent = 28,
                hostId = "h1",
                agentId = "claude",
                limits = listOf(
                    PlanLimit(
                        window = "five_hour",
                        label = "5-hour",
                        usedPercent = 28.0,
                    ),
                    PlanLimit(
                        window = "weekly",
                        label = "Weekly",
                        usedPercent = 76.0,
                    ),
                ),
            )

            val usedCard = resolveWidgetLimitCard(account, PlanLimitDisplayMode.USED, nowMs)
            assertEquals("Claude", usedCard.title)
            assertEquals("Max", usedCard.tier)
            assertTrue(usedCard.isDual)
            assertEquals(2, usedCard.rings.size)
            // Outer ring = 7d (76% used, WARN), Inner ring = 5h (28% used, OK)
            assertEquals(76, usedCard.rings[0].shownPercent)
            assertEquals(PlanLimitLevel.WARN, usedCard.rings[0].level)
            assertEquals(28, usedCard.rings[1].shownPercent)
            assertEquals(PlanLimitLevel.OK, usedCard.rings[1].level)
            assertEquals(28, usedCard.primaryShownPercent)
            assertEquals(WidgetLimitSeverity.WARN, usedCard.severity)
            assertEquals(listOf("7d", "5h"), usedCard.detailRows.map { it.label })

            KettuStrings.currentLocale = "zh-CN"
            val zhCard = resolveWidgetLimitCard(account, PlanLimitDisplayMode.USED, nowMs)
            assertEquals(listOf("7天", "5小时"), zhCard.detailRows.map { it.label })

            KettuStrings.currentLocale = "en"
            val leftCard = resolveWidgetLimitCard(account, PlanLimitDisplayMode.LEFT, nowMs)
            assertTrue(leftCard.isDual)
            // Remaining flips displayed percentages (24% left on 7d, 72% left on 5h) while preserving severity color.
            assertEquals(24, leftCard.rings[0].shownPercent)
            assertEquals(PlanLimitLevel.WARN, leftCard.rings[0].level)
            assertEquals(72, leftCard.rings[1].shownPercent)
            assertEquals(72, leftCard.primaryShownPercent)
            assertEquals(WidgetLimitSeverity.WARN, leftCard.severity)
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `resolveWidgetLimitCard falls back cleanly for legacy single-window snapshots`() {
        val prevLocale = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "en"
            val legacy = WidgetPlanAccount(
                name = "Codex",
                plan = "Plus",
                windowLabel = "Weekly",
                percent = 94,
                resetText = "2d",
            )
            val card = resolveWidgetLimitCard(legacy, PlanLimitDisplayMode.USED, 1_765_000_000_000.0)
            assertFalse(card.isDual)
            assertEquals(1, card.rings.size)
            assertEquals(94, card.rings.first().shownPercent)
            assertEquals(WidgetLimitSeverity.BAD, card.severity)
            assertEquals("7d", card.detailRows.first().label)
        } finally {
            KettuStrings.currentLocale = prevLocale
        }
    }

    @Test
    fun `widget snapshots remain backwards compatible with older on-disk JSON`() {
        val json = Json { ignoreUnknownKeys = true }
        val oldPlan = json.decodeFromString<WidgetPlanSnapshot>(
            """{"updatedAt":"","accounts":[{"name":"Claude","plan":"Pro","windowLabel":"5-hour","percent":40,"resetText":"2h"}]}""",
        )
        assertEquals(1, oldPlan.accounts.size)
        assertEquals("", oldPlan.accounts.first().hostId)
        assertTrue(oldPlan.accounts.first().limits.isEmpty())

        val oldSessions = json.decodeFromString<WidgetSessionsSnapshot>(
            """{"waitingCount":1,"runningCount":2,"topSessions":[{"title":"Fix bug","hostName":"Mac","waiting":true,"running":false}]}""",
        )
        assertEquals(1, oldSessions.topSessions.size)
        assertEquals("", oldSessions.topSessions.first().sessionId)
        assertFalse(oldSessions.topSessions.first().isTask)
    }
}
