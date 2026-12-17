package sh.kettu.android.theme

import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import sh.kettu.android.R
import sh.kettu.android.system.KettuAppIcon
import sh.kettu.android.ui.common.KettuPressIndication
import sh.kettu.kit.model.KettuColorModePolicy
import sh.kettu.kit.model.KettuColorModePreference
import sh.kettu.kit.model.KettuResolvedRadii

/** In-app appearance mode (follow system, light, or dark). */
enum class AppearanceMode(val key: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    fun toPolicyPreference(): KettuColorModePreference = when (this) {
        System -> KettuColorModePreference.SYSTEM
        Light -> KettuColorModePreference.LIGHT
        Dark -> KettuColorModePreference.DARK
    }

    companion object {
        fun fromKey(key: String?): AppearanceMode = entries.firstOrNull { it.key == key } ?: System
    }
}

/** Seven-step text scale presets matching Appearance settings (`null` follows the system). */
enum class TextSizeStep(val index: Int, val scale: Float, val label: String) {
    XSmall(0, 0.85f, "Extra Small"),
    Small(1, 0.92f, "Small"),
    Medium(2, 0.96f, "Medium"),
    Large(3, 1.00f, "Large"),
    XLarge(4, 1.08f, "Extra Large"),
    XXLarge(5, 1.18f, "XX Large"),
    XXXLarge(6, 1.30f, "XXX Large");

    companion object {
        fun fromIndex(index: Int?): TextSizeStep? = index?.let { i -> entries.firstOrNull { it.index == i } }
    }
}

@OptIn(ExperimentalTextApi::class)
val KettuMonoFont = FontFamily(
    Font(
        resId = R.font.jetbrains_mono,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.jetbrains_mono,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.jetbrains_mono,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.jetbrains_mono,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

@OptIn(ExperimentalTextApi::class)
val KettuSerifFont = FontFamily(
    Font(
        resId = R.font.source_serif_4,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.source_serif_4,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.source_serif_4,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.source_serif_4,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
    Font(
        resId = R.font.source_serif_4_italic,
        weight = FontWeight.Normal,
        style = FontStyle.Italic,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.source_serif_4_italic,
        weight = FontWeight.SemiBold,
        style = FontStyle.Italic,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
)

private val KettuPlatformTextStyle = PlatformTextStyle(includeFontPadding = false)
private val KettuLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

/** Enables OpenType tabular numerals (`tnum`) so counters, timers, and clocks stay aligned. */
val TextStyle.tabular: TextStyle
    get() = copy(fontFeatureSettings = "tnum")

/** Type scale matching Kettu's cross-platform typography tokens with clean vertical metrics. */
object KettuType {
    private val platformStyle = PlatformTextStyle(includeFontPadding = false)
    private val lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None,
    )

    private fun token(
        fontSize: TextUnit,
        fontWeight: FontWeight,
        lineHeight: TextUnit,
        letterSpacing: TextUnit = TextUnit.Unspecified,
        fontFamily: FontFamily? = null,
    ): TextStyle = TextStyle(
        fontFamily = fontFamily,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        platformStyle = platformStyle,
        lineHeightStyle = lineHeightStyle,
    )

    val hello = token(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 32.sp, letterSpacing = (-0.4).sp)
    val pageTitle = token(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 34.sp, letterSpacing = (-0.5).sp)
    val navTitle = token(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val rowTitle = token(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
    val body = token(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp)
    val facts = token(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp)
    val section = token(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp)
    val buttonSmall = token(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp)
    val button = token(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
    val buttonLarge = token(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val pill = token(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val tag = token(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
    val proseGreeting = token(fontFamily = KettuSerifFont, fontSize = 24.sp, fontWeight = FontWeight.Normal, lineHeight = 30.sp)
    val code = token(fontFamily = KettuMonoFont, fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp)
    val mono = token(fontFamily = KettuMonoFont, fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
}

private fun TextStyle.withKettuMetrics(): TextStyle = copy(
    platformStyle = KettuPlatformTextStyle,
    lineHeightStyle = KettuLineHeightStyle,
)

private val KettuMaterialTypography: Typography by lazy {
    Typography().let { base ->
        Typography(
            displayLarge = base.displayLarge.withKettuMetrics(),
            displayMedium = base.displayMedium.withKettuMetrics(),
            displaySmall = base.displaySmall.withKettuMetrics(),
            headlineLarge = base.headlineLarge.withKettuMetrics(),
            headlineMedium = base.headlineMedium.withKettuMetrics(),
            headlineSmall = base.headlineSmall.withKettuMetrics(),
            titleLarge = KettuType.navTitle,
            titleMedium = KettuType.rowTitle,
            titleSmall = KettuType.section,
            bodyLarge = KettuType.body,
            bodyMedium = KettuType.body.copy(fontSize = 15.sp, lineHeight = 21.sp),
            bodySmall = KettuType.facts,
            labelLarge = KettuType.button,
            labelMedium = KettuType.pill,
            labelSmall = KettuType.tag,
        )
    }
}

private val KettuSubtleRippleAlpha = RippleAlpha(
    draggedAlpha = 0.08f,
    focusedAlpha = 0.05f,
    hoveredAlpha = 0.04f,
    pressedAlpha = 0.05f,
)

/** Version counter incremented on in-app language switches to trigger live string recomposition. */
val LocalLanguageVersion = staticCompositionLocalOf { 0 }

/** Active user-selected app icon propagated to brand icon surfaces. */
val LocalKettuAppIcon = staticCompositionLocalOf { KettuAppIcon.Default }

/** True inside trust, pairing, sign-in, security, and recovery surfaces where themes never apply. */
val LocalProtectedSurface = staticCompositionLocalOf { false }

private fun kettuMaterialTypography(themeFonts: ActiveThemeFonts): Typography {
    val uiFamily = themeFonts.ui
    val headingFamily = themeFonts.heading ?: uiFamily
    val proseFamily = themeFonts.prose ?: uiFamily
    if (uiFamily == null && headingFamily == null && proseFamily == null) return KettuMaterialTypography
    fun TextStyle.withFamily(family: FontFamily?): TextStyle =
        if (family != null) copy(fontFamily = family) else this
    return Typography(
        displayLarge = KettuMaterialTypography.displayLarge.withFamily(headingFamily),
        displayMedium = KettuMaterialTypography.displayMedium.withFamily(headingFamily),
        displaySmall = KettuMaterialTypography.displaySmall.withFamily(headingFamily),
        headlineLarge = KettuMaterialTypography.headlineLarge.withFamily(headingFamily),
        headlineMedium = KettuMaterialTypography.headlineMedium.withFamily(headingFamily),
        headlineSmall = KettuMaterialTypography.headlineSmall.withFamily(headingFamily),
        titleLarge = KettuMaterialTypography.titleLarge.withFamily(headingFamily),
        titleMedium = KettuMaterialTypography.titleMedium.withFamily(uiFamily),
        titleSmall = KettuMaterialTypography.titleSmall.withFamily(uiFamily),
        bodyLarge = KettuMaterialTypography.bodyLarge.withFamily(proseFamily),
        bodyMedium = KettuMaterialTypography.bodyMedium.withFamily(proseFamily),
        bodySmall = KettuMaterialTypography.bodySmall.withFamily(uiFamily),
        labelLarge = KettuMaterialTypography.labelLarge.withFamily(uiFamily),
        labelMedium = KettuMaterialTypography.labelMedium.withFamily(uiFamily),
        labelSmall = KettuMaterialTypography.labelSmall.withFamily(uiFamily),
    )
}

private fun buildMaterialColorScheme(colors: KettuColors) = if (colors.isDark) {
    darkColorScheme(
        primary = colors.control,
        onPrimary = colors.onFill,
        secondary = colors.fox,
        background = colors.app,
        onBackground = colors.ink,
        surface = colors.card,
        onSurface = colors.ink,
        surfaceVariant = colors.subtle,
        onSurfaceVariant = colors.ink2,
        outline = colors.line,
        outlineVariant = colors.lineSubtle,
        error = colors.dangerStrong,
    )
} else {
    lightColorScheme(
        primary = colors.control,
        onPrimary = colors.onFill,
        secondary = colors.fox,
        background = colors.app,
        onBackground = colors.ink,
        surface = colors.card,
        onSurface = colors.ink,
        surfaceVariant = colors.subtle,
        onSurfaceVariant = colors.ink2,
        outline = colors.line,
        outlineVariant = colors.lineSubtle,
        error = colors.dangerStrong,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KettuTheme(
    appearance: AppearanceMode = AppearanceMode.System,
    textSizeStep: TextSizeStep? = null,
    languageVersion: Int = 0,
    appIcon: KettuAppIcon = KettuAppIcon.Default,
    themeStore: ThemeStore? = null,
    systemDarkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val resolvedStore = themeStore ?: remember(context) { ThemeStore.getInstance(context) }
    val themeState by resolvedStore.state.collectAsState()
    val systemDark = systemDarkTheme

    // Single-mode themes pin the effective color mode while keeping user's own preference intact.
    val modePolicy = remember(appearance, themeState.pinnedMode) {
        KettuColorModePolicy(
            userPreference = appearance.toPolicyPreference(),
            pinnedMode = themeState.pinnedMode,
        )
    }
    val isDark = modePolicy.isDark(systemIsDark = systemDark)

    val resolvedTheme = remember(
        isDark,
        themeState.selectedId,
        themeState.installed,
        themeState.activeSnapshot,
        themeState.brokenActiveTheme,
        themeState.optionValuesByTheme,
        themeState.generation,
    ) {
        themeState.resolveTheme(isDark = isDark)
    }
    val colors = remember(isDark, resolvedTheme) {
        val base = if (isDark) DarkKettuColors else LightKettuColors
        base.withThemeOverrides(resolvedTheme.colors)
    }
    val activeFonts = remember(resolvedTheme.fonts, themeState.cachedAssets, themeState.fontPreference) {
        ThemeFontLoader.resolve(
            resolved = resolvedTheme.fonts,
            cachedAssets = themeState.cachedAssets,
            userFontPref = themeState.fontPreference,
        )
    }
    val typography = remember(activeFonts) {
        kettuMaterialTypography(activeFonts)
    }
    val m3Scheme = remember(colors) { buildMaterialColorScheme(colors) }

    // Text size stays strictly controlled by the user's Appearance setting; themes never override it.
    val currentDensity = LocalDensity.current
    val effectiveDensity = if (textSizeStep != null) {
        Density(density = currentDensity.density, fontScale = textSizeStep.scale)
    } else {
        currentDensity
    }
    val pressIndication = remember(colors.hover) { KettuPressIndication(colors.hover) }
    val rippleConfig = remember(colors.ink) {
        RippleConfiguration(color = colors.ink, rippleAlpha = KettuSubtleRippleAlpha)
    }

    CompositionLocalProvider(
        LocalKettuColors provides colors,
        LocalKettuRadii provides resolvedTheme.radii,
        LocalActiveThemeFonts provides activeFonts,
        LocalThemeStore provides resolvedStore,
        LocalFontPreference provides themeState.fontPreference,
        LocalProtectedSurface provides false,
        LocalDensity provides effectiveDensity,
        LocalLanguageVersion provides languageVersion,
        LocalKettuAppIcon provides appIcon,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = typography,
        ) {
            // Provided inside MaterialTheme so M3's default ripple does not override KettuPressIndication.
            CompositionLocalProvider(
                LocalIndication provides pressIndication,
                LocalRippleConfiguration provides rippleConfig,
                content = content,
            )
        }
    }
}

/**
 * Forces built-in Kettu palette, radii, and typography (following only light/dark color mode)
 * for trust, pairing approval, sign-in, security lock, destructive confirmation, and broken-theme
 * recovery surfaces so third-party themes cannot obscure or spoof critical actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KettuProtectedSurface(
    content: @Composable () -> Unit,
) {
    val isDark = Palette.colors.isDark
    val builtInColors = if (isDark) DarkKettuColors else LightKettuColors
    val m3Scheme = remember(isDark) { buildMaterialColorScheme(builtInColors) }
    val pressIndication = remember(builtInColors.hover) { KettuPressIndication(builtInColors.hover) }
    val rippleConfig = remember(builtInColors.ink) {
        RippleConfiguration(color = builtInColors.ink, rippleAlpha = KettuSubtleRippleAlpha)
    }

    CompositionLocalProvider(
        LocalProtectedSurface provides true,
        LocalKettuColors provides builtInColors,
        LocalKettuRadii provides KettuResolvedRadii.BUILT_IN,
        LocalActiveThemeFonts provides ActiveThemeFonts.BUILT_IN,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = KettuMaterialTypography,
        ) {
            CompositionLocalProvider(
                LocalIndication provides pressIndication,
                LocalRippleConfiguration provides rippleConfig,
                content = content,
            )
        }
    }
}

/**
 * Lays the system bars out for Kettu's own light or dark, which can differ from the phone's, so
 * their icons stay readable over the app while keeping gesture navigation truly edge-to-edge.
 */
@Composable
fun SystemBarsFollowTheme(activity: ComponentActivity) {
    val dark = Palette.colors.isDark
    DisposableEffect(activity, dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activity.window.isNavigationBarContrastEnforced = false
        }
        onDispose { }
    }
}

// The scrims enableEdgeToEdge puts behind three-button navigation by default on older Android.
private const val LIGHT_SCRIM = 0xe6FFFFFF.toInt()
private const val DARK_SCRIM = 0x801b1b1b.toInt()
