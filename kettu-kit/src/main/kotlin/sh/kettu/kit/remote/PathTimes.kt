package sh.kettu.kit.remote

/**
 * 参与路径评分排名的一条路由引用（唯一键 + 是否经由中继）。
 */
data class PathRef(
    val key: String,
    val relay: Boolean,
) {
    constructor(reach: HostReach) : this(key = reach.pathKey, relay = reach.isRelay)
}

/**
 * 主机各候选路径的往返时延与近期失败记录，以及智能选路/换路决策算法（对照 iOS `PathTimes.swift` 与主机端 `paths.ts`）：
 * - 每条路径取最近 5 次 RTT 样本的中位数作为基准延迟；
 * - 10 分钟窗口内每次失败使评分翻倍（最多翻倍 3 次，即 8x）；
 * - 直连路径享有 `1.2x` 优先系数（与中继接近时优先走直连）；
 * - 非故障状态下，仅当最佳候选路径延迟 `<= 当前路径 * 0.7` 时才触发切换，防止抖动；
 * - 当前路径单次 ping 超过其中位数 `2.0x` 时触发重新测速比较。
 */
class PathTimes(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val times = HashMap<String, ArrayDeque<Double>>()
    private val failures = HashMap<String, MutableList<Long>>()

    /** 记录一条路径的一次往返耗时（毫秒）；若本次明显慢于之前中位数的 2 倍返回 true。 */
    fun sample(key: String, rttMs: Double): Boolean {
        if (!rttMs.isFinite() || rttMs < 0.0) return false
        val before = rtt(key)
        val kept = times.getOrPut(key) { ArrayDeque(SAMPLES) }
        kept.addLast(rttMs)
        if (kept.size > SAMPLES) kept.removeFirst()
        return before != null && rttMs > before * SLOW_RATIO
    }

    /** 记录路径失败或超时。 */
    fun failed(key: String, atMs: Long = nowMs()) {
        val kept = recentFailures(key, atMs).toMutableList()
        kept.add(atMs)
        failures[key] = kept
    }

    /** 返回路径最近样本的中位数（毫秒），无样本返回 null。 */
    fun rtt(key: String): Double? {
        val kept = times[key]
        if (kept.isNullOrEmpty()) return null
        val sorted = kept.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    /** 计算路径综合评分（越小越优），尚无 RTT 样本时返回 null。 */
    fun score(path: PathRef, atMs: Long = nowMs()): Double? {
        val base = rtt(path.key) ?: return null
        val doublings = minOf(MAX_DOUBLINGS, recentFailures(path.key, atMs).size)
        val penalized = base * (1 shl doublings).toDouble()
        return if (path.relay) penalized else penalized / NO_RELAY_MARGIN
    }

    /** 按评分从优到劣排序路径；尚无评分的排在末尾并保留原顺序。 */
    fun rank(paths: List<PathRef>, atMs: Long = nowMs()): List<PathRef> {
        data class Entry(val path: PathRef, val order: Int, val score: Double?)
        return paths.mapIndexed { order, path -> Entry(path, order, score(path, atMs)) }
            .sortedWith { a, b ->
                when {
                    a.score != null && b.score != null && a.score != b.score -> a.score.compareTo(b.score)
                    a.score == null && b.score != null -> 1
                    a.score != null && b.score == null -> -1
                    else -> a.order.compareTo(b.order)
                }
            }
            .map { it.path }
    }

    /** 判断是否应从 [current] 切换至 [best]：当前路径故障时立即切换，否则需明显更快（`<= 0.7x`）。 */
    fun shouldMove(from: PathRef, to: PathRef, failing: Boolean): Boolean {
        if (to.key == from.key) return false
        if (failing) return true
        val toRtt = rtt(to.key) ?: return false
        val fromRtt = rtt(from.key) ?: return true
        return toRtt <= fromRtt * MOVE_RATIO
    }

    private fun recentFailures(key: String, atMs: Long): List<Long> =
        (failures[key] ?: emptyList()).filter { atMs - it < FAILURE_WINDOW_MS }

    companion object {
        const val SAMPLES: Int = 5
        const val FAILURE_WINDOW_MS: Long = 600_000L
        const val MAX_DOUBLINGS: Int = 3
        const val NO_RELAY_MARGIN: Double = 1.2
        const val MOVE_RATIO: Double = 0.7
        const val SLOW_RATIO: Double = 2.0
        /** 单次保活 ping 变慢触发路径对比的最小冷却间隔（2 分钟，对齐 connection.md 与 paths.ts）。 */
        const val SLOW_COMPARE_GAP_MS: Long = 120_000L

        /**
         * 计算因单次慢 ping 请求路径对比时需要等待的冷却延迟（毫秒）：
         * 距上次对比未满 [gapMs] 时延迟到满 [gapMs] 再比，否则立即（0 ms）可比。
         */
        fun slowCompareDelayMs(
            lastCompareAtMs: Long?,
            nowMs: Long,
            gapMs: Long = SLOW_COMPARE_GAP_MS,
        ): Long {
            val last = lastCompareAtMs ?: return 0L
            return maxOf(0L, last + gapMs - nowMs)
        }
    }
}
