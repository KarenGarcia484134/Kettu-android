package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

class ArchivedSessionsModelTest {

    private val zone = ZoneOffset.UTC
    private val nowMs = LocalDateTime.of(2026, 12, 9, 15, 0).toInstant(zone).toEpochMilli()

    private fun ms(year: Int, month: Int, day: Int, hour: Int = 10): Double =
        LocalDateTime.of(year, month, day, hour, 0).toInstant(zone).toEpochMilli().toDouble()

    private fun archived(
        id: String,
        title: String,
        projectPath: String = "/work/kettu",
        scratch: Boolean = false,
        agentId: String = "claude-code",
        branch: String? = null,
        archivedAt: Double = ms(2026, 12, 9, 10),
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = agentId,
        projectPath = projectPath,
        scratch = scratch,
        title = title,
        status = SessionStatus.READY,
        branch = branch,
        archivedAt = archivedAt,
        createdAt = archivedAt - 10_000.0,
        updatedAt = archivedAt,
    )

    @Test
    fun `filter matches multi-word diacritic-insensitive query across title, branch, project, and agent`() {
        val sessions = listOf(
            archived("1", "Fix Café auth", projectPath = "/work/api", agentId = "codex", branch = "feat/login"),
            archived("2", "Quick scratch note", scratch = true, agentId = "claude-code"),
            archived("3", "Refactor UI", projectPath = "/work/kettu", agentId = "claude-code"),
        )
        val filtered = ArchivedSessionsModel.filter(
            sessions = sessions,
            project = ArchivedProjectFilter.All,
            agentId = null,
            query = "cafe login codex",
            projectName = { it.substringAfterLast('/') },
            agentName = { if (it == "codex") "Codex" else "Claude" },
        )
        assertEquals(listOf("1"), filtered.map { it.id })

        val scratchOnly = ArchivedSessionsModel.filter(
            sessions = sessions,
            project = ArchivedProjectFilter.NoProject,
            agentId = null,
            query = "",
            projectName = { it },
            agentName = { it.orEmpty() },
        )
        assertEquals(listOf("2"), scratchOnly.map { it.id })
    }

    @Test
    fun `projectFacets and agentFacets sort by count descending and pin No project last`() {
        val sessions = listOf(
            archived("1", "A", projectPath = "/work/beta", agentId = "claude-code"),
            archived("2", "B", projectPath = "/work/alpha", agentId = "codex"),
            archived("3", "C", projectPath = "/work/alpha", agentId = "codex"),
            archived("4", "D", scratch = true, agentId = "claude-code"),
            archived("5", "E", scratch = true, agentId = "claude-code"),
            archived("6", "F", scratch = true, agentId = "claude-code"),
        )
        val pFacets = ArchivedSessionsModel.projectFacets(
            sessions = sessions,
            projectName = { it.substringAfterLast('/') },
            noProjectLabel = "No project",
            locale = Locale.US,
        )
        assertEquals(
            listOf(
                ArchivedProjectFacet(ArchivedProjectFilter.Project("/work/alpha"), "alpha", 2),
                ArchivedProjectFacet(ArchivedProjectFilter.Project("/work/beta"), "beta", 1),
                ArchivedProjectFacet(ArchivedProjectFilter.NoProject, "No project", 3),
            ),
            pFacets,
        )

        val aFacets = ArchivedSessionsModel.agentFacets(
            sessions = sessions,
            agentName = { if (it == "codex") "Codex" else "Claude" },
            locale = Locale.US,
        )
        assertEquals(
            listOf(
                ArchivedAgentFacet("claude-code", "Claude", 4),
                ArchivedAgentFacet("codex", "Codex", 2),
            ),
            aFacets,
        )
    }

    @Test
    fun `groupByDate and matchRanges bucket timestamps and merge overlapping highlights`() {
        val sessions = listOf(
            archived("t", "Today", archivedAt = ms(2026, 12, 9, 12)),
            archived("y", "Yesterday", archivedAt = ms(2026, 12, 8, 12)),
            archived("w", "Week", archivedAt = ms(2026, 12, 7, 12)),
            archived("m", "Oct", archivedAt = ms(2026, 10, 5, 12)),
        )
        val groups = ArchivedSessionsModel.groupByDate(sessions, nowMillis = nowMs, zoneId = zone, locale = Locale.US)
        assertEquals(
            listOf(
                ArchivedDateBucket.Today,
                ArchivedDateBucket.Yesterday,
                ArchivedDateBucket.ThisWeek,
                ArchivedDateBucket.Month(YearMonth.of(2026, 10)),
            ),
            groups.map { it.bucket },
        )

        val ranges = ArchivedSessionsModel.matchRanges("Fix Café Login", listOf("cafe", "fix"))
        assertEquals(listOf(0..2, 4..7), ranges)
    }
}
