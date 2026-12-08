package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

/** 首页展示偏好、本机顺序编排及项目/主机排序算法单元测试。 */
class HomeDisplayTest {

    @Test
    fun `存储键名与枚举原始值与三端规格保持严格一致`() {
        assertEquals("homeHostOrder", HomeDisplayStorageKeys.HOST_ORDER)
        assertEquals("homeProjectLayout", HomeDisplayStorageKeys.PROJECT_LAYOUT)
        assertEquals("homeProjectStyle", HomeDisplayStorageKeys.PROJECT_STYLE)
        assertEquals("homeProjectSort", HomeDisplayStorageKeys.PROJECT_SORT)
        assertEquals("homeShowEmptyProjects", HomeDisplayStorageKeys.SHOW_EMPTY_PROJECTS)
        assertEquals("homeShowBots", HomeDisplayStorageKeys.SHOW_BOTS)
        assertEquals("homeFlatProjectOrder", HomeDisplayStorageKeys.FLAT_PROJECT_ORDER)

        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue(null))
        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue("unknown"))
        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue("computer"))
        assertEquals(HomeProjectLayout.FLAT, HomeProjectLayout.fromRawValue("flat"))

        assertEquals(HomeProjectStyle.DRILLDOWN, HomeProjectStyle.fromRawValue(null))
        assertEquals(HomeProjectStyle.DRILLDOWN, HomeProjectStyle.fromRawValue("unknown"))
        assertEquals(HomeProjectStyle.DRILLDOWN, HomeProjectStyle.fromRawValue("drilldown"))
        assertEquals(HomeProjectStyle.TREE, HomeProjectStyle.fromRawValue("tree"))

        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue(null))
        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue("unknown"))
        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue("custom"))
        assertEquals(HomeProjectSort.RECENT, HomeProjectSort.fromRawValue("recent"))
        assertEquals(HomeProjectSort.NAME, HomeProjectSort.fromRawValue("name"))

        assertEquals("project:h1//work/app", homeProjectFoldKey("h1", "/work/app"))
        assertEquals("project:h1/:none", homeProjectFoldKey("h1", null))
        assertEquals(5, HOME_TREE_ROWS_SHOWN)
    }

    @Test
    fun `HomeSequenceOrder 保留已存顺序并将新出现项按原相对顺序追加在末尾`() {
        val items = listOf("h1", "h2", "h3", "h4")
        val ordered = HomeSequenceOrder.ordered(
            items = items,
            savedOrder = listOf("h3", "h1", "deleted", "h3"),
            id = { it },
        )
        assertEquals(listOf("h3", "h1", "h2", "h4"), ordered)

        // 空已存序列或单项输入保持原样
        assertEquals(items, HomeSequenceOrder.ordered(items, emptyList()) { it })
        assertEquals(listOf("only"), HomeSequenceOrder.ordered(listOf("only"), listOf("a", "only")) { it })
    }

    @Test
    fun `HomeSequenceOrder 索引拖拽移动不丢失其他账号或隐藏项槽位`() {
        val saved = listOf("otherAccount", "mason", "friendMac", "buildBox")
        val shown = listOf("mason", "friendMac", "buildBox")

        // 将 buildBox（index 2）拖到首位（index 0）
        val movedUp = HomeSequenceOrder.move(
            fromIndex = 2,
            toIndex = 0,
            shownIds = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("otherAccount", "buildBox", "mason", "friendMac"), movedUp)

        // 将 mason（index 0）拖到末尾（index 2）
        val movedDown = HomeSequenceOrder.move(
            fromIndex = 0,
            toIndex = 2,
            shownIds = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("otherAccount", "friendMac", "buildBox", "mason"), movedDown)

        // 越界或同位移动原样返回
        assertEquals(saved, HomeSequenceOrder.move(0, 0, shown, saved))
        assertEquals(saved, HomeSequenceOrder.move(-1, 1, shown, saved))
        assertEquals(saved, HomeSequenceOrder.move(0, 99, shown, saved))
    }

    @Test
    fun `HomeSequenceOrder 偏移量批量移动准确处理向下拖动与隐藏槽位`() {
        val saved = listOf("otherAccount", "mason", "friendMac", "buildBox")
        val shown = listOf("mason", "friendMac", "buildBox")
        // 将 buildBox（offset 2）移动到首位（toOffset 0）
        val nextUp = HomeSequenceOrder.move(
            fromOffsets = listOf(2),
            toOffset = 0,
            shownIds = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("otherAccount", "buildBox", "mason", "friendMac"), nextUp)

        // 将 index 0 拖到 index 2 之后（toOffset = 3）
        val allShown = listOf("a", "b", "c", "d")
        val nextDown = HomeSequenceOrder.move(
            fromOffsets = listOf(0),
            toOffset = 3,
            shownIds = allShown,
            savedOrder = allShown,
        )
        assertEquals(listOf("b", "c", "a", "d"), nextDown)
    }

    @Test
    fun `HomeSequenceOrder 种子写入与删除清理准确保留其他条目`() {
        val saved = listOf("hiddenHost/p1", "mason/a", "mason/b")
        val shown = listOf("mason/b", "friend/x", "mason/a")
        val seeded = HomeSequenceOrder.seed(shownIds = shown, savedOrder = saved)
        assertEquals(listOf("hiddenHost/p1", "mason/b", "friend/x", "mason/a"), seeded)

        val afterRemove = HomeSequenceOrder.removing("mason/b", seeded)
        assertEquals(listOf("hiddenHost/p1", "friend/x", "mason/a"), afterRemove)

        val afterRemoveHost = HomeSequenceOrder.removingPrefix("mason/", seeded)
        assertEquals(listOf("hiddenHost/p1", "friend/x"), afterRemoveHost)
    }

    @Test
    fun `HomeProjectSorter 在自定义、最近活跃与按名称模式下排序准确`() {
        val samples = listOf(
            HomeSortableProject(id = "m/kettu", isNoProject = false, name = "KettuAI", updatedAt = 500.0),
            HomeSortableProject(id = "m/:none", isNoProject = true, name = "No project", updatedAt = 200.0),
            HomeSortableProject(id = "m/alpha", isNoProject = false, name = "alpha", updatedAt = 100.0),
        )

        val groupedCustom = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.CUSTOM,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/:none", "m/kettu", "m/alpha"), groupedCustom.map { it.id })

        val flatCustom = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.CUSTOM,
            keepNoProjectFirstInCustom = false,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/kettu", "m/:none", "m/alpha"), flatCustom.map { it.id })

        val recent = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.RECENT,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/kettu", "m/:none", "m/alpha"), recent.map { it.id })

        val byName = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.NAME,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/:none", "m/alpha", "m/kettu"), byName.map { it.id })
    }

    @Test
    fun `HomeProjectSorter 按名称排序支持自然数字序且保持同值稳定`() {
        val samples = listOf(
            HomeSortableProject(id = "p10", isNoProject = false, name = "project 10", updatedAt = 10.0),
            HomeSortableProject(id = "p2", isNoProject = false, name = "Project 2", updatedAt = 10.0),
            HomeSortableProject(id = "p1", isNoProject = false, name = "project 1", updatedAt = 10.0),
        )

        val byName = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.NAME,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("p1", "p2", "p10"), byName.map { it.id })

        // 最近活跃时间完全相同时保持原顺序稳定
        val recentTie = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.RECENT,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("p10", "p2", "p1"), recentTie.map { it.id })
    }

    @Test
    fun `HomeProjectSorter 主机排序在三种策略下结果准确`() {
        data class StubHost(val id: String, val name: String, val latest: Double)

        val hosts = listOf(
            StubHost(id = "1", name = "Mason", latest = 100.0),
            StubHost(id = "2", name = "build-box", latest = 900.0),
            StubHost(id = "3", name = "friendMac", latest = 400.0),
        )

        val custom = HomeProjectSorter.sortHosts(
            hosts = hosts,
            sort = HomeProjectSort.CUSTOM,
            name = { it.name },
            latestActivity = { it.latest },
            locale = Locale.US,
        )
        assertEquals(listOf("1", "2", "3"), custom.map { it.id })

        val recent = HomeProjectSorter.sortHosts(
            hosts = hosts,
            sort = HomeProjectSort.RECENT,
            name = { it.name },
            latestActivity = { it.latest },
            locale = Locale.US,
        )
        assertEquals(listOf("2", "3", "1"), recent.map { it.id })

        val byName = HomeProjectSorter.sortHosts(
            hosts = hosts,
            sort = HomeProjectSort.NAME,
            name = { it.name },
            latestActivity = { it.latest },
            locale = Locale.US,
        )
        assertEquals(listOf("2", "3", "1"), byName.map { it.id })
    }

    @Test
    fun `resolveHomeTreeExpanded 准确执行空项目恒折叠、活跃优先与全空闲前两项展开及显式覆盖`() {
        val emptyKey = homeProjectFoldKey("h1", "/empty")
        val p1 = homeProjectFoldKey("h1", "/p1")
        val p2 = homeProjectFoldKey("h1", "/p2")
        val p3 = homeProjectFoldKey("h1", "/p3")
        val p4 = homeProjectFoldKey("h1", "/p4")

        // 1. 存在活跃项目时：空项目恒 false，仅活跃项目默认展开
        val activeProjects = listOf(
            HomeTreeProjectMeta(id = emptyKey, isEmpty = true, hasActiveAttention = true),
            HomeTreeProjectMeta(id = p1, isEmpty = false, hasActiveAttention = false),
            HomeTreeProjectMeta(id = p2, isEmpty = false, hasActiveAttention = true),
            HomeTreeProjectMeta(id = p3, isEmpty = false, hasActiveAttention = false),
            HomeTreeProjectMeta(id = p4, isEmpty = false, hasActiveAttention = true),
        )
        assertEquals(
            mapOf(
                emptyKey to false,
                p1 to false,
                p2 to true,
                p3 to false,
                p4 to true,
            ),
            resolveHomeTreeExpanded(activeProjects, savedFolds = emptyMap()),
        )

        // 2. 显式映射优先于默认策略，但空项目即使映射为 true 也恒为 false
        assertEquals(
            mapOf(
                emptyKey to false,
                p1 to true,
                p2 to false,
                p3 to false,
                p4 to true,
            ),
            resolveHomeTreeExpanded(
                activeProjects,
                savedFolds = mapOf(emptyKey to true, p1 to true, p2 to false),
            ),
        )

        // 3. 全局无活跃项目时：跳过空项目，默认展开前 2 个非空项目，其余折叠
        val idleProjects = listOf(
            HomeTreeProjectMeta(id = emptyKey, isEmpty = true, hasActiveAttention = false),
            HomeTreeProjectMeta(id = p1, isEmpty = false, hasActiveAttention = false),
            HomeTreeProjectMeta(id = p2, isEmpty = false, hasActiveAttention = false),
            HomeTreeProjectMeta(id = p3, isEmpty = false, hasActiveAttention = false),
        )
        assertEquals(
            mapOf(
                emptyKey to false,
                p1 to true,
                p2 to true,
                p3 to false,
            ),
            resolveHomeTreeExpanded(idleProjects, savedFolds = emptyMap()),
        )

        // 用户折叠了前 2 项之一后，不应导致后面的项目意外自动弹开
        assertEquals(
            mapOf(
                emptyKey to false,
                p1 to false,
                p2 to true,
                p3 to false,
            ),
            resolveHomeTreeExpanded(idleProjects, savedFolds = mapOf(p1 to false)),
        )

        // 空列表返回空映射
        assertEquals(emptyMap<String, Boolean>(), resolveHomeTreeExpanded(emptyList(), emptyMap()))
    }

    @Test
    fun `limitHomeTreeRows 复用 5 条上限并保序保活后续运行中与待审批会话`() {
        data class StubSession(val id: String, val active: Boolean)

        val short = listOf(
            StubSession("s1", false),
            StubSession("s2", true),
            StubSession("s3", false),
        )
        assertEquals(short, limitHomeTreeRows(short) { it.active })

        val exact = (1..5).map { StubSession("s$it", false) }
        assertEquals(exact, limitHomeTreeRows(exact) { it.active })

        val long = listOf(
            StubSession("s1", false),
            StubSession("s2", true),
            StubSession("s3", false),
            StubSession("s4", false),
            StubSession("s5", false),
            StubSession("s6", false),
            StubSession("s7", true),
            StubSession("s8", false),
            StubSession("s9", true),
        )
        val limited = limitHomeTreeRows(long, maxShown = 5) { it.active }
        assertEquals(listOf("s1", "s2", "s3", "s4", "s5", "s7", "s9"), limited.map { it.id })

        // maxShown 为 0 时仅保留保活项
        val zeroLimit = limitHomeTreeRows(long, maxShown = 0) { it.active }
        assertEquals(listOf("s2", "s7", "s9"), zeroLimit.map { it.id })
    }

    @Test
    fun `resolveHomeShowBots 与 shouldShowHomeBotsSection 严格遵守方案 A1 规则`() {
        // 默认自动态（未手动切换）：0 个 Bot 时不占位，有 Bot 时默认显示
        assertFalse(resolveHomeShowBots(preference = null, hasBots = false))
        assertFalse(shouldShowHomeBotsSection(preference = null, hasBots = false, hasOnlineHost = true))
        assertTrue(resolveHomeShowBots(preference = null, hasBots = true))
        assertTrue(shouldShowHomeBotsSection(preference = null, hasBots = true, hasOnlineHost = false))
        assertTrue(shouldShowHomeBotsSection(preference = null, hasBots = true, hasOnlineHost = true))

        // 显式关闭：无论是否有 Bot 或在线主机，首页一律彻底隐藏
        assertFalse(resolveHomeShowBots(preference = false, hasBots = true))
        assertFalse(shouldShowHomeBotsSection(preference = false, hasBots = true, hasOnlineHost = true))

        // 显式开启：有在线主机时允许 0 个 Bot 展示新建入口，全离线且无 Bot 时不画空壳
        assertTrue(resolveHomeShowBots(preference = true, hasBots = false))
        assertTrue(shouldShowHomeBotsSection(preference = true, hasBots = false, hasOnlineHost = true))
        assertFalse(shouldShowHomeBotsSection(preference = true, hasBots = false, hasOnlineHost = false))
    }
}
