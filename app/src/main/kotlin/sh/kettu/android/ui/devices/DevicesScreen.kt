package sh.kettu.android.ui.devices

import androidx.compose.runtime.Composable
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.SessionRef
import sh.kettu.android.ui.live.SurfaceInitialFocus
import sh.kettu.android.ui.live.SurfacesPanelScreen

/**
 * Backward-compatible entry point for `SessionPanelKind.Devices` in `SecondaryRouteHost`.
 *
 * Delegates to the unified hi-fi `Terminals and devices` surface screen ([SurfacesPanelScreen])
 * focused on open devices.
 */
@Composable
fun DevicesPanelScreen(
    app: AppModel,
    host: HostModel,
    sessionRef: SessionRef,
    onBack: () -> Unit,
) {
    SurfacesPanelScreen(
        app = app,
        host = host,
        sessionRef = sessionRef,
        onBack = onBack,
        initialFocus = SurfaceInitialFocus.Device,
    )
}
