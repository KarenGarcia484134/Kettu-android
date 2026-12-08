package sh.kettu.android.ui.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.AppUiState
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.HomeProjectStyle
import sh.kettu.kit.model.homeProjectFoldKey
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.Relay

/** 首页按电脑分组头连接摘要、折叠状态默认值与新增双语词条单元测试。 */
class HomeHostGroupsTest {

    @Test
    fun `主机分组头紧凑连接态文案覆盖直连、自建中继、官方中继、离线与更新态`() {
        val prev = KettuStrings.currentLocale
        val nowMs = 1_750_000_000_000L
        try {
            KettuStrings.currentLocale = "en"

            val direct = HostUiState(
                id = "h1",
                name = "Mason",
                linkVisual = HostLinkVisual.Online,
                reach = HostReach.Direct(DirectAddress("192.168.1.10", 42420)),
            )
            assertEquals("Same network", direct.compactHeaderConnection(nowMs = nowMs))

            val ownRelay = HostUiState(
                id = "h2",
                name = "Studio",
                linkVisual = HostLinkVisual.Online,
                ownRelay = "https://relay.example.com",
                reach = HostReach.Relay(origin = "https://relay.example.com", region = null),
            )
            assertEquals("Your relay", ownRelay.compactHeaderConnection(nowMs = nowMs))

            val officialRelay = HostUiState(
                id = "h3",
                name = "CloudMac",
                linkVisual = HostLinkVisual.Online,
                reach = HostReach.Relay(origin = Relay.MAIN, region = "tokyo"),
            )
            assertEquals("Relay", officialRelay.compactHeaderConnection(nowMs = nowMs))

            val offlineWithTime = HostUiState(
                id = "h4",
                name = "BuildBox",
                linkVisual = HostLinkVisual.Offline,
                lastOnlineMs = nowMs - 2 * 3_600_000L,
            )
            assertEquals("Offline · 2 h", offlineWithTime.compactHeaderConnection(nowMs = nowMs))

            val offlineNoTime = HostUiState(
                id = "h5",
                name = "OldMac",
                linkVisual = HostLinkVisual.Offline,
            )
            assertEquals("Offline", offlineNoTime.compactHeaderConnection(nowMs = nowMs))

            val needsUpdate = HostUiState(
                id = "h6",
                name = "Legacy",
                linkVisual = HostLinkVisual.Failed,
                closingReason = ClosingReason.UPDATE_HOST,
            )
            assertEquals("Update needed", needsUpdate.compactHeaderConnection(nowMs = nowMs))

            KettuStrings.currentLocale = "zh-CN"
            assertEquals("同一网络", direct.compactHeaderConnection(nowMs = nowMs))
            assertEquals("自建中继", ownRelay.compactHeaderConnection(nowMs = nowMs))
            assertEquals("中继", officialRelay.compactHeaderConnection(nowMs = nowMs))
            assertEquals("离线 · 2 小时", offlineWithTime.compactHeaderConnection(nowMs = nowMs))
            assertEquals("需要更新", needsUpdate.compactHeaderConnection(nowMs = nowMs))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `AppUiState 默认展示偏好与主机及项目折叠键语义符合三端规格`() {
        val state = AppUiState()
        assertEquals(HomeProjectLayout.COMPUTER, state.homeProjectLayout)
        assertEquals(HomeProjectStyle.DRILLDOWN, state.homeProjectStyle)
        assertEquals(HomeProjectSort.CUSTOM, state.homeProjectSort)
        assertTrue(state.homeShowEmptyProjects)
        assertNull(state.homeShowBots)
        assertTrue(state.hostOrder.isEmpty())
        assertTrue(state.homeFlatProjectOrder.isEmpty())

        val key = homeHostFoldKey("host-a")
        assertEquals("host:host-a", key)
        // 未记录时默认展开
        assertTrue(state.isHomeFoldOpen(key, defaultOpen = true))

        val collapsed = state.copy(homeFolds = mapOf(key to false))
        assertFalse(collapsed.isHomeFoldOpen(key, defaultOpen = true))
        assertTrue(collapsed.isHomeFoldOpen(homeHostFoldKey("host-b"), defaultOpen = true))

        // 项目折叠键与主机折叠键命名空间完全隔离
        val projectKey = homeProjectFoldKey("host-a", "/work/kettu")
        val noProjectKey = homeProjectFoldKey("host-a", null)
        assertEquals("project:host-a//work/kettu", projectKey)
        assertEquals("project:host-a/:none", noProjectKey)
    }

    @Test
    fun `首页分组与展示菜单新增双语词条正确翻译并处理单复数`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            assertEquals("按电脑分组", KettuStrings.t("By computer"))
            assertEquals("平铺列表", KettuStrings.t("Flat list"))
            assertEquals("项目列表", KettuStrings.t("Project list"))
            assertEquals("展开树", KettuStrings.t("Expandable tree"))
            assertEquals("折叠全部项目", KettuStrings.t("Collapse all projects"))
            assertEquals("展开全部项目", KettuStrings.t("Expand all projects"))
            assertEquals("打开项目", KettuStrings.t("Open project"))
            assertEquals("全部 18", KettuStrings.tf("All %lld", 18))
            assertEquals("排序方式", KettuStrings.t("Sort by"))
            assertEquals("最近活跃", KettuStrings.t("Recent activity"))
            assertEquals("显示空项目", KettuStrings.t("Show empty projects"))
            assertEquals("显示 Bots", KettuStrings.t("Show Bots"))
            assertEquals("全部展开", KettuStrings.t("Expand all"))
            assertEquals("全部折叠", KettuStrings.t("Collapse all"))
            assertEquals("与桌面同步", KettuStrings.t("Synced with desktop"))
            assertEquals("已隐藏 3 个空项目", KettuStrings.tf("%lld empty hidden", 3))
            assertEquals("折叠 Mason", KettuStrings.tf("Collapse %@", "Mason"))
            assertEquals("展开 Mason", KettuStrings.tf("Expand %@", "Mason"))
            assertEquals("仅显示 Mason", KettuStrings.tf("Show only %@", "Mason"))
            assertEquals("2 个项目暂无会话", KettuStrings.tf("^[%lld project](inflect: true) with no sessions", 2))
            assertEquals("4 个项目", KettuStrings.tf("^[%lld project](inflect: true)", 4))

            KettuStrings.currentLocale = "en"
            assertEquals("1 project with no sessions", KettuStrings.tf("^[%lld project](inflect: true) with no sessions", 1))
            assertEquals("3 projects with no sessions", KettuStrings.tf("^[%lld project](inflect: true) with no sessions", 3))
            assertEquals("1 project", KettuStrings.tf("^[%lld project](inflect: true)", 1))
            assertEquals("5 projects", KettuStrings.tf("^[%lld project](inflect: true)", 5))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }
}
