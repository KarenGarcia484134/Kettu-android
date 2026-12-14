package sh.kettu.android.ui.remotedesktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuSectionHeader
import sh.kettu.android.ui.common.KettuTag
import sh.kettu.android.ui.hosts.HostNavRow
import sh.kettu.kit.model.RemoteDesktopEvent
import sh.kettu.kit.model.RemoteDesktopHostStatus

/**
 * Queries `remoteDesktop.status` when the host is online and stays subscribed to live
 * `remoteDesktop.status` updates. Returns `null` for older hosts or offline hosts so
 * callers hide the entry cleanly on unsupported/headless daemons.
 */
@Composable
internal fun rememberRemoteDesktopStatus(
    host: HostModel,
    online: Boolean,
): RemoteDesktopHostStatus? {
    var status by remember(host.id) { mutableStateOf<RemoteDesktopHostStatus?>(null) }

    LaunchedEffect(host.id, online) {
        if (!online) return@LaunchedEffect
        runCatching { host.remoteDesktop.status() }
            .onSuccess { status = it }
    }

    LaunchedEffect(host.id) {
        host.remoteDesktop.events.collect { ev ->
            if (ev is RemoteDesktopEvent.Status) {
                status = ev.status
            }
        }
    }

    return status
}

/** Formats a clear, host-specific explanation when Remote Desktop needs local setup on the computer. */
internal fun remoteDesktopSetupExplanation(
    status: RemoteDesktopHostStatus,
    hostName: String,
): String = when {
    !status.installed -> KettuStrings.tf(
        "Install and turn on Remote Desktop in Settings on %@. For security, it can only be enabled on the computer.",
        hostName,
    )
    !status.enabled -> KettuStrings.tf(
        "Turn on Remote Desktop in Settings › Remote access on %@. Remote devices cannot enable it.",
        hostName,
    )
    !status.permissionsReady -> {
        val missing = buildList {
            if (!status.permissions.screenRecording) add(KettuStrings.t("Screen Recording"))
            if (!status.permissions.accessibility) add(KettuStrings.t("Accessibility"))
        }.joinToString(" & ")
        if (missing.isNotEmpty()) {
            KettuStrings.tf(
                "Grant %@ permission in System Settings on %@ to start Remote Desktop.",
                missing,
                hostName,
            )
        } else {
            KettuStrings.tf(
                "Grant desktop capture and input permissions on %@ to start Remote Desktop.",
                hostName,
            )
        }
    }
    else -> ""
}

/** Compact row entry for host detail screens (`HostDashboardScreen`). */
@Composable
internal fun RemoteDesktopHostNavEntry(
    status: RemoteDesktopHostStatus,
    hostName: String,
    online: Boolean,
    onOpenViewer: () -> Unit,
) {
    if (!status.supported) return
    val colors = Palette.colors
    var showHint by remember(status.isReady) { mutableStateOf(!status.isReady) }

    val readySubtitle = remember(status) {
        val controller = status.activeController?.deviceName?.takeIf { it.isNotBlank() }
        val primaryDisplay = status.displays.firstOrNull { it.primary } ?: status.displays.firstOrNull()
        when {
            controller != null -> KettuStrings.tf("%@ is controlling", controller)
            status.displays.size > 1 -> KettuStrings.tf("%lld displays ready", status.displays.size)
            primaryDisplay != null && primaryDisplay.width > 0 && primaryDisplay.height > 0 ->
                "${primaryDisplay.width} × ${primaryDisplay.height}"
            else -> KettuStrings.t("View and control desktop screen")
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        HostNavRow(
            title = KettuStrings.t("Remote desktop"),
            subtitle = if (status.isReady) readySubtitle else null,
            icon = KettuIcon.Computer,
            iconTint = if (status.isReady) colors.control else colors.warning,
            tagText = if (status.isReady) {
                if (status.viewerCount > 0) KettuStrings.t("Live") else null
            } else {
                KettuStrings.t("Enable on computer")
            },
            tagColor = if (status.isReady) colors.success else colors.warning,
            tagBg = if (status.isReady) colors.successTint else colors.warningTint,
            enabled = online,
            showChevron = status.isReady,
            onClick = {
                if (status.isReady) {
                    onOpenViewer()
                } else {
                    showHint = !showHint
                }
            },
        )
        if (!status.isReady && showHint) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.warningTint)
                    .border(0.5.dp, colors.warning.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.Shield, size = 15.dp, tint = colors.warning)
                Text(
                    text = remoteDesktopSetupExplanation(status, hostName),
                    style = KettuType.facts,
                    color = colors.ink2,
                )
            }
        }
    }
}

/** Dedicated Remote Desktop status & launch section for `HostRemoteAccessPage`. */
@Composable
internal fun RemoteDesktopSettingsSection(
    status: RemoteDesktopHostStatus,
    hostName: String,
    online: Boolean,
    onOpenViewer: () -> Unit,
) {
    if (!status.supported) return
    val colors = Palette.colors

    Column(modifier = Modifier.fillMaxWidth()) {
        KettuSectionHeader(title = KettuStrings.t("Remote desktop"))
        Spacer(Modifier.height(4.dp))
        KettuCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KettuIconView(
                    icon = KettuIcon.Computer,
                    size = 20.dp,
                    tint = if (status.isReady) colors.control else colors.warning,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = KettuStrings.t("Remote desktop"),
                        style = KettuType.rowTitle,
                        color = colors.ink,
                    )
                    Text(
                        text = if (status.isReady) {
                            val count = status.displays.size
                            if (count > 1) {
                                KettuStrings.tf("%lld displays available · H.264 stream", count)
                            } else {
                                KettuStrings.t("View and control this computer’s screen")
                            }
                        } else {
                            KettuStrings.t("Must be turned on locally on this computer")
                        },
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                }
                KettuTag(
                    text = if (status.isReady) {
                        KettuStrings.t("Ready")
                    } else {
                        KettuStrings.t("Enable on computer")
                    },
                    color = if (status.isReady) colors.success else colors.warning,
                    background = if (status.isReady) colors.successTint else colors.warningTint,
                )
            }

            Spacer(Modifier.height(10.dp))

            if (status.isReady) {
                KettuButton(
                    text = KettuStrings.t("Open Remote Desktop"),
                    icon = KettuIcon.Computer,
                    enabled = online,
                    onClick = onOpenViewer,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.warningTint)
                        .border(0.5.dp, colors.warning.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Alert, size = 16.dp, tint = colors.warning)
                    Text(
                        text = remoteDesktopSetupExplanation(status, hostName),
                        style = KettuType.facts,
                        color = colors.ink2,
                    )
                }
            }
        }
    }
}
