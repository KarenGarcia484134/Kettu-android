package sh.kettu.kit.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.doubleOrNull
import sh.kettu.kit.core.primOrNull

/** Quosparr can report dollar amounts as either JSON numbers or strings. */
object FlexibleDoubleSerializer : KSerializer<Double?> by Double.serializer().nullable {
    override fun deserialize(decoder: Decoder): Double? =
        (decoder as JsonDecoder).decodeJsonElement().primOrNull()?.doubleOrNull?.takeIf(Double::isFinite)
}

@Serializable
data class QuosparrQuotaWindow(
    val title: String = "",
    val windowMinutes: Int? = null,
    val source: String = "standard",
    val usedPercent: Double = 0.0,
    val remainingPercent: Double = 0.0,
    val resetsAt: String? = null,
    val valueText: String? = null,
)

@Serializable
data class QuosparrDailyTokens(
    val date: String = "",
    val tokens: Long = 0L,
)

@Serializable
data class QuosparrResetCredits(
    val availableCount: Int = 0,
    val expiringCount: Int = 0,
)

@Serializable
data class QuosparrProvider(
    val provider: String = "",
    val availability: String = "unavailable",
    val plan: String? = null,
    val updatedAt: String? = null,
    val quota: List<QuosparrQuotaWindow> = emptyList(),
    @Serializable(with = FlexibleDoubleSerializer::class)
    val balanceUSD: Double? = null,
    val balanceText: String? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val apiEquivalentCostUSD: Double? = null,
    val apiEquivalentCostPartial: Boolean = false,
    val tokenSource: String? = null,
    val dailyTokens: List<QuosparrDailyTokens> = emptyList(),
    val resetCredits: QuosparrResetCredits? = null,
)

@Serializable
data class QuosparrResetTodayEvent(
    val effectiveAt: String = "",
    val state: String = "",
    val reason: String = "",
)

@Serializable
data class QuosparrResetToday(
    val state: String = "unknown",
    val fetchedAt: String? = null,
    val lastSuccessfulCheckAt: String? = null,
    val timeline: List<QuosparrResetTodayEvent> = emptyList(),
)

@Serializable
data class QuosparrSnapshot(
    val generatedAt: String = "",
    val schemaVersion: Int = 1,
    val providers: List<QuosparrProvider> = emptyList(),
    val resetToday: QuosparrResetToday? = null,
)

@Serializable
data class QuosparrCostTotals(
    val totalTokens: Long = 0L,
    val uncachedInputTokens: Long = 0L,
    val cachedInputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val turns: Int = 0,
    val threads: Int = 0,
)

@Serializable
data class QuosparrCostRow(
    val name: String? = null,
    val date: String? = null,
    val totals: QuosparrCostTotals = QuosparrCostTotals(),
    @Serializable(with = FlexibleDoubleSerializer::class)
    val estimatedUSD: Double? = null,
    val unpricedTokens: Long? = null,
)

@Serializable
data class QuosparrCostWindow(
    val start: String = "",
    val duration: Double = 0.0,
)

@Serializable
data class QuosparrCostReport(
    val source: String? = null,
    val confidence: String? = null,
    val window: QuosparrCostWindow? = null,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val estimatedUSD: Double? = null,
    val unpricedTokens: Long? = null,
    val totals: QuosparrCostTotals = QuosparrCostTotals(),
    val dailyRows: List<QuosparrCostRow> = emptyList(),
    val modelRows: List<QuosparrCostRow> = emptyList(),
    val clientRows: List<QuosparrCostRow> = emptyList(),
    val calculatedAt: String? = null,
)

@Serializable
data class QuosparrReadResult(
    val snapshot: QuosparrSnapshot? = null,
    val cost: QuosparrCostReport? = null,
    val stale: Boolean = false,
    val canRefreshApp: Boolean = false,
    val refreshed: Boolean = false,
    val readAt: Long = 0L,
)
