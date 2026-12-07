package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

class ProjectSessionOrderTest {

    private data class Item(
        override val itemId: String,
        override val sortTitle: String,
        override val createdAt: Double,
        override val updatedAt: Double,
        override val pinnedAt: Double? = null,
    ) : ProjectOrderItem

    private val zone = ZoneOffset.UTC
    private val nowMs = LocalDateTime.of(2026, 12, 9, 15, 0) // Wednesday
        .toInstant(zone)
        .toEpochMilli()

    private fun ms(year: Int, month: Int, day: Int, hour: Int = 12): Double =
        LocalDateTime.of(year, month, day, hour, 0).toInstant(zone).toEpochMilli().toDouble()

    @Test
    fun `groups buckets activity sort into Pinned, Today, Yesterday, ThisWeek, and Month`() {
        val items = listOf(
            Item("pin-2", "B", createdAt = ms(2026, 12, 1), updatedAt = ms(2026, 12, 1), pinnedAt = 200.0),
            Item("pin-1", "A", createdAt = ms(2026, 12, 1), updatedAt = ms(2026, 12, 1), pinnedAt = 100.0),
            Item("today", "Today", createdAt = ms(2026, 12, 9, 10), updatedAt = ms(2026, 12, 9, 14)),
            Item("yesterday", "Yesterday", createdAt = ms(2026, 12, 8, 9), updatedAt = ms(2026, 12, 8, 12)),
            Item("monday", "Mon", createdAt = ms(2026, 12, 7, 9), updatedAt = ms(2026, 12, 7, 12)),
            Item("nov", "Nov", createdAt = ms(2026, 11, 20, 9), updatedAt = ms(2026, 11, 20, 12)),
        )
        val groups = ProjectSessionOrder.groups(
            items = items,
            sort = SessionSort.ACTIVITY,
            order = null,
            pinnedSort = SessionSort.PIN,
            pinnedOrder = null,
            nowMillis = nowMs,
            zoneId = zone,
            locale = Locale.US,
        )
        assertEquals(
            listOf(
                ProjectSessionGroup.Kind.Pinned,
                ProjectSessionGroup.Kind.Today,
                ProjectSessionGroup.Kind.Yesterday,
                ProjectSessionGroup.Kind.ThisWeek,
                ProjectSessionGroup.Kind.Month(YearMonth.of(2026, 11)),
            ),
            groups.map { it.kind },
        )
        assertEquals(listOf("pin-1", "pin-2"), groups[0].items.map { it.itemId })
        assertEquals(listOf("today"), groups[1].items.map { it.itemId })
        assertEquals(listOf("yesterday"), groups[2].items.map { it.itemId })
        assertEquals(listOf("monday"), groups[3].items.map { it.itemId })
        assertEquals(listOf("nov"), groups[4].items.map { it.itemId })
    }

    @Test
    fun `name sort uses natural numeric diacritic-insensitive ordering in single All group`() {
        val items = listOf(
            Item("s10", "Task 10", createdAt = 1.0, updatedAt = 1.0),
            Item("s2", "task 2", createdAt = 2.0, updatedAt = 2.0),
            Item("s1", "Éclair", createdAt = 3.0, updatedAt = 3.0),
        )
        val groups = ProjectSessionOrder.groups(
            items = items,
            sort = SessionSort.NAME,
            order = null,
            pinnedSort = SessionSort.PIN,
            pinnedOrder = null,
            nowMillis = nowMs,
            zoneId = zone,
            locale = Locale.US,
        )
        assertEquals(1, groups.size)
        assertEquals(ProjectSessionGroup.Kind.All, groups[0].kind)
        assertEquals(listOf("s1", "s2", "s10"), groups[0].items.map { it.itemId })
    }

    @Test
    fun `custom sort puts unlisted project rows at top and unlisted pinned rows at bottom`() {
        val items = listOf(
            Item("p-new", "PNew", createdAt = 10.0, updatedAt = 10.0, pinnedAt = 30.0),
            Item("p-a", "PA", createdAt = 1.0, updatedAt = 1.0, pinnedAt = 10.0),
            Item("p-b", "PB", createdAt = 2.0, updatedAt = 2.0, pinnedAt = 20.0),
            Item("r-new", "RNew", createdAt = 50.0, updatedAt = 50.0),
            Item("r-a", "RA", createdAt = 1.0, updatedAt = 1.0),
            Item("r-b", "RB", createdAt = 2.0, updatedAt = 2.0),
        )
        val groups = ProjectSessionOrder.groups(
            items = items,
            sort = SessionSort.CUSTOM,
            order = listOf("r-b", "r-a"),
            pinnedSort = SessionSort.CUSTOM,
            pinnedOrder = listOf("p-b", "p-a"),
            nowMillis = nowMs,
            zoneId = zone,
            locale = Locale.US,
        )
        assertEquals(listOf("p-b", "p-a", "p-new"), groups[0].items.map { it.itemId })
        assertEquals(listOf("r-new", "r-b", "r-a"), groups[1].items.map { it.itemId })
    }
}
