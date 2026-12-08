package sh.kettu.android.ui.home

import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.artifacts.formatArtifactShortTime
import sh.kettu.android.ui.bots.BotOrigamiFigure
import sh.kettu.android.ui.bots.BotOrigamiPaletteColors
import sh.kettu.android.ui.main.computeHostHomeCounts
import sh.kettu.android.ui.main.formatOfflineSeen
import sh.kettu.android.ui.overview.computeOverviewAttentionCount
import sh.kettu.android.ui.session.computeHostOtherWaitingCount
import sh.kettu.android.ui.session.computeWaitingElsewhereCount
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.model.BotAvatarPalette
import sh.kettu.kit.model.HOME_TREE_ROWS_SHOWN
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SessionWorktree
import sh.kettu.kit.remote.KnownHost
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Android #150 性能优化核心状态与缓存稳定性单元测试：
 * 覆盖主机单槽派生缓存命中/失效、HomeProject 惰性属性与展开树截断保活、
 * 多主机待审批切片计数等价性、折纸调色板缓存以及线程安全时间格式化边界。
 */
class HomePerformanceCacheTest {

    private fun testHost(name: String = "Studio Mac", seed: Int = 1): HostModel = HostModel(
        knownHost = KnownHost(
            name = name,
            publicKey = ByteArray(32) { (it + seed).toByte() },
            platform = "macOS",
            version = "0.1.55",
        ),
        channel = FixtureChannel.demo(nowMs = 1_765_000_000_000.0),
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
    )

    private fun session(
        id: String,
        projectPath: String = "/work/app",
        status: SessionStatus = SessionStatus.READY,
        attention: SessionAttention = SessionAttention.NONE,
        permissionCount: Int = 0,
        updatedAt: Double = 1_000.0,
        parentId: String? = null,
        origin: SessionOrigin = SessionOrigin.USER,
        archivedAt: Double? = null,
        scratch: Boolean = false,
        worktree: SessionWorktree? = null,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = projectPath,
        title = "Title $id",
        status = status,
        attention = attention,
        permissionCount = permissionCount,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        parentId = parentId,
        origin = origin,
        archivedAt = archivedAt,
        scratch = scratch,
        worktree = worktree,
    )

    @Test
    fun `单槽主机派生缓存对相同 HostUiState 引用命中复用并在状态变更后精准失效`() {
        val host = testHost()
        val project = Project(path = "/work/app", name = "App")
        val stateV1 = HostUiState(
            id = host.id,
            name = "Studio Mac",
            projects = listOf(project),
            sessions = listOf(
                session(id = "s-wait", permissionCount = 2, updatedAt = 3000.0),
                session(id = "s-run", status = SessionStatus.RUNNING, updatedAt = 2000.0),
                session(id = "s-idle", updatedAt = 1000.0),
            ),
        )

        val cache1 = hostHomeDerivedCache(host, stateV1)
        val tree1 = buildHostHomeTree(host, stateV1)
        val projects1 = HomeProject.rowsForHost(host, stateV1)
        val attention1 = computeOverviewAttentionCount(listOf(host to stateV1))
        val counts1 = computeHostHomeCounts(host, stateV1)

        // 同一状态快照下，多次建树、项目行、总览角标与顶栏计数均命中同一缓存实例
        assertSame(cache1, hostHomeDerivedCache(host, stateV1))
        assertSame(tree1, buildHostHomeTree(host, stateV1))
        assertSame(projects1, HomeProject.rowsForHost(host, stateV1))
        assertEquals(1, attention1)
        assertEquals(1, counts1.running)
        assertEquals(1, counts1.needs)

        // 生成新快照后缓存自动失效并产出更新结果
        val stateV2 = stateV1.copy(
            sessions = stateV1.sessions + session(id = "s-wait-2", permissionCount = 1, updatedAt = 4000.0),
        )
        val cache2 = hostHomeDerivedCache(host, stateV2)
        val tree2 = buildHostHomeTree(host, stateV2)
        val counts2 = computeHostHomeCounts(host, stateV2)

        assertNotSame(cache1, cache2)
        assertNotSame(tree1, tree2)
        assertEquals(2, computeOverviewAttentionCount(listOf(host to stateV2)))
        assertEquals(2, counts2.needs)
        assertEquals(1, counts2.running)
    }

    @Test
    fun `HomeProject 惰性属性、零分配 hasUnread 与展开树 5 条截断保活规则精确一致`() {
        val host = testHost(seed = 2)
        val project = Project(path = "/work/kettu", name = "Kettu")
        val wt = SessionWorktree(
            path = "/work/kettu-wt",
            branch = "feat/perf",
            base = "dev",
            baseOid = "0123456789abcdef",
            state = "ready",
        )

        // 构造 7 条会话：最老 2 条分别为 running 和 waiting，验证截断后仍被保活
        val sessions = listOf(
            session(id = "s1", projectPath = project.path, updatedAt = 7000.0, worktree = wt),
            session(id = "s2", projectPath = project.path, updatedAt = 6000.0),
            session(id = "s3", projectPath = project.path, updatedAt = 5000.0),
            session(id = "s4", projectPath = project.path, updatedAt = 4000.0),
            session(id = "s5", projectPath = project.path, updatedAt = 3000.0),
            session(id = "s6-run", projectPath = project.path, status = SessionStatus.RUNNING, updatedAt = 2000.0),
            session(id = "s7-wait", projectPath = project.path, permissionCount = 1, updatedAt = 1000.0),
            // 子会话未读应传播到父节点与项目的 hasUnread
            session(
                id = "s2-child",
                projectPath = project.path,
                parentId = "s2",
                attention = SessionAttention.UNREAD,
                updatedAt = 6100.0,
            ),
        )
        val state = HostUiState(
            id = host.id,
            name = "Studio Mac",
            projects = listOf(project),
            sessions = sessions,
        )

        val rows = HomeProject.rowsForHost(host, state)
        assertEquals(1, rows.size)
        val item = rows.first()

        // hasUnread 通过子会话未读短路命中，且 panelSession 跳过 worktree 命中主目录会话 s2
        assertTrue(item.hasUnread)
        assertEquals("s2", item.panelSession?.id)
        assertTrue(item.line is HomeProject.Line.Waiting)
        assertEquals(1, item.waitingCount)

        // 展开树总排序 7 条；可见列表包含前 5 条 + 保活的 s6-run 与 s7-wait，且惰性引用可复用
        assertEquals(7, item.orderedTreeNodes.size)
        assertSame(item.orderedTreeNodes, orderedHomeTreeNodes(item))
        val visibleIds = item.visibleTreeNodes.map { it.parentId }
        assertTrue(visibleIds.size >= HOME_TREE_ROWS_SHOWN)
        assertTrue("s6-run" in visibleIds)
        assertTrue("s7-wait" in visibleIds)
        assertSame(item.visibleTreeNodes, item.visibleTreeNodes)

        // 全部已读且无未读任务时 hasUnread 为 false
        val readState = state.copy(
            sessions = listOf(session(id = "only-read", projectPath = project.path, updatedAt = 1000.0)),
        )
        val readItem = HomeProject.rowsForHost(host, readState).first()
        assertFalse(readItem.hasUnread)
        assertNull(readState.session("non-existent"))
        assertEquals("only-read", readState.session("only-read")?.id)
    }

    @Test
    fun `单机切片待审批计数之和与全主机 computeWaitingElsewhereCount 严格等价`() {
        val hostA = HostUiState(
            id = "host-a",
            name = "MacBook",
            sessions = listOf(
                session(id = "s-cur", permissionCount = 2),
                session(id = "s-other", permissionCount = 3),
                session(id = "s-arch", permissionCount = 4, archivedAt = 500.0),
                // 父会话已归档，子会话即使未直接标记 archivedAt 也必须随父级联排除
                session(id = "s-arch-child", parentId = "s-arch", permissionCount = 5),
            ),
        )
        val hostB = HostUiState(
            id = "host-b",
            name = "Linux",
            sessions = listOf(
                session(id = "s-cur", permissionCount = 1),
                session(id = "s-b2", permissionCount = 2),
            ),
        )
        val allStates = listOf(hostA, hostB)
        val expected = computeWaitingElsewhereCount(
            allHostStates = allStates,
            currentHostId = "host-a",
            currentSessionId = "s-cur",
        )
        val perHostSum = allStates.sumOf { st ->
            computeHostOtherWaitingCount(
                hostState = st,
                excludedHostId = "host-a",
                excludedSessionId = "s-cur",
            )
        }
        assertEquals(6, expected)
        assertEquals(expected, perHostSum)
    }

    @Test
    fun `折纸头像调色板缓存复用同一实例并保持全部色阶输出稳定`() {
        for (palette in BotAvatarPalette.entries) {
            val first = BotOrigamiPaletteColors.forPalette(palette)
            val second = BotOrigamiPaletteColors.forPalette(palette)
            assertSame(first, second)
            // 验证各线型颜色与基础混色一致
            assertEquals(first.stroke(BotOrigamiFigure.LineKind.CURL).first, first.strokeColor(BotOrigamiFigure.LineKind.CURL))
            assertEquals(first.stroke(BotOrigamiFigure.LineKind.PLEAT).first, first.strokeColor(BotOrigamiFigure.LineKind.PLEAT))
            assertEquals(first.paper, first.color(BotOrigamiFigure.Tone.M))
        }
    }

    @Test
    fun `静态缓存 DateTimeFormatter 对相对时钟、产物短时间与离线时间格式化准确无误`() {
        val prev = KettuStrings.currentLocale
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = LocalDateTime.of(2026, 12, 7, 15, 30).atZone(zone).toInstant().toEpochMilli()
        val sameDayMs = LocalDateTime.of(2026, 12, 7, 9, 5).atZone(zone).toInstant().toEpochMilli()
        val yesterdayMs = LocalDateTime.of(2026, 12, 6, 22, 14).atZone(zone).toInstant().toEpochMilli()
        val olderSameYearMs = LocalDateTime.of(2026, 3, 5, 8, 20).atZone(zone).toInstant().toEpochMilli()
        val lastYearMs = LocalDateTime.of(2025, 11, 2, 18, 0).atZone(zone).toInstant().toEpochMilli()

        try {
            KettuStrings.currentLocale = "en"
            assertEquals("09:05", formatOfflineSeen(sameDayMs, nowMs = nowMs, zoneId = zone, locale = Locale.US))
            assertEquals("yesterday, 22:14", formatOfflineSeen(yesterdayMs, nowMs = nowMs, zoneId = zone, locale = Locale.US))
            assertEquals("Mar 5, 08:20", formatOfflineSeen(olderSameYearMs, nowMs = nowMs, zoneId = zone, locale = Locale.US))
            assertEquals("2025/11/02 18:00", formatOfflineSeen(lastYearMs, nowMs = nowMs, zoneId = zone, locale = Locale.US))

            // 验证中英文 formatRelativeClock 超过 7 天的日期格式化
            val expectedEnDate = formatRelativeClock(olderSameYearMs.toDouble(), nowMs = nowMs)
            assertTrue(expectedEnDate.isNotBlank())
            KettuStrings.currentLocale = "zh-CN"
            val expectedZhDate = formatRelativeClock(olderSameYearMs.toDouble(), nowMs = nowMs)
            assertTrue(expectedZhDate.contains("月") && expectedZhDate.contains("日"))
            assertEquals("", formatArtifactShortTime(0.0))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }
}
