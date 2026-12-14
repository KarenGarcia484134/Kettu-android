package sh.kettu.android.theme

import android.graphics.Typeface
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import sh.kettu.kit.model.KettuResolvedFontChoice
import sh.kettu.kit.model.KettuResolvedFonts
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Resolved Compose [FontFamily] and Android [Typeface] handles for the active theme. */
@Immutable
data class ActiveThemeFonts(
    val ui: FontFamily? = null,
    val prose: FontFamily? = null,
    val heading: FontFamily? = null,
    val code: FontFamily? = null,
    val codeTypeface: Typeface? = null,
) {
    companion object {
        val BUILT_IN = ActiveThemeFonts()
    }
}

val LocalActiveThemeFonts = staticCompositionLocalOf { ActiveThemeFonts.BUILT_IN }

/**
 * Loads package-bundled `.ttf` / `.otf` fonts via [Typeface.createFromFile] with silent fallback
 * whenever a file is missing, unreadable, or unsupported (such as `.woff2`).
 */
object ThemeFontLoader {
    private val cache = ConcurrentHashMap<String, Pair<Typeface, FontFamily>>()

    fun loadTypeface(file: File?): Typeface? = loadEntry(file)?.first

    fun loadFontFamily(file: File?): FontFamily? = loadEntry(file)?.second

    fun clear() {
        cache.clear()
    }

    private fun loadEntry(file: File?): Pair<Typeface, FontFamily>? {
        if (file == null || !file.isFile) return null
        val key = "${file.absolutePath}:${file.lastModified()}:${file.length()}"
        cache[key]?.let { return it }
        val loaded = runCatching {
            val typeface = Typeface.createFromFile(file) ?: return null
            typeface to FontFamily(typeface)
        }.getOrNull() ?: return null
        if (cache.size > 32) cache.clear()
        cache[key] = loaded
        return loaded
    }

    /** Resolves Compose font families for UI, prose, heading, and code roles. */
    fun resolve(
        resolved: KettuResolvedFonts,
        cachedAssets: Map<String, File>,
        userFontPref: ThemeFontPreference,
    ): ActiveThemeFonts {
        val ui = resolveFamily(resolved.ui, cachedAssets, isCode = false)
            ?: userFontPref.resolveBodyFontFamily()
        val prose = resolveFamily(resolved.prose, cachedAssets, isCode = false)
            ?: ui
        val heading = resolveFamily(resolved.heading, cachedAssets, isCode = false)
            ?: ui
        val codePair = resolveCodeFont(resolved.code, cachedAssets)
        return ActiveThemeFonts(
            ui = ui,
            prose = prose,
            heading = heading,
            code = codePair.first,
            codeTypeface = codePair.second,
        )
    }

    private fun resolveFamily(
        choice: KettuResolvedFontChoice,
        cachedAssets: Map<String, File>,
        isCode: Boolean,
    ): FontFamily? = when (choice) {
        KettuResolvedFontChoice.Default -> null
        KettuResolvedFontChoice.System -> if (isCode) FontFamily.Monospace else FontFamily.Default
        is KettuResolvedFontChoice.BuiltIn -> when (choice.name) {
            "inter" -> FontFamily.SansSerif
            "source-serif-4" -> KettuSerifFont
            "jetbrains-mono" -> KettuMonoFont
            "system" -> if (isCode) FontFamily.Monospace else FontFamily.Default
            else -> null
        }
        is KettuResolvedFontChoice.PackageFont -> loadFontFamily(cachedAssets[choice.assetPath])
    }

    private fun resolveCodeFont(
        choice: KettuResolvedFontChoice,
        cachedAssets: Map<String, File>,
    ): Pair<FontFamily?, Typeface?> = when (choice) {
        KettuResolvedFontChoice.Default -> null to null
        KettuResolvedFontChoice.System -> FontFamily.Monospace to Typeface.MONOSPACE
        is KettuResolvedFontChoice.BuiltIn -> when (choice.name) {
            "jetbrains-mono" -> KettuMonoFont to null
            "system" -> FontFamily.Monospace to Typeface.MONOSPACE
            else -> null to null
        }
        is KettuResolvedFontChoice.PackageFont -> {
            val entry = loadEntry(cachedAssets[choice.assetPath])
            if (entry != null) entry.second to entry.first else null to null
        }
    }
}
