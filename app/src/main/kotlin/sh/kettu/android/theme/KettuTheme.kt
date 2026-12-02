package sh.kettu.android.theme

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import sh.kettu.android.R
import sh.kettu.android.system.KettuAppIcon

/** 应用内外观模式（跟随系统、浅色、深色）。 */
enum class AppearanceMode(val key: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromKey(key: String?): AppearanceMode = entries.firstOrNull { it.key == key } ?: System
    }
}

/** 7 档文字大小，对应 iOS 端外观设置中的七档文字缩放（null 表示跟随系统）。 */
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

val KettuMonoFont = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
)

val KettuSerifFont = FontFamily(
    Font(R.font.source_serif_4, FontWeight.Normal),
    Font(R.font.source_serif_4_italic, FontWeight.Normal, FontStyle.Italic),
)

/** 与 iOS Typography.swift 1:1 对应的字号体系。 */
object KettuType {
    val hello = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 32.sp, letterSpacing = (-0.4).sp)
    val pageTitle = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 34.sp, letterSpacing = (-0.5).sp)
    val navTitle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val rowTitle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
    val body = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp)
    val facts = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp)
    val section = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp)
    val buttonSmall = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp)
    val button = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
    val buttonLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val pill = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val tag = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
    val proseGreeting = TextStyle(fontFamily = KettuSerifFont, fontSize = 24.sp, fontWeight = FontWeight.Normal, lineHeight = 30.sp)
    val code = TextStyle(fontFamily = KettuMonoFont, fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp)
    val mono = TextStyle(fontFamily = KettuMonoFont, fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
}

/** 触发语言切换重组时的版本号，无需重启 Activity 即可当场刷新所有页面文案。 */
val LocalLanguageVersion = staticCompositionLocalOf { 0 }

/** Active user-selected app icon propagated to brand icon surfaces. */
val LocalKettuAppIcon = staticCompositionLocalOf { KettuAppIcon.Default }

@Composable
fun KettuTheme(
    appearance: AppearanceMode = AppearanceMode.System,
    textSizeStep: TextSizeStep? = null,
    languageVersion: Int = 0,
    appIcon: KettuAppIcon = KettuAppIcon.Default,
    systemDarkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val isDark = when (appearance) {
        AppearanceMode.System -> systemDarkTheme
        AppearanceMode.Light -> false
        AppearanceMode.Dark -> true
    }
    val colors = if (isDark) DarkKettuColors else LightKettuColors
    val m3Scheme = if (isDark) {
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

    val currentDensity = LocalDensity.current
    val effectiveDensity = if (textSizeStep != null) {
        Density(density = currentDensity.density, fontScale = textSizeStep.scale)
    } else {
        currentDensity
    }

    CompositionLocalProvider(
        LocalKettuColors provides colors,
        LocalDensity provides effectiveDensity,
        LocalLanguageVersion provides languageVersion,
        LocalKettuAppIcon provides appIcon,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content,
        )
    }
}

/**
 * Lays the system bars out for Kettu's own light or dark, which can differ from the phone's, so
 * their icons stay readable over the app.
 */
@Composable
fun SystemBarsFollowTheme(activity: ComponentActivity) {
    val dark = Palette.colors.isDark
    DisposableEffect(activity, dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
        )
        onDispose { }
    }
}

// The scrims enableEdgeToEdge puts behind three-button navigation by default.
private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
