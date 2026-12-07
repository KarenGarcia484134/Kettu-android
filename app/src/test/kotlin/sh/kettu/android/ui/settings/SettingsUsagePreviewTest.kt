package sh.kettu.android.ui.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.AgentAccount
import sh.kettu.kit.model.AgentProvider
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.HostPlanSnapshot
import sh.kettu.kit.model.PlanLimit
import sh.kettu.kit.model.PlanLimitDisplayMode

/**
 * 校验设置页「用量」行尾预览 [pickFullestPlanLimit] 在 Used / Left 展示模式以及 4 类一致性边界下的输出。
 */
class SettingsUsagePreviewTest {

    private fun withLocale(locale: String, block: () -> Unit) {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = locale
            block()
        } finally {
            KettuStrings.currentLocale = prev
        }
    }

    @Test
    fun `Used 与 Left 展示模式下正确格式化未过期、已达上限与已过期归零的限额预览`() {
        val now = 10_000.0
        val activeHost = listOf(
            HostPlanSnapshot(
                hostId = "h1",
                agents = listOf(
                    AgentStatus(
                        id = "claude-code",
                        name = "Claude Code",
                        state = "ready",
                        account = AgentAccount(kind = "account", label = "Claude Max", email = "a@b.c", tier = "Max"),
                        limits = listOf(
                            PlanLimit(
                                window = "five_hour",
                                label = "5-hour",
                                usedPercent = 72.4,
                                resetsAt = 20_000.0,
                                state = PlanLimit.State.OK,
                                observedAt = 9_000.0,
                            ),
                        ),
                    ),
                ),
            ),
        )

        withLocale("en") {
            val used = pickFullestPlanLimit(activeHost, PlanLimitDisplayMode.USED, nowMs = now)
            assertNotNull(used)
            assertEquals(0.72f, used!!.ratio, 1e-5f)
            assertEquals("72% · Max", used.label)
            assertFalse(used.showRemaining)

            val left = pickFullestPlanLimit(activeHost, PlanLimitDisplayMode.LEFT, nowMs = now)
            assertNotNull(left)
            assertEquals(0.72f, left!!.ratio, 1e-5f)
            assertEquals("28% left · Max", left.label)
            assertTrue(left.showRemaining)
        }

        // 时间推进到重置点之后：自动归零为 0%（Left 模式为 100% left）
        withLocale("en") {
            val afterResetUsed = pickFullestPlanLimit(activeHost, PlanLimitDisplayMode.USED, nowMs = 25_000.0)
            assertEquals(0f, afterResetUsed!!.ratio, 1e-5f)
            assertEquals("0% · Max", afterResetUsed.label)

            val afterResetLeft = pickFullestPlanLimit(activeHost, PlanLimitDisplayMode.LEFT, nowMs = 25_000.0)
            assertEquals(0f, afterResetLeft!!.ratio, 1e-5f)
            assertEquals("100% left · Max", afterResetLeft.label)
        }

        // 未过期且 state == REACHED（即便 usedPercent 为 98.0）应按 100% 已用 / 0% 剩余展示
        val reachedHost = listOf(
            HostPlanSnapshot(
                hostId = "h1",
                agents = listOf(
                    AgentStatus(
                        id = "codex",
                        name = "Codex",
                        state = "ready",
                        account = AgentAccount(kind = "account", label = "ChatGPT Pro", email = "a@b.c", tier = "Pro"),
                        limits = listOf(
                            PlanLimit(
                                window = "five_hour",
                                label = "5-hour",
                                usedPercent = 98.0,
                                resetsAt = 20_000.0,
                                state = PlanLimit.State.REACHED,
                                observedAt = 9_500.0,
                            ),
                        ),
                    ),
                ),
            ),
        )
        withLocale("en") {
            val usedReached = pickFullestPlanLimit(reachedHost, PlanLimitDisplayMode.USED, nowMs = now)
            assertEquals(1.0f, usedReached!!.ratio, 1e-5f)
            assertEquals("100% · Pro", usedReached.label)

            val leftReached = pickFullestPlanLimit(reachedHost, PlanLimitDisplayMode.LEFT, nowMs = now)
            assertEquals(1.0f, leftReached!!.ratio, 1e-5f)
            assertEquals("0% left · Pro", leftReached.label)
        }
    }

    @Test
    fun `设置页预览与用量页同口径：遵循 hostFilter、PlanReadings、listedAgents、供应商限额及 null 过滤`() {
        val now = 10_000.0
        val hosts = listOf(
            HostPlanSnapshot(
                hostId = "host-offline-stale",
                agents = listOf(
                    AgentStatus(
                        id = "claude-code",
                        name = "Claude Code",
                        state = "ready",
                        account = AgentAccount(kind = "account", label = "Claude Max", email = "u@kettu.sh", tier = "Max"),
                        limits = listOf(
                            PlanLimit(
                                window = "five_hour",
                                label = "5-hour",
                                usedPercent = 95.0,
                                resetsAt = 20_000.0,
                                state = PlanLimit.State.OK,
                                observedAt = 1_000.0,
                            ),
                        ),
                    ),
                    AgentStatus(
                        id = "disabled-cli",
                        name = "Disabled",
                        state = "ready",
                        disabled = true,
                        limits = listOf(
                            PlanLimit(window = "five_hour", label = "5-hour", usedPercent = 99.0, resetsAt = 20_000.0),
                        ),
                    ),
                ),
            ),
            HostPlanSnapshot(
                hostId = "host-online-fresh",
                agents = listOf(
                    AgentStatus(
                        id = "claude-code",
                        name = "Claude Code",
                        state = "ready",
                        account = AgentAccount(kind = "account", label = "Claude Max", email = "u@kettu.sh", tier = "Max"),
                        limits = listOf(
                            PlanLimit(
                                window = "five_hour",
                                label = "5-hour",
                                usedPercent = 20.0,
                                resetsAt = 20_000.0,
                                state = PlanLimit.State.OK,
                                observedAt = 8_000.0,
                            ),
                        ),
                    ),
                    AgentStatus(
                        id = "opencode",
                        name = "OpenCode",
                        state = "ready",
                        providers = listOf(
                            AgentProvider(
                                id = "openrouter",
                                name = "OpenRouter",
                                usage = AgentProvider.Usage(
                                    state = "ready",
                                    limits = listOf(
                                        PlanLimit(
                                            window = "monthly",
                                            label = "Monthly",
                                            usedPercent = 65.0,
                                            resetsAt = 50_000.0,
                                        ),
                                    ),
                                    observedAt = 8_500.0,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            HostPlanSnapshot(
                hostId = "host-null-only",
                agents = listOf(
                    AgentStatus(
                        id = "mystery",
                        name = "Mystery",
                        state = "ready",
                        limits = listOf(PlanLimit(window = "five_hour", label = "5-hour", usedPercent = null)),
                    ),
                ),
            ),
        )

        withLocale("en") {
            // 未筛选主机：同账号取最新 20%，供应商 65% 胜出（旧主机 95% 与禁用 Agent 99% 均被排除）
            val all = pickFullestPlanLimit(hosts, PlanLimitDisplayMode.USED, nowMs = now, hostFilter = null)
            assertEquals("65% · OpenRouter", all?.label)
            assertEquals(0.65f, all!!.ratio, 1e-5f)

            // 筛选仅含 usedPercent == null 的主机时返回 null
            assertNull(pickFullestPlanLimit(hosts, PlanLimitDisplayMode.USED, nowMs = now, hostFilter = "host-null-only"))

            // 筛选单台旧主机时仅按该主机数据返回 95%（并过滤掉 disabled 99%）
            val single = pickFullestPlanLimit(hosts, PlanLimitDisplayMode.USED, nowMs = now, hostFilter = "host-offline-stale")
            assertEquals("95% · Max", single?.label)
        }
    }
}
