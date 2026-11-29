package sh.kettu.android.app

import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.model.RelayRegionStatus
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.OwnRelay
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayRegionService
import sh.kettu.kit.remote.RelayRegions
import sh.kettu.kit.remote.RelayUse
import java.util.Locale

/**
 * Unified relay region name resolution, active-region detection, and connection summary formatting.
 * Ensures every Android screen resolves signed relay regions consistently (including pinned bare-IP
 * regional nodes) and only falls back to host/IP:port for self-hosted or truly unknown relays.
 */
object RelayDisplay {

    private val generatedNodeIdRegex = Regex("^node-[a-f0-9]{6,}$", RegexOption.IGNORE_CASE)

    /** Lightweight projection of a host's connection state used for active-region calculation. */
    data class HostConnectionEntry(
        val linkVisual: HostLinkVisual,
        val reach: HostReach?,
        val ownRelay: String? = null,
        val isOwnRelay: Boolean = false,
    )

    /** Display model for one row in Connection -> Regions. */
    data class ConnectionRegionRow(
        val origin: String,
        val name: String,
        val pin: String?,
        val rtt: Int?,
        val inUse: Boolean,
    )

    /** Returns the active BCP-47 language tag aligned with KettuStrings' current display locale. */
    fun activeRegionLanguageTag(): String = when (KettuStrings.currentLocale) {
        "en" -> "en"
        "zh-CN", "zh-Hans", "zh" -> "zh-CN"
        "zh-TW", "zh-HK", "zh-MO", "zh-Hant" -> KettuStrings.currentLocale
        else -> {
            val sysTag = Locale.getDefault().toLanguageTag()
            if (KettuStrings.isChinese()) {
                sysTag.takeIf { it.lowercase(Locale.US).startsWith("zh") } ?: "zh-CN"
            } else {
                "en"
            }
        }
    }

    /** Returns whether [origin] refers to the main Kettu relay after origin normalization. */
    fun isMainRelayOrigin(origin: String, main: String = Relay.MAIN): Boolean {
        val normalizedOrigin = RelayRegions.normalizeOrigin(origin) ?: return false
        val normalizedMain = RelayRegions.normalizeOrigin(main) ?: main
        return normalizedOrigin == normalizedMain
    }

    /**
     * Resolves a relay origin or region ID against the verified signed regions [snapshot] for
     * [languageTag]. Falls back to host / `IP:port` (via [OwnRelay.name]) only when the relay is
     * self-hosted or cannot be matched to any known Kettu region.
     */
    fun resolveRelayRegionName(
        origin: String,
        snapshot: RelayRegionService.Snapshot,
        main: String = Relay.MAIN,
        regionHint: String? = null,
        languageTag: String = activeRegionLanguageTag(),
    ): String {
        val trimmedOrigin = origin.trim()
        val normalizedOrigin = RelayRegions.normalizeOrigin(trimmedOrigin)

        if (trimmedOrigin.equals("main", ignoreCase = true) ||
            (normalizedOrigin != null && isMainRelayOrigin(normalizedOrigin, main))
        ) {
            return KettuStrings.t("Main relay")
        }

        if (trimmedOrigin.isNotEmpty()) {
            snapshot.localizedNameFor(trimmedOrigin, languageTag)?.let { return it }
            snapshot.localizedNameById(trimmedOrigin, languageTag)?.let { return it }
        }

        val hint = regionHint?.trim()?.takeIf { it.isNotEmpty() }
        if (hint != null) {
            if (hint.equals("main", ignoreCase = true)) {
                return KettuStrings.t("Main relay")
            }
            snapshot.localizedNameById(hint, languageTag)?.let { return it }
            snapshot.findRegionByDefaultName(hint)?.let { return it.localizedName(languageTag) }
            if (isReadableRegionHint(hint)) {
                return hint
            }
        }

        if (normalizedOrigin != null) {
            val short = Relay.region(normalizedOrigin, main)
            if (short != null) {
                snapshot.localizedNameById(short, languageTag)?.let { return it }
                return KettuStrings.tf("Region %@", short.uppercase(Locale.US))
            }
            return OwnRelay.name(normalizedOrigin)
        }

        return OwnRelay.name(trimmedOrigin)
    }

    /**
     * Resolves the display label for one entry in Remote Access -> Relay status list.
     * Prefers localized names from the signed [snapshot] (by region ID or normalized URL), then
     * host-provided localized names on [region], and falls back to the raw region ID only if
     * unknown.
     */
    fun resolveRemoteAccessRegionName(
        region: RelayRegionStatus,
        snapshot: RelayRegionService.Snapshot,
        main: String = Relay.MAIN,
        languageTag: String = activeRegionLanguageTag(),
    ): String {
        val id = region.id.trim()
        val url = region.url.trim()

        if (id.equals("main", ignoreCase = true) || (url.isNotEmpty() && isMainRelayOrigin(url, main))) {
            return KettuStrings.t("Main relay")
        }
        if (id.isNotEmpty()) {
            snapshot.localizedNameById(id, languageTag)?.let { return it }
        }
        if (url.isNotEmpty()) {
            snapshot.localizedNameFor(url, languageTag)?.let { return it }
        }
        if (!region.name.isNullOrBlank() || region.names.isNotEmpty()) {
            val localized = RelayRegions.localizedName(
                fallback = region.name ?: id,
                names = region.names,
                languageTag = languageTag,
            )
            if (localized.isNotBlank()) return localized
        }
        if (id.isEmpty() && url.isNotEmpty()) {
            val normalizedUrl = RelayRegions.normalizeOrigin(url)
            val short = normalizedUrl?.let { Relay.region(it, main) }
            if (short != null) {
                return KettuStrings.tf("Region %@", short.uppercase(Locale.US))
            }
            return OwnRelay.name(normalizedUrl ?: url)
        }
        return id.ifEmpty { OwnRelay.name(url) }
    }

    /**
     * Collects canonical normalized origins of official Kettu relay regions currently carrying at
     * least one online host (including pinned bare-IP regions from the signed list, while strictly
     * excluding self-hosted relays).
     */
    fun activeOfficialRelayOrigins(
        hosts: List<HostConnectionEntry>,
        snapshot: RelayRegionService.Snapshot,
        main: String = Relay.MAIN,
    ): Set<String> {
        val result = LinkedHashSet<String>()
        for (entry in hosts) {
            if (entry.linkVisual != HostLinkVisual.Online) continue
            val reach = entry.reach as? HostReach.Relay ?: continue
            val regionHint = reach.region
            val isKnownOfficial = snapshot.isKnownOrigin(reach.origin) ||
                (
                    regionHint != null && (
                        snapshot.findRegionById(regionHint) != null ||
                            snapshot.findRegionByDefaultName(regionHint) != null
                        )
                    )
            if (!isKnownOfficial && (RelayUse.isOwnReach(reach.origin, regionHint, main) || entry.isOwnRelay)) {
                continue
            }
            val matched = snapshot.findRegionByOrigin(reach.origin)
                ?: reach.region?.let { hint ->
                    snapshot.findRegionById(hint) ?: snapshot.findRegionByDefaultName(hint)
                }
            val canonical = when {
                matched != null -> RelayRegions.normalizeOrigin(matched.origin) ?: matched.origin
                else -> RelayRegions.normalizeOrigin(reach.origin) ?: reach.origin.trim()
            }
            if (canonical.isNotEmpty()) {
                result.add(canonical)
            }
        }
        return result
    }

    /**
     * Builds the sorted rows for Connection -> Regions: active in-use regions appear first, then
     * standby regions ordered by lowest measured round-trip latency.
     */
    fun buildConnectionRegionRows(
        snapshot: RelayRegionService.Snapshot,
        inUseOrigins: Set<String>,
        liveMeasuredRtts: Map<String, Int?> = emptyMap(),
        main: String = Relay.MAIN,
        languageTag: String = activeRegionLanguageTag(),
    ): List<ConnectionRegionRow> {
        val normalizedMain = RelayRegions.normalizeOrigin(main) ?: main
        val normalizedInUse = inUseOrigins.mapTo(LinkedHashSet()) { origin ->
            snapshot.findRegionByOrigin(origin)?.origin?.let { RelayRegions.normalizeOrigin(it) ?: it }
                ?: RelayRegions.normalizeOrigin(origin)
                ?: origin.trim()
        }
        val normalizedLiveRtts = LinkedHashMap<String, Int?>()
        for ((orig, rtt) in liveMeasuredRtts) {
            val key = RelayRegions.normalizeOrigin(orig) ?: orig.trim()
            normalizedLiveRtts[key] = rtt
        }

        val base = if (snapshot.regions.isEmpty()) {
            listOf(
                ConnectionRegionRow(
                    origin = normalizedMain,
                    name = KettuStrings.t("Main relay"),
                    pin = null,
                    rtt = normalizedLiveRtts[normalizedMain] ?: snapshot.roundTripFor(normalizedMain),
                    inUse = normalizedMain in normalizedInUse,
                ),
            )
        } else {
            snapshot.regions.map { region ->
                val canonical = RelayRegions.normalizeOrigin(region.origin) ?: region.origin
                val label = if (isMainRelayOrigin(canonical, normalizedMain) || region.id.equals("main", ignoreCase = true)) {
                    KettuStrings.t("Main relay")
                } else {
                    region.localizedName(languageTag)
                }
                ConnectionRegionRow(
                    origin = canonical,
                    name = label,
                    pin = region.pin,
                    rtt = normalizedLiveRtts[canonical] ?: snapshot.roundTripFor(canonical),
                    inUse = canonical in normalizedInUse,
                )
            }
        }

        val seenOrigins = base.mapTo(HashSet()) { it.origin }
        val extraInUse = normalizedInUse
            .filter { it.isNotEmpty() && it !in seenOrigins }
            .map { orig ->
                val known = snapshot.findRegionByOrigin(orig)
                ConnectionRegionRow(
                    origin = orig,
                    name = resolveRelayRegionName(
                        origin = orig,
                        snapshot = snapshot,
                        main = normalizedMain,
                        languageTag = languageTag,
                    ),
                    pin = known?.pin,
                    rtt = normalizedLiveRtts[orig] ?: snapshot.roundTripFor(orig),
                    inUse = true,
                )
            }

        return (base + extraInUse).withIndex().sortedWith(
            compareByDescending<IndexedValue<ConnectionRegionRow>> { it.value.inUse }
                .thenBy { it.value.rtt ?: Int.MAX_VALUE }
                .thenBy { it.index },
        ).map { it.value }
    }

    /**
     * Compact host connection label used in You -> Computers and Connection -> Each computer now.
     * Examples: "Same network", "Relay · Shanghai" / "中继 · 上海", "Relay · Main relay" / "中继 · 主中继",
     * or "Relay · relay.example.com" for self-hosted / unknown relays.
     */
    fun formatHostReachShort(
        hostUi: HostUiState,
        snapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
        main: String = Relay.MAIN,
        languageTag: String = activeRegionLanguageTag(),
    ): String {
        if (hostUi.linkVisual != HostLinkVisual.Online && hostUi.isActivelyRestartingForUpdate()) {
            return KettuStrings.t("Installing update")
        }
        return when (hostUi.linkVisual) {
            HostLinkVisual.Online -> when (val r = hostUi.reach) {
                is HostReach.Direct -> KettuStrings.t("LAN")
                is HostReach.Relay -> {
                    val isOwnRoute = !snapshot.isKnownOrigin(r.origin) &&
                        RelayUse.isOwnReach(r.origin, r.region, main) &&
                        (hostUi.ownRelay != null || !hostUi.usesKettuRelay)
                    val targetName = if (isOwnRoute) {
                        OwnRelay.name(r.origin)
                    } else {
                        resolveRelayRegionName(
                            origin = r.origin,
                            snapshot = snapshot,
                            main = main,
                            regionHint = r.region,
                            languageTag = languageTag,
                        )
                    }
                    KettuStrings.tf("Relay · %@", targetName)
                }
                else -> KettuStrings.t("Online")
            }
            HostLinkVisual.Connecting -> KettuStrings.t("Connecting…")
            HostLinkVisual.Reconnecting -> KettuStrings.t("Reconnecting…")
            HostLinkVisual.Failed -> hostUi.displayNotice() ?: KettuStrings.t("Can't connect")
            HostLinkVisual.Offline -> hostUi.displayNotice() ?: KettuStrings.t("Offline")
        }
    }

    /**
     * Detailed host connection subtitle used in All Computers, Computer Dashboard, Host Switcher,
     * Home project headers, and Remote Access device rows.
     */
    fun formatHostReachLabel(
        hostUi: HostUiState,
        snapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
        main: String = Relay.MAIN,
        languageTag: String = activeRegionLanguageTag(),
    ): String {
        if (hostUi.linkVisual != HostLinkVisual.Online && hostUi.isActivelyRestartingForUpdate()) {
            return KettuStrings.t("Restarting to install update…")
        }
        return when (val r = hostUi.reach) {
            is HostReach.Direct -> KettuStrings.t("LAN")
            is HostReach.Relay -> {
                val isOwnRoute = !snapshot.isKnownOrigin(r.origin) &&
                    RelayUse.isOwnReach(r.origin, r.region, main) &&
                    (hostUi.ownRelay != null || !hostUi.usesKettuRelay)
                if (isOwnRoute) {
                    KettuStrings.tf("Through %@", OwnRelay.name(r.origin))
                } else if (isMainRelayOrigin(r.origin, main)) {
                    KettuStrings.t("Kettu relay")
                } else {
                    val resolved = resolveRelayRegionName(
                        origin = r.origin,
                        snapshot = snapshot,
                        main = main,
                        regionHint = r.region,
                        languageTag = languageTag,
                    )
                    KettuStrings.tf("Kettu relay · %@", resolved)
                }
            }
            is HostReach.Missed -> hostUi.displayNotice() ?: KettuStrings.t("Offline")
            null -> when (hostUi.linkVisual) {
                HostLinkVisual.Online -> KettuStrings.t("LAN")
                HostLinkVisual.Connecting -> KettuStrings.t("Connecting…")
                HostLinkVisual.Reconnecting -> KettuStrings.t("Reconnecting…")
                HostLinkVisual.Failed -> hostUi.displayNotice() ?: KettuStrings.t("Couldn't connect")
                HostLinkVisual.Offline -> hostUi.displayNotice() ?: KettuStrings.t("Offline")
            }
        }
    }

    /** Summary subtitle for the You -> Connection (Kettu relay) row. */
    fun formatRelaySummary(
        localMode: Boolean,
        relayEnabled: Boolean,
        signedIn: Boolean,
        inUseOrigins: Set<String>,
        snapshot: RelayRegionService.Snapshot,
        main: String = Relay.MAIN,
        languageTag: String = activeRegionLanguageTag(),
    ): String = when {
        localMode -> if (KettuStrings.isChinese()) "仅本地" else "Local only"
        !signedIn -> KettuStrings.t("Needs an account")
        !relayEnabled -> KettuStrings.t("Off")
        inUseOrigins.isNotEmpty() -> {
            val activeOrigin = inUseOrigins.first()
            val regionName = resolveRelayRegionName(
                origin = activeOrigin,
                snapshot = snapshot,
                main = main,
                languageTag = languageTag,
            )
            val rtt = snapshot.roundTripFor(activeOrigin)
            if (rtt != null) "$regionName · $rtt ms" else regionName
        }
        else -> KettuStrings.t("On")
    }

    private fun isReadableRegionHint(hint: String): Boolean {
        if (generatedNodeIdRegex.matches(hint)) return false
        if (hint.all { it.isDigit() }) return false
        if (RelayRegions.normalizeOrigin(hint) != null) return false
        return true
    }
}
