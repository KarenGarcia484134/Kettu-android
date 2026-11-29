package sh.kettu.android.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MainActivity
import java.io.File

/** 写入本地供桌面小组件读取的轻量快照（对应 iOS AppGroup UsageSnapshot / SessionsSnapshot）。 */
@Serializable
data class WidgetPlanSnapshot(
    val updatedAt: String = "",
    val accounts: List<WidgetPlanAccount> = emptyList(),
)

@Serializable
data class WidgetPlanAccount(
    val name: String,
    val plan: String = "",
    val windowLabel: String,
    val percent: Int,
    val resetText: String = "",
)

@Serializable
data class WidgetSessionsSnapshot(
    val waitingCount: Int = 0,
    val runningCount: Int = 0,
    val topSessions: List<WidgetSessionItem> = emptyList(),
)

@Serializable
data class WidgetSessionItem(
    val title: String,
    val hostName: String,
    val waiting: Boolean = false,
    val running: Boolean = false,
)

/** 负责将主 App 的最新限额与会话摘要持久化，并刷新所有桌面小组件。 */
object WidgetSnapshotStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun planFile(context: Context) = File(context.filesDir, "widget_plan_snapshot.json")
    private fun sessionsFile(context: Context) = File(context.filesDir, "widget_sessions_snapshot.json")

    suspend fun savePlan(context: Context, snapshot: WidgetPlanSnapshot) {
        runCatching { planFile(context).writeText(json.encodeToString(snapshot)) }
        runCatching { PlanLimitsWidget().updateAll(context) }
    }

    fun readPlan(context: Context): WidgetPlanSnapshot {
        return runCatching {
            val file = planFile(context)
            if (file.exists()) json.decodeFromString<WidgetPlanSnapshot>(file.readText())
            else WidgetPlanSnapshot()
        }.getOrDefault(WidgetPlanSnapshot())
    }

    suspend fun saveSessions(context: Context, snapshot: WidgetSessionsSnapshot) {
        runCatching { sessionsFile(context).writeText(json.encodeToString(snapshot)) }
        runCatching { SessionsWidget().updateAll(context) }
    }

    fun readSessions(context: Context): WidgetSessionsSnapshot {
        return runCatching {
            val file = sessionsFile(context)
            if (file.exists()) json.decodeFromString<WidgetSessionsSnapshot>(file.readText())
            else WidgetSessionsSnapshot()
        }.getOrDefault(WidgetSessionsSnapshot())
    }
}

/** 套餐限额桌面小组件（展示各账号最紧的限额百分比、颜色分档与重置时间）。 */
class PlanLimitsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetSnapshotStore.readPlan(context)
        provideContent {
            PlanLimitsWidgetContent(snapshot)
        }
    }
}

@Composable
private fun PlanLimitsWidgetContent(snapshot: WidgetPlanSnapshot) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFFFFFFFF)))
            .cornerRadius(16.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(14.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = KettuStrings.t("Kettu · Plan limits"),
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ColorProvider(Color(0xFF6E6E6E))),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        if (snapshot.accounts.isEmpty()) {
            Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = KettuStrings.t("Open Kettu to sync limits"),
                    style = TextStyle(fontSize = 13.sp, color = ColorProvider(Color(0xFF9A9A9A))),
                )
            }
        } else {
            snapshot.accounts.take(3).forEach { acct ->
                val pctColor = when {
                    acct.percent >= 90 -> Color(0xFFDC3F3A)
                    acct.percent >= 70 -> Color(0xFFD4A017)
                    else -> Color(0xFF2A78D6)
                }
                Row(
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = acct.name,
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ColorProvider(Color(0xFF1F1F1F))),
                            maxLines = 1,
                        )
                        Text(
                            text = listOfNotNull(acct.windowLabel, acct.resetText.takeIf { it.isNotBlank() }).joinToString(" · "),
                            style = TextStyle(fontSize = 11.sp, color = ColorProvider(Color(0xFF6E6E6E))),
                            maxLines = 1,
                        )
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Text(
                        text = "${acct.percent}%",
                        style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ColorProvider(pctColor)),
                    )
                }
            }
        }
    }
}

class PlanLimitsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlanLimitsWidget()
}

/** 会话桌面小组件（展示待处理请求数、在跑会话数及最前面两条会话）。 */
class SessionsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetSnapshotStore.readSessions(context)
        provideContent {
            SessionsWidgetContent(snapshot)
        }
    }
}

@Composable
private fun SessionsWidgetContent(snapshot: WidgetSessionsSnapshot) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFFFFFFFF)))
            .cornerRadius(16.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(14.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Kettu",
                style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ColorProvider(Color(0xFF1F1F1F))),
            )
            Spacer(GlanceModifier.width(10.dp))
            if (snapshot.waitingCount > 0) {
                Text(
                    text = KettuStrings.tf("%lld waiting", snapshot.waitingCount),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ColorProvider(Color(0xFFC2410C))),
                )
                Spacer(GlanceModifier.width(8.dp))
            }
            Text(
                text = KettuStrings.tf("%lld running", snapshot.runningCount),
                style = TextStyle(fontSize = 12.sp, color = ColorProvider(Color(0xFF5C5C5C))),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        if (snapshot.topSessions.isEmpty()) {
            Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Text(
                    text = KettuStrings.t("All quiet across your computers"),
                    style = TextStyle(fontSize = 13.sp, color = ColorProvider(Color(0xFF9A9A9A))),
                )
            }
        } else {
            snapshot.topSessions.take(2).forEach { item ->
                val dot = if (item.waiting) "● " else if (item.running) "◌ " else ""
                val dotColor = if (item.waiting) Color(0xFFFA5615) else Color(0xFF1F1F1F)
                Column(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(
                        text = "$dot${item.title}",
                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ColorProvider(dotColor)),
                        maxLines = 1,
                    )
                    Text(
                        text = item.hostName,
                        style = TextStyle(fontSize = 11.sp, color = ColorProvider(Color(0xFF6E6E6E))),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

class SessionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SessionsWidget()
}
