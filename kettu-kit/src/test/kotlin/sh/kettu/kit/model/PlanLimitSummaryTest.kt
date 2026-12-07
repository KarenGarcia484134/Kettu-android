package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 覆盖设置页「用量」行尾预览与用量详情页共享套餐限额汇总口径的全部 4 处核心一致性场景：
 * 1. 已过重置时间（`isStale(now)`）的窗口按 `cardWindows(now)` 归零；
 * 2. 多主机同订阅账号通过 `PlanReadings` 仅取最新 `limitsReadAt` 读数；
 * 3. 严格遵守 `hostFilter` 主机筛选；
 * 4. 使用 `listedAgents()` 过滤未启用智能体、纳入 `agent.providers` 供应商限额、且忽略 `usedPercent == null`。
 */
class PlanLimitSummaryTest {

    private fun limit(
        window: String = "five_hour",
        label: String = "5-hour",
        usedPercent: Double? = 50.0,
        resetsAt: Double? = 10_000.0,
        state: PlanLimit.State = PlanLimit.State.OK,
        observedAt: Double = 1_000.0,
    ) = PlanLimit(
        window = window,
        label = label,
        usedPercent = usedPercent,
        resetsAt = resetsAt,
        state = state,
        observedAt = observedAt,
    )

    private fun agent(
        id: String,
        name: String,
        limits: List<PlanLimit> = emptyList(),
        email: String? = null,
        tier: String? = null,
        accountLabel: String = "Claude Max",
        registered: Boolean? = true,
        disabled: Boolean? = false,
        providers: List<AgentProvider>? = null,
    ) = AgentStatus(
        id = id,
        name = name,
        state = "ready",
        account = if (email != null || tier != null) {
            AgentAccount(kind = "account", label = accountLabel, email = email, tier = tier)
        } else {
            null
        },
        limits = limits,
        registered = registered,
        disabled = disabled,
        providers = providers,
    )

    @Test
    fun `过期窗口按 isStale 归零，不再压过未过期的其他限额窗口`() {
        val now = 20_000.0
        val staleReached = limit(
            window = "five_hour",
            usedPercent = 100.0,
            resetsAt = 15_000.0,
            state = PlanLimit.State.REACHED,
        )
        val activeWindow = limit(
            window = "seven_day",
            label = "Weekly",
            usedPercent = 42.0,
            resetsAt = 30_000.0,
            state = PlanLimit.State.OK,
        )
        val hosts = listOf(
            HostPlanSnapshot(
                hostId = "h1",
                agents = listOf(
                    agent(id = "claude-code", name = "Claude Code", tier = "Max", limits = listOf(staleReached)),
                    agent(id = "codex", name = "Codex", tier = "Pro", limits = listOf(activeWindow)),
                ),
            ),
        )

        val picked = pickFullestPlanLimit(hosts = hosts, nowMs = now)
        assertNotNull(picked)
        assertEquals("Pro", picked!!.label)
        assertEquals(42, picked.window.percent)
        assertFalse(picked.window.reached)

        // 当仅剩已过期窗口时，应与用量页一致归零为 0% 且 reached = false
        val onlyStale = pickFullestPlanLimit(
            hosts = listOf(
                HostPlanSnapshot(
                    hostId = "h1",
                    agents = listOf(agent(id = "claude-code", name = "Claude Code", tier = "Max", limits = listOf(staleReached))),
                ),
            ),
            nowMs = now,
        )
        assertNotNull(onlyStale)
        assertEquals(0, onlyStale!!.window.percent)
        assertFalse(onlyStale.window.reached)
        assertEquals(PlanLimitLevel.OK, onlyStale.window.level)
    }

    @Test
    fun `多主机同订阅账号通过 PlanReadings 取最新 limitsReadAt 读数，忽略旧主机历史峰值`() {
        val now = 5_000.0
        val olderOfflineHost = HostPlanSnapshot(
            hostId = "host-old",
            agents = listOf(
                agent(
                    id = "claude-code",
                    name = "Claude Code",
                    email = "ada@example.com",
                    tier = "Max",
                    limits = listOf(limit(usedPercent = 96.0, resetsAt = 20_000.0, observedAt = 1_000.0)),
                ),
            ),
        )
        val newerOnlineHost = HostPlanSnapshot(
            hostId = "host-new",
            agents = listOf(
                agent(
                    id = "claude-code",
                    name = "Claude Code",
                    email = "ADA@example.com",
                    tier = "Max",
                    limits = listOf(limit(usedPercent = 18.0, resetsAt = 20_000.0, observedAt = 4_000.0)),
                ),
            ),
        )

        val hosts = listOf(olderOfflineHost, newerOnlineHost)
        val sources = summarizePlanLimitSources(hosts)
        assertEquals(1, sources.size)
        assertEquals("host-new", sources.single().primaryHostId)
        assertEquals(18.0, sources.single().limits.single().usedPercent)

        val picked = pickFullestPlanLimit(hosts = hosts, nowMs = now)
        assertNotNull(picked)
        assertEquals("Max", picked!!.label)
        assertEquals(18, picked.window.percent)
    }

    @Test
    fun `严格遵守 hostFilter 主机筛选范围`() {
        val now = 5_000.0
        val hosts = listOf(
            HostPlanSnapshot(
                hostId = "host-a",
                agents = listOf(
                    agent(id = "claude-code", name = "Claude Code", tier = "Max", limits = listOf(limit(usedPercent = 25.0))),
                ),
            ),
            HostPlanSnapshot(
                hostId = "host-b",
                agents = listOf(
                    agent(id = "codex", name = "Codex", tier = "Plus", limits = listOf(limit(usedPercent = 88.0))),
                ),
            ),
        )

        val allPicked = pickFullestPlanLimit(hosts = hosts, nowMs = now, hostFilter = null)
        assertEquals("Plus", allPicked?.label)
        assertEquals(88, allPicked?.window?.percent)

        val filteredPicked = pickFullestPlanLimit(hosts = hosts, nowMs = now, hostFilter = "host-a")
        assertEquals("Max", filteredPicked?.label)
        assertEquals(25, filteredPicked?.window?.percent)

        assertNull(pickFullestPlanLimit(hosts = hosts, nowMs = now, hostFilter = "host-missing"))
    }

    @Test
    fun `过滤未启用 Agent、纳入就绪供应商限额、且忽略 usedPercent 为 null 的窗口`() {
        val now = 5_000.0
        val disabledAgent = agent(
            id = "disabled-agent",
            name = "Disabled",
            limits = listOf(limit(usedPercent = 99.0)),
            disabled = true,
        )
        val unregisteredAgent = agent(
            id = "unregistered-agent",
            name = "Unregistered",
            limits = listOf(limit(usedPercent = 95.0)),
            registered = false,
        )
        val nullOnlyAgent = agent(
            id = "null-limit-agent",
            name = "Unknown",
            limits = listOf(limit(usedPercent = null, state = PlanLimit.State.OK)),
        )
        val openCodeWithProviders = agent(
            id = "opencode",
            name = "OpenCode",
            limits = emptyList(),
            providers = listOf(
                AgentProvider(
                    id = "err-provider",
                    name = "BrokenProvider",
                    usage = AgentProvider.Usage(
                        state = "error",
                        limits = listOf(limit(usedPercent = 100.0, state = PlanLimit.State.REACHED)),
                    ),
                ),
                AgentProvider(
                    id = "anthropic",
                    name = "Anthropic",
                    usage = AgentProvider.Usage(
                        state = "ready",
                        limits = listOf(limit(usedPercent = 73.0)),
                        observedAt = 4_500.0,
                    ),
                ),
            ),
        )

        // 仅含未启用与 usedPercent == null 的智能体时，应返回 null 而非虚假的 0%
        assertNull(
            pickFullestPlanLimit(
                hosts = listOf(HostPlanSnapshot("h1", listOf(disabledAgent, unregisteredAgent, nullOnlyAgent))),
                nowMs = now,
            ),
        )

        // 加入带 ready 供应商的 OpenCode 后，能准确命中供应商限额且忽略 error 状态的供应商
        val picked = pickFullestPlanLimit(
            hosts = listOf(
                HostPlanSnapshot(
                    "h1",
                    listOf(disabledAgent, unregisteredAgent, nullOnlyAgent, openCodeWithProviders),
                ),
            ),
            nowMs = now,
        )
        assertNotNull(picked)
        assertEquals("Anthropic", picked!!.label)
        assertEquals(73, picked.window.percent)
        assertTrue(summarizePlanLimitSources(listOf(HostPlanSnapshot("h1", listOf(openCodeWithProviders)))).any { it.title == "Anthropic" })
    }
}
