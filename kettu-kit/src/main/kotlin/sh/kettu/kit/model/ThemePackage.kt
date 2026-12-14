package sh.kettu.kit.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipInputStream

// Format 1 & format 2 theme package validation, ZIP extraction, value token clamping,
// font/background/sound resolution, and single-mode color policy matching desktop
// `src/shared/themes.ts`, `src/shared/theme-tokens.ts`, and `src/shared/theme-package.ts`.

enum class KettuThemeAssetKind {
    IMAGE,
    SVG,
    VIDEO,
    FONT,
    AUDIO,
    CODE,
}

/** Path safety, asset classification, and magic-byte validation helpers for theme packages. */
object KettuThemePath {
    private val THEME_ID_REGEX = Regex("""^[a-z0-9][a-z0-9-]{0,63}$""")
    private val WINDOWS_RESERVED = Regex("""^(?:con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)""", RegexOption.IGNORE_CASE)
    private val URL_SCHEME = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*:""")
    private val FORBIDDEN_PATH_CHARS = Regex("""[\\:*?"<>|]""")

    private val IMAGE_EXTENSIONS = setOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif")
    private val VIDEO_EXTENSIONS = setOf(".mp4", ".webm")
    private val FONT_EXTENSIONS = setOf(".woff2", ".ttf", ".otf")
    private val ANDROID_FONT_EXTENSIONS = setOf(".ttf", ".otf")
    private val DISALLOWED_FONT_EXTENSIONS = setOf(".woff", ".eot", ".ttc", ".dfont")
    private val AUDIO_EXTENSIONS = setOf(".wav", ".mp3", ".ogg", ".m4a", ".flac")

    private val FORBIDDEN_SVG_TAGS = setOf(
        "script", "foreignobject", "iframe", "object", "embed", "applet", "frame", "frameset",
        "meta", "link", "base", "form", "input", "button", "textarea", "select", "audio",
        "video", "html", "body", "head", "handler", "listener",
    )
    private val DANGEROUS_URI = Regex("""^(?:javascript|vbscript|data|http|https|file|blob|ftp):|^//""", RegexOption.IGNORE_CASE)
    private val SVG_TAG_OPEN = Regex("""<\s*([A-Za-z][A-Za-z0-9:_-]*)""")
    private val SVG_EVENT_ATTR = Regex("""\s+on[a-z]+\s*=""", RegexOption.IGNORE_CASE)
    private val SVG_URL_ATTR = Regex(
        """\b(?:href|xlink:href|src|action|formaction|from|to|values|by)\s*=\s*(?:"([^"]*)"|'([^']*)')""",
        RegexOption.IGNORE_CASE,
    )
    private val SVG_URL_CALL = Regex("""url\s*\(([^)]*)\)""", RegexOption.IGNORE_CASE)
    private val SVG_SAFE_FRAGMENT = Regex("""^#[A-Za-z_][A-Za-z0-9_.:-]*$""")

    fun isValidThemeId(id: String): Boolean = THEME_ID_REGEX.matches(id)

    fun themeSlug(name: String): String {
        val nfkd = Normalizer.normalize(name, Normalizer.Form.NFKD)
        val ascii = buildString(nfkd.length) {
            for (ch in nfkd) {
                if (ch.code in 0x20..0x7E) append(ch.lowercaseChar())
            }
        }
        return ascii
            .replace(Regex("""[^a-z0-9]+"""), "-")
            .trim('-')
            .take(48)
            .trimEnd('-')
    }

    /** Whether a POSIX relative path stays strictly inside a theme package on all platforms. */
    fun safePackagePath(file: String): Boolean {
        if (file.isEmpty() || file.length > 512) return false
        if (FORBIDDEN_PATH_CHARS.containsMatchIn(file)) return false
        if (file.any { it.code < 0x20 || it.code == 0x7F || Character.getType(it) == Character.CONTROL.toInt() }) {
            return false
        }
        val parts = file.split('/')
        return parts.all { part ->
            part.isNotEmpty() &&
                part != "." &&
                part != ".." &&
                !part.endsWith('.') &&
                !part.endsWith(' ') &&
                !WINDOWS_RESERVED.containsMatchIn(part)
        }
    }

    /**
     * Normalizes a relative asset reference (`assets/...` or `./assets/...`) to its package-relative
     * path, rejecting absolute paths, URL schemes, queries, fragments, backslashes, or traversal.
     */
    fun normalizeAssetPath(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (URL_SCHEME.containsMatchIn(trimmed)) return null
        if (trimmed.startsWith("//") || trimmed.startsWith("/") || trimmed.startsWith("\\")) return null
        if ('?' in trimmed || '#' in trimmed || '\\' in trimmed) return null
        val withoutDot = if (trimmed.startsWith("./")) trimmed.substring(2) else trimmed
        if (!withoutDot.startsWith("assets/")) return null
        return if (safePackagePath(withoutDot)) withoutDot else null
    }

    fun fileExtension(path: String): String {
        val slash = path.lastIndexOf('/')
        val name = if (slash >= 0) path.substring(slash + 1) else path
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(dot).lowercase(Locale.ROOT) else ""
    }

    fun isDisallowedFont(path: String): Boolean = fileExtension(path) in DISALLOWED_FONT_EXTENSIONS

    fun classifyAsset(path: String): Pair<KettuThemeAssetKind, String>? {
        val ext = fileExtension(path)
        if (ext in DISALLOWED_FONT_EXTENSIONS) return null
        return when {
            ext in IMAGE_EXTENSIONS -> KettuThemeAssetKind.IMAGE to ext
            ext == ".svg" -> KettuThemeAssetKind.SVG to ext
            ext in VIDEO_EXTENSIONS -> KettuThemeAssetKind.VIDEO to ext
            ext in FONT_EXTENSIONS -> KettuThemeAssetKind.FONT to ext
            ext in AUDIO_EXTENSIONS -> KettuThemeAssetKind.AUDIO to ext
            ext == ".json" -> KettuThemeAssetKind.CODE to ext
            else -> null
        }
    }

    /** Android natively loads `.ttf` and `.otf` font files; `.woff2` falls back silently. */
    fun isAndroidLoadableFont(path: String): Boolean = fileExtension(path) in ANDROID_FONT_EXTENSIONS

    /** Static/animated raster image formats supported for Android backgrounds; video and SVG are ignored. */
    fun isSupportedBackgroundImage(path: String): Boolean = fileExtension(path) in IMAGE_EXTENSIONS

    /** Audio formats supported by Android MediaPlayer / notification playback. */
    fun isPlayableAudioOnAndroid(path: String): Boolean = fileExtension(path) in AUDIO_EXTENSIONS

    fun maxBytes(kind: KettuThemeAssetKind): Int = when (kind) {
        KettuThemeAssetKind.IMAGE -> KettuThemeConstants.MAX_IMAGE_BYTES
        KettuThemeAssetKind.SVG -> KettuThemeConstants.MAX_SVG_BYTES
        KettuThemeAssetKind.VIDEO -> KettuThemeConstants.MAX_VIDEO_BYTES
        KettuThemeAssetKind.FONT -> KettuThemeConstants.MAX_FONT_BYTES
        KettuThemeAssetKind.AUDIO -> KettuThemeConstants.MAX_AUDIO_BYTES
        KettuThemeAssetKind.CODE -> KettuThemeConstants.MAX_CODE_BYTES
    }

    fun validAssetMagic(kind: KettuThemeAssetKind, ext: String, data: ByteArray): Boolean = when (kind) {
        KettuThemeAssetKind.IMAGE -> validRasterMagic(ext, data)
        KettuThemeAssetKind.VIDEO -> validVideoMagic(ext, data)
        KettuThemeAssetKind.FONT -> validFontMagic(ext, data)
        KettuThemeAssetKind.AUDIO -> validAudioMagic(ext, data)
        KettuThemeAssetKind.SVG -> isSafeSvg(data)
        KettuThemeAssetKind.CODE -> isValidUtf8JsonObject(data)
    }

    private fun asciiAt(data: ByteArray, offset: Int, text: String): Boolean {
        if (offset < 0 || offset + text.length > data.size) return false
        for (i in text.indices) {
            if ((data[offset + i].toInt() and 0xFF) != text[i].code) return false
        }
        return true
    }

    private fun bytesEqual(data: ByteArray, offset: Int, vararg expected: Int): Boolean {
        if (offset < 0 || offset + expected.size > data.size) return false
        for (i in expected.indices) {
            if ((data[offset + i].toInt() and 0xFF) != expected[i]) return false
        }
        return true
    }

    private fun hasAvifBrand(data: ByteArray): Boolean {
        if (data.size < 12 || !asciiAt(data, 4, "ftyp")) return false
        val rawSize = ((data[0].toInt() and 0xFF) shl 24) or
            ((data[1].toInt() and 0xFF) shl 16) or
            ((data[2].toInt() and 0xFF) shl 8) or
            (data[3].toInt() and 0xFF)
        val boxSize = if (rawSize <= 0) data.size else minOf(data.size, rawSize)
        if (boxSize < 12) return false
        if (asciiAt(data, 8, "avif") || asciiAt(data, 8, "avis")) return true
        var i = 16
        while (i + 4 <= boxSize) {
            if (asciiAt(data, i, "avif") || asciiAt(data, i, "avis")) return true
            i += 4
        }
        return false
    }

    private fun validRasterMagic(ext: String, data: ByteArray): Boolean = when (ext) {
        ".png" -> data.size >= 24 && bytesEqual(data, 0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        ".jpg", ".jpeg" -> data.size >= 4 && bytesEqual(data, 0, 0xFF, 0xD8, 0xFF)
        ".webp" -> data.size >= 12 && asciiAt(data, 0, "RIFF") && asciiAt(data, 8, "WEBP")
        ".gif" -> data.size >= 6 && (asciiAt(data, 0, "GIF87a") || asciiAt(data, 0, "GIF89a"))
        ".avif" -> hasAvifBrand(data)
        else -> false
    }

    private fun validVideoMagic(ext: String, data: ByteArray): Boolean = when (ext) {
        ".mp4" -> data.size >= 12 && asciiAt(data, 4, "ftyp")
        ".webm" -> data.size >= 4 && bytesEqual(data, 0, 0x1A, 0x45, 0xDF, 0xA3)
        else -> false
    }

    private fun validFontMagic(ext: String, data: ByteArray): Boolean = when (ext) {
        ".woff2" -> data.size >= 4 && asciiAt(data, 0, "wOF2")
        ".ttf" -> data.size >= 4 && (
            bytesEqual(data, 0, 0x00, 0x01, 0x00, 0x00) ||
                asciiAt(data, 0, "true") ||
                asciiAt(data, 0, "typ1")
            )
        ".otf" -> data.size >= 4 && asciiAt(data, 0, "OTTO")
        else -> false
    }

    private fun validAudioMagic(ext: String, data: ByteArray): Boolean = when (ext) {
        ".wav" -> data.size >= 12 && asciiAt(data, 0, "RIFF") && asciiAt(data, 8, "WAVE")
        ".mp3" -> data.size >= 3 && (
            asciiAt(data, 0, "ID3") ||
                ((data[0].toInt() and 0xFF) == 0xFF && (data[1].toInt() and 0xE0) == 0xE0)
            )
        ".ogg" -> data.size >= 4 && asciiAt(data, 0, "OggS")
        ".m4a" -> data.size >= 12 && asciiAt(data, 4, "ftyp")
        ".flac" -> data.size >= 4 && asciiAt(data, 0, "fLaC")
        else -> false
    }

    fun isSafeSvg(data: ByteArray): Boolean {
        val text = decodeUtf8Strict(data) ?: return false
        val trimmed = text.trim()
        if (!trimmed.contains("<svg", ignoreCase = true)) return false
        if (SVG_EVENT_ATTR.containsMatchIn(trimmed)) return false
        for (match in SVG_TAG_OPEN.findAll(trimmed)) {
            val tag = match.groupValues[1].substringAfter(':').lowercase(Locale.ROOT)
            if (tag in FORBIDDEN_SVG_TAGS) return false
        }
        for (match in SVG_URL_ATTR.findAll(trimmed)) {
            val raw = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
            if (raw.isEmpty()) continue
            if (DANGEROUS_URI.containsMatchIn(raw)) return false
            if (!SVG_SAFE_FRAGMENT.matches(raw) && (raw.contains(':') || raw.startsWith('/'))) return false
        }
        for (match in SVG_URL_CALL.findAll(trimmed)) {
            val inner = match.groupValues[1].trim().trim('"', '\'')
            if (!SVG_SAFE_FRAGMENT.matches(inner)) return false
        }
        return true
    }

    private fun isValidUtf8JsonObject(data: ByteArray): Boolean {
        val text = decodeUtf8Strict(data) ?: return false
        val stripped = stripJsoncCommentsAndTrailingCommas(text)
        return runCatching {
            PackageJson.parseToJsonElement(stripped) is JsonObject
        }.getOrDefault(false)
    }

    fun decodeUtf8Strict(data: ByteArray): String? = try {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(data)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}

/** Bounds specification for non-color value tokens matching `src/shared/theme-tokens.ts`. */
sealed class KettuThemeValueTokenSpec {
    data class Length(val min: Double, val max: Double, val default: Double) : KettuThemeValueTokenSpec()
    data class Number(val min: Double, val max: Double, val default: Double) : KettuThemeValueTokenSpec()
    data class EnumValues(val values: Set<String>, val default: String) : KettuThemeValueTokenSpec()
    data class Shadow(val default: String) : KettuThemeValueTokenSpec()

    companion object {
        val all: Map<String, KettuThemeValueTokenSpec> = mapOf(
            // Shape: base radius and steps.
            "radius" to Length(0.0, 24.0, 6.0),
            "radius-xs" to Length(0.0, 12.0, 2.0),
            "radius-sm" to Length(0.0, 16.0, 4.2),
            "radius-md" to Length(0.0, 18.0, 4.8),
            "radius-lg" to Length(0.0, 24.0, 6.0),
            "radius-tile" to Length(0.0, 24.0, 7.2),
            "radius-xl" to Length(0.0, 28.0, 9.6),
            "radius-2xl" to Length(0.0, 32.0, 12.0),
            "radius-card" to Length(0.0, 32.0, 12.0),
            "radius-modal" to Length(0.0, 32.0, 12.0),
            "radius-dialog" to Length(0.0, 32.0, 12.0),
            "radius-segments" to Length(0.0, 24.0, 8.0),
            "radius-segment" to Length(0.0, 20.0, 6.0),
            "radius-pill" to Length(0.0, 9999.0, 9999.0),
            // Shape: border widths.
            "hairline" to Length(0.0, 3.0, 1.0),
            "border-width" to Length(0.0, 4.0, 1.0),
            "border-width-strong" to Length(0.0, 4.0, 1.5),
            "border-width-focus" to Length(0.0, 4.0, 1.5),
            // Elevation / shadows.
            "elevation-card" to Shadow("none"),
            "elevation-control" to Shadow("none"),
            "elevation-control-hover" to Shadow("none"),
            "elevation-raised" to Shadow("none"),
            "elevation-float" to Shadow("none"),
            "elevation-popover" to Shadow("none"),
            "elevation-dialog" to Shadow("none"),
            "elevation-toast" to Shadow("none"),
            "elevation-primary" to Shadow("none"),
            "elevation-thumb" to Shadow("none"),
            "elevation-sunk" to Shadow("none"),
            "elevation-sheet" to Shadow("none"),
            "elevation-tray-pop" to Shadow("none"),
            "elevation-attention" to Shadow("none"),
            // Backdrop blur.
            "blur-surface" to Length(0.0, 40.0, 0.0),
            "blur-sidebar" to Length(0.0, 40.0, 0.0),
            "blur-overlay" to Length(0.0, 40.0, 0.0),
            "blur-subtle" to Length(0.0, 40.0, 6.0),
            "blur-medium" to Length(0.0, 40.0, 12.0),
            "blur-strong" to Length(0.0, 40.0, 18.0),
            // Typography ratios and metrics (base text size stays user's own setting).
            "type-scale-display" to Number(0.75, 1.5, 1.0),
            "type-scale-heading" to Number(0.8, 1.4, 1.0),
            "type-scale-small" to Number(0.8, 1.2, 1.0),
            "type-scale-caption" to Number(0.8, 1.25, 1.0),
            "type-ratio-h1" to Number(1.05, 2.2, 1.3333),
            "type-ratio-h2" to Number(1.0, 1.8, 1.1),
            "type-ratio-h3" to Number(0.95, 1.5, 1.0),
            "type-ratio-prose-muted" to Number(0.75, 1.0, 0.88),
            "line-height-ui" to Number(1.15, 1.8, 1.4),
            "line-height-prose" to Number(1.25, 2.1, 1.6),
            "line-height-code" to Number(1.2, 1.9, 1.55),
            "letter-spacing-ui" to Number(-0.04, 0.08, 0.0),
            "letter-spacing-heading" to Number(-0.06, 0.06, -0.02),
            "letter-spacing-mono" to Number(-0.04, 0.08, 0.0),
            "font-weight-body" to Number(300.0, 600.0, 400.0),
            "font-weight-medium" to Number(400.0, 700.0, 500.0),
            "font-weight-semibold" to Number(500.0, 800.0, 600.0),
            "font-weight-heading" to Number(500.0, 800.0, 600.0),
            // Density & layout.
            "density-scale" to Number(0.8, 1.3, 1.0),
            "space-unit" to Length(2.0, 8.0, 4.0),
            "content-max-width" to Length(560.0, 1280.0, 820.0),
            "sidebar-width" to Length(180.0, 420.0, 260.0),
            "panel-gap" to Length(0.0, 24.0, 8.0),
            // Motion.
            "motion-scale" to Number(0.0, 3.0, 1.0),
            "motion-easing" to EnumValues(
                setOf(
                    "cubic-bezier(0.2, 0.8, 0.2, 1)",
                    "cubic-bezier(0.22, 1, 0.36, 1)",
                    "cubic-bezier(0.16, 1, 0.3, 1)",
                    "cubic-bezier(0.165, 0.84, 0.44, 1)",
                    "cubic-bezier(0.4, 0, 0.2, 1)",
                    "ease",
                    "ease-out",
                    "ease-in-out",
                    "linear",
                ),
                "cubic-bezier(0.2, 0.8, 0.2, 1)",
            ),
            "motion-none" to EnumValues(setOf("off", "on"), "off"),
            // Component slots.
            "message-user-radius" to Length(0.0, 32.0, 12.0),
            "message-user-padding-x" to Length(0.0, 32.0, 14.0),
            "message-user-padding-y" to Length(0.0, 24.0, 8.0),
            "message-user-border-width" to Length(0.0, 4.0, 0.0),
            "message-user-shadow" to Shadow("none"),
            "message-agent-radius" to Length(0.0, 32.0, 0.0),
            "message-agent-padding-x" to Length(0.0, 32.0, 0.0),
            "message-agent-padding-y" to Length(0.0, 24.0, 0.0),
            "message-agent-border-width" to Length(0.0, 4.0, 0.0),
            "message-agent-shadow" to Shadow("none"),
            "link-weight" to Number(300.0, 700.0, 400.0),
            "link-underline" to EnumValues(setOf("always", "hover", "none"), "always"),
            "link-underline-width" to Length(0.0, 4.0, 1.0),
            "link-underline-offset" to Length(0.0, 8.0, 3.0),
            "link-icon-radius" to Length(0.0, 12.0, 3.0),
            "code-block-radius" to Length(0.0, 24.0, 9.6),
            "code-block-border-width" to Length(0.0, 4.0, 0.5),
            "code-block-header-height" to Length(24.0, 48.0, 32.0),
            "code-block-shadow" to Shadow("none"),
            "composer-radius" to Length(0.0, 32.0, 16.0),
            "composer-border-width" to Length(0.0, 4.0, 0.5),
            "composer-shadow" to Shadow("none"),
            "sidebar-item-radius" to Length(0.0, 20.0, 8.0),
            "tab-height" to Length(22.0, 44.0, 28.0),
            "tab-radius" to Length(0.0, 20.0, 8.0),
            "tab-active-shadow" to Shadow("none"),
            "button-radius" to Length(0.0, 24.0, 9.6),
            "button-radius-sm" to Length(0.0, 20.0, 7.0),
            "button-font-weight" to Number(300.0, 700.0, 500.0),
            "button-shadow" to Shadow("none"),
            "switch-width" to Length(24.0, 48.0, 32.0),
            "switch-height" to Length(14.0, 28.0, 20.0),
            "switch-radius" to Length(0.0, 9999.0, 6.0),
            "switch-thumb-radius" to Length(0.0, 9999.0, 4.5),
            "switch-thumb-shadow" to Shadow("none"),
            "scrollbar-size" to Length(4.0, 18.0, 10.0),
            "scrollbar-inset" to Length(0.0, 6.0, 3.0),
            "scrollbar-radius" to Length(0.0, 9999.0, 9999.0),
            "scrollbar-width" to EnumValues(setOf("thin", "auto", "none"), "thin"),
            "subagent-radius" to Length(0.0, 24.0, 10.0),
            "subagent-shadow" to Shadow("none"),
            "status-dot-size" to Length(4.0, 14.0, 6.0),
            "status-dot-radius" to Length(0.0, 9999.0, 9999.0),
            "status-dot-halo" to Length(0.0, 8.0, 3.0),
            "terminal-cursor-style" to EnumValues(setOf("bar", "block", "underline"), "bar"),
        )
    }
}

data class KettuThemeAssetRef(
    val asset: String,
    val kinds: Set<KettuThemeAssetKind>,
    val path: String,
)

data class KettuParsedThemeManifest(
    val theme: KettuThemeDefinition,
    val format: Int,
    val ignored: List<String>,
    val assetRefs: List<KettuThemeAssetRef>,
)

data class KettuThemePackageFile(
    val path: String,
    val data: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is KettuThemePackageFile) return false
        return path == other.path && data.contentEquals(other.data)
    }

    override fun hashCode(): Int = 31 * path.hashCode() + data.contentHashCode()
}

data class KettuValidatedThemePackage(
    val theme: KettuThemeDefinition,
    val format: Int,
    val ignored: List<String>,
    val hasCss: Boolean,
    val assets: Map<String, KettuThemeAssetKind>,
    val files: List<KettuThemePackageFile>,
)

sealed class KettuThemeParseResult {
    data class Ok(val manifest: KettuParsedThemeManifest) : KettuThemeParseResult()
    data class Error(val error: ThemeFileError) : KettuThemeParseResult()
}

sealed class KettuThemePackageResult {
    data class Ok(val pkg: KettuValidatedThemePackage) : KettuThemePackageResult()
    data class Error(val error: ThemeFileError) : KettuThemePackageResult()
}

private val PackageJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
}

/** Strips JSONC `//`, `/* */` comments and trailing commas cleanly while preserving string literals. */
internal fun stripJsoncCommentsAndTrailingCommas(input: String): String {
    val noComments = StringBuilder(input.length)
    var i = 0
    var inString = false
    while (i < input.length) {
        val ch = input[i]
        if (inString) {
            noComments.append(ch)
            if (ch == '\\' && i + 1 < input.length) {
                noComments.append(input[i + 1])
                i += 2
                continue
            }
            if (ch == '"') inString = false
            i++
            continue
        }
        if (ch == '"') {
            inString = true
            noComments.append(ch)
            i++
            continue
        }
        if (ch == '/' && i + 1 < input.length) {
            val next = input[i + 1]
            if (next == '/') {
                i += 2
                while (i < input.length && input[i] != '\n' && input[i] != '\r') i++
                continue
            }
            if (next == '*') {
                i += 2
                while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) i++
                i = if (i + 1 < input.length) i + 2 else input.length
                continue
            }
        }
        noComments.append(ch)
        i++
    }

    val cleaned = StringBuilder(noComments.length)
    inString = false
    i = 0
    val src = noComments.toString()
    while (i < src.length) {
        val ch = src[i]
        if (inString) {
            cleaned.append(ch)
            if (ch == '\\' && i + 1 < src.length) {
                cleaned.append(src[i + 1])
                i += 2
                continue
            }
            if (ch == '"') inString = false
            i++
            continue
        }
        if (ch == '"') {
            inString = true
            cleaned.append(ch)
            i++
            continue
        }
        if (ch == ',') {
            var j = i + 1
            while (j < src.length && src[j].isWhitespace()) j++
            if (j < src.length && (src[j] == '}' || src[j] == ']')) {
                i++
                continue
            }
        }
        cleaned.append(ch)
        i++
    }
    return cleaned.toString()
}

/** Format 1 and format 2 manifest and package validator matching desktop `themes.ts` + `theme-package.ts`. */
object KettuThemeManifestParser {
    private const val MAX_NAME = 64
    private const val MAX_AUTHOR = 100
    private const val MAX_VERSION = 32
    private const val MAX_LICENSE = 64
    private const val MAX_DESCRIPTION = 280
    private const val MAX_COLOR = 100
    private const val MAX_GRADIENT = 512
    private const val MAX_SHADOW = 512
    private const val MAX_IGNORED = 50
    private const val MAX_FONT_FACES = 16
    private const val MAX_ICON_MAP = 256

    private val VERSION_REGEX = Regex("""^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$""")
    private val CODE_THEME_REGEX = Regex("""^[a-z0-9-]{1,64}$""")
    private val FONT_FAMILY_REGEX = Regex("""^[A-Za-z0-9][A-Za-z0-9 _-]{0,63}$""")
    private val ICON_KEY_REGEX = Regex("""^[A-Za-z0-9._-]{1,64}$""")
    private val FONT_STYLES = setOf("normal", "italic", "oblique")
    private val POSITION_KEYWORDS = setOf(
        "center", "top", "bottom", "left", "right",
        "top left", "top right", "bottom left", "bottom right",
        "left top", "right top", "left bottom", "right bottom",
    )
    private val POSITION_PERCENT = Regex("""^([+-]?(?:\d+(?:\.\d*)?|\.\d+))%\s+([+-]?(?:\d+(?:\.\d*)?|\.\d+))%$""")
    private val WINDOW_MATERIALS = setOf("none", "acrylic", "mica", "vibrancy", "sidebar", "under-window", "hud")

    private val TOP_KEYS_V1 = setOf("kettuTheme", "name", "author", "version", "fonts", "light", "dark")
    private val TOP_KEYS_V2 = setOf(
        "kettuTheme", "name", "author", "version", "license", "description", "preview",
        "fonts", "tokens", "backgrounds", "window", "icons", "sounds", "light", "dark",
    )

    private fun fail(
        code: String,
        file: String,
        path: String? = null,
        variant: String? = null,
        asset: String? = null,
    ): KettuThemeParseResult.Error = KettuThemeParseResult.Error(
        ThemeFileError(code = code, path = path, variant = variant, asset = asset, file = file, line = 1),
    )

    private fun hasControlChar(s: String): Boolean = s.any { it.code in 0x00..0x1F || it.code == 0x7F }

    private fun parseOptionalString(
        obj: JsonObject,
        key: String,
        maxLen: Int,
        file: String,
        allowEmpty: Boolean = false,
    ): Pair<String?, ThemeFileError?> {
        val el = obj[key] ?: return null to null
        if (el is JsonNull) return null to null
        val prim = el as? JsonPrimitive
        if (prim == null || !prim.isString) {
            return null to ThemeFileError(code = "invalid-field", path = key, file = file, line = 1)
        }
        val trimmed = prim.content.trim()
        if ((!allowEmpty && trimmed.isEmpty()) || trimmed.length > maxLen || hasControlChar(trimmed)) {
            return null to ThemeFileError(code = "invalid-field", path = key, file = file, line = 1)
        }
        return trimmed to null
    }

    /** Parses and validates a Format 1 or Format 2 `theme.json` manifest string (JSON or JSONC). */
    fun parseManifest(text: String, fileName: String = "theme.json"): KettuThemeParseResult {
        if (text.toByteArray(StandardCharsets.UTF_8).size > KettuThemeConstants.MAX_BYTES) {
            return fail("too-large", fileName)
        }
        val cleaned = stripJsoncCommentsAndTrailingCommas(text)
        val root = try {
            PackageJson.parseToJsonElement(cleaned)
        } catch (_: Throwable) {
            return fail("not-json", fileName)
        }
        val obj = root as? JsonObject ?: return fail("not-theme", fileName)

        val formatEl = obj["kettuTheme"] as? JsonPrimitive ?: return fail("not-theme", fileName)
        if (formatEl.isString) return fail("not-theme", fileName)
        val formatNum = formatEl.intOrNull ?: return fail("not-theme", fileName)
        if (formatNum < KettuThemeConstants.FORMAT_V1) return fail("not-theme", fileName)
        if (formatNum > KettuThemeConstants.FORMAT_V2) return fail("newer-format", fileName)
        val isV2 = formatNum == KettuThemeConstants.FORMAT_V2

        val (name, nameErr) = parseOptionalString(obj, "name", MAX_NAME, fileName)
        if (nameErr != null || name == null) return fail("invalid-field", fileName, path = "name")
        if (name.lowercase(Locale.ROOT) == KettuThemeConstants.BUILTIN_ID) {
            return fail("reserved-name", fileName)
        }

        val (author, authorErr) = parseOptionalString(obj, "author", MAX_AUTHOR, fileName)
        if (authorErr != null) return KettuThemeParseResult.Error(authorErr)

        val (version, versionErr) = parseOptionalString(obj, "version", MAX_VERSION, fileName)
        if (versionErr != null) return KettuThemeParseResult.Error(versionErr)
        if (version != null && !VERSION_REGEX.matches(version)) {
            return fail("invalid-field", fileName, path = "version")
        }

        var license: String? = null
        var description: String? = null
        var preview: String? = null
        val ignored = mutableListOf<String>()
        val assetRefs = mutableListOf<KettuThemeAssetRef>()

        fun addIgnored(entry: String) {
            if (ignored.size < MAX_IGNORED) ignored.add(entry)
        }

        val allowedTop = if (isV2) TOP_KEYS_V2 else TOP_KEYS_V1
        for (key in obj.keys) {
            if (key !in allowedTop) addIgnored(key)
        }

        if (isV2) {
            val (lic, licErr) = parseOptionalString(obj, "license", MAX_LICENSE, fileName)
            if (licErr != null) return KettuThemeParseResult.Error(licErr)
            license = lic

            val (desc, descErr) = parseOptionalString(obj, "description", MAX_DESCRIPTION, fileName)
            if (descErr != null) return KettuThemeParseResult.Error(descErr)
            description = desc

            obj["preview"]?.takeIf { it !is JsonNull }?.let { el ->
                val prim = el as? JsonPrimitive
                val raw = prim?.takeIf { it.isString }?.content
                    ?: return fail("invalid-field", fileName, path = "preview")
                val norm = KettuThemePath.normalizeAssetPath(raw)
                    ?: return fail("unsafe-path", fileName, path = "preview")
                preview = norm
                assetRefs.add(KettuThemeAssetRef(norm, setOf(KettuThemeAssetKind.IMAGE), "preview"))
            }
        }

        // Fonts
        val fonts: KettuThemeFonts? = obj["fonts"]?.takeIf { it !is JsonNull }?.let { el ->
            parseFonts(el, isV2, fileName, assetRefs, ::addIgnored)
                ?: return fail("invalid-field", fileName, path = "fonts")
        }

        // Top-level value tokens (v2)
        val topTokens: Map<String, KettuThemeTokenValue>? = if (isV2) {
            obj["tokens"]?.takeIf { it !is JsonNull }?.let { el ->
                val parsed = parseValueTokens(el, "tokens", fileName, ::addIgnored)
                if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
                parsed.first
            }
        } else {
            null
        }

        // Top-level backgrounds (v2)
        val topBackgrounds: Map<String, KettuThemeBackground>? = if (isV2) {
            obj["backgrounds"]?.takeIf { it !is JsonNull }?.let { el ->
                val parsed = parseBackgrounds(el, "backgrounds", fileName, assetRefs, ::addIgnored)
                if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
                parsed.first
            }
        } else {
            null
        }

        // Top-level window (v2)
        val topWindow: KettuThemeWindowStyle? = if (isV2) {
            obj["window"]?.takeIf { it !is JsonNull }?.let { el ->
                val parsed = parseWindowStyle(el, "window", fileName)
                if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
                parsed.first
            }
        } else {
            null
        }

        // Top-level icons (v2)
        val topIcons: KettuThemeIcons? = if (isV2) {
            obj["icons"]?.takeIf { it !is JsonNull }?.let { el ->
                val parsed = parseIcons(el, "icons", fileName, assetRefs)
                if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
                parsed.first
            }
        } else {
            null
        }

        // Top-level sounds (v2)
        val topSounds: Map<String, String>? = if (isV2) {
            obj["sounds"]?.takeIf { it !is JsonNull }?.let { el ->
                val parsed = parseSounds(el, fileName, assetRefs, ::addIgnored)
                if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
                parsed.first
            }
        } else {
            null
        }

        // Variants: Format 1 requires both light & dark; Format 2 requires at least one.
        val lightEl = obj["light"]?.takeIf { it !is JsonNull }
        val darkEl = obj["dark"]?.takeIf { it !is JsonNull }
        if (!isV2) {
            if (lightEl == null) return fail("missing-variant", fileName, variant = "light")
            if (darkEl == null) return fail("missing-variant", fileName, variant = "dark")
        } else {
            if (lightEl == null && darkEl == null) {
                return fail("missing-variant", fileName, variant = "dark")
            }
        }

        val lightVariant = lightEl?.let {
            val parsed = parseVariant(it, "light", isV2, fileName, assetRefs, ::addIgnored)
            if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
            parsed.first
        }
        val darkVariant = darkEl?.let {
            val parsed = parseVariant(it, "dark", isV2, fileName, assetRefs, ::addIgnored)
            if (parsed.second != null) return KettuThemeParseResult.Error(parsed.second!!)
            parsed.first
        }

        val definition = KettuThemeDefinition(
            format = formatNum,
            name = name,
            author = author,
            version = version,
            license = license,
            description = description,
            preview = preview,
            fonts = fonts,
            tokens = topTokens,
            backgrounds = topBackgrounds,
            window = topWindow,
            icons = topIcons,
            sounds = topSounds,
            light = lightVariant,
            dark = darkVariant,
        )
        return KettuThemeParseResult.Ok(
            KettuParsedThemeManifest(
                theme = definition,
                format = formatNum,
                ignored = ignored,
                assetRefs = assetRefs,
            ),
        )
    }

    private fun parseFonts(
        el: JsonElement,
        isV2: Boolean,
        file: String,
        assetRefs: MutableList<KettuThemeAssetRef>,
        addIgnored: (String) -> Unit,
    ): KettuThemeFonts? {
        val obj = el as? JsonObject ?: return null
        val allowed = if (isV2) setOf("ui", "prose", "code", "heading", "faces") else setOf("ui", "prose", "code")
        for (k in obj.keys) {
            if (k !in allowed) addIgnored("fonts.$k")
        }

        val faces = mutableListOf<KettuThemeFontFace>()
        val declaredFamilies = mutableSetOf<String>()
        if (isV2 && obj["faces"] != null && obj["faces"] !is JsonNull) {
            val arr = obj["faces"] as? JsonArray ?: return null
            if (arr.size > MAX_FONT_FACES) return null
            for ((idx, item) in arr.withIndex()) {
                val fObj = item as? JsonObject ?: return null
                val family = (fObj["family"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    ?: return null
                if (!FONT_FAMILY_REGEX.matches(family)) return null
                val rawSrc = (fObj["src"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return null
                val normSrc = KettuThemePath.normalizeAssetPath(rawSrc) ?: return null
                if (KettuThemePath.isDisallowedFont(normSrc)) return null
                val weight = fObj["weight"]?.takeIf { it !is JsonNull }?.let { wEl ->
                    parseFontWeight(wEl) ?: return null
                }
                val style = fObj["style"]?.takeIf { it !is JsonNull }?.let { sEl ->
                    val s = (sEl as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.lowercase(Locale.ROOT)
                    if (s != null && s in FONT_STYLES) s else return null
                }
                faces.add(KettuThemeFontFace(family = family, src = normSrc, weight = weight, style = style))
                declaredFamilies.add(family)
                assetRefs.add(KettuThemeAssetRef(normSrc, setOf(KettuThemeAssetKind.FONT), "fonts.faces[$idx].src"))
            }
        }

        fun roleValue(role: String, bundled: Set<String>): String? {
            val raw = obj[role]?.takeIf { it !is JsonNull } ?: return null
            val prim = raw as? JsonPrimitive ?: return ""
            if (!prim.isString) return ""
            val v = prim.content.trim()
            if (v in bundled) return v
            if (isV2 && (v in declaredFamilies || FONT_FAMILY_REGEX.matches(v))) return v
            return ""
        }

        val ui = roleValue("ui", KettuThemeConstants.bundledUiFonts)
        if (ui == "") return null
        val prose = roleValue("prose", KettuThemeConstants.bundledProseFonts)
        if (prose == "") return null
        val code = roleValue("code", KettuThemeConstants.bundledCodeFonts)
        if (code == "") return null
        val heading = if (isV2) {
            val h = roleValue("heading", KettuThemeConstants.bundledUiFonts)
            if (h == "") return null
            h
        } else {
            null
        }
        return KettuThemeFonts(
            ui = ui,
            prose = prose,
            code = code,
            heading = heading,
            faces = faces.takeIf { it.isNotEmpty() },
        )
    }

    private fun parseFontWeight(el: JsonElement): String? {
        val prim = el as? JsonPrimitive ?: return null
        if (!prim.isString) {
            val n = prim.doubleOrNull ?: return null
            if (!n.isFinite()) return null
            return n.coerceIn(1.0, 1000.0).toInt().toString()
        }
        val parts = prim.content.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > 2) return null
        val nums = parts.map { part ->
            val v = part.toIntOrNull() ?: return null
            v.coerceIn(1, 1000)
        }
        return if (nums.size == 2 && nums[0] > nums[1]) "${nums[1]} ${nums[0]}" else nums.joinToString(" ")
    }

    private fun parseValueTokens(
        el: JsonElement,
        basePath: String,
        file: String,
        addIgnored: (String) -> Unit,
    ): Pair<Map<String, KettuThemeTokenValue>, ThemeFileError?> {
        val obj = el as? JsonObject
            ?: return emptyMap<String, KettuThemeTokenValue>() to
                ThemeFileError("invalid-field", path = basePath, file = file, line = 1)
        val out = LinkedHashMap<String, KettuThemeTokenValue>()
        for ((key, raw) in obj) {
            if (raw is JsonNull) continue
            val spec = KettuThemeValueTokenSpec.all[key]
            if (spec == null) {
                addIgnored("$basePath.$key")
                continue
            }
            val parsed = validateTokenValue(raw, spec)
                ?: return emptyMap<String, KettuThemeTokenValue>() to
                    ThemeFileError("invalid-field", path = "$basePath.$key", file = file, line = 1)
            out[key] = parsed
        }
        return out to null
    }

    private fun validateTokenValue(el: JsonElement, spec: KettuThemeValueTokenSpec): KettuThemeTokenValue? {
        val prim = el as? JsonPrimitive ?: return null
        return when (spec) {
            is KettuThemeValueTokenSpec.Length -> {
                val px = if (prim.isString) {
                    KettuThemeTokenValue.Text(prim.content).lengthPx
                } else {
                    prim.doubleOrNull?.takeIf { it.isFinite() }
                } ?: return null
                KettuThemeTokenValue.Number(px.coerceIn(spec.min, spec.max))
            }
            is KettuThemeValueTokenSpec.Number -> {
                if (prim.isString) return null
                val num = prim.doubleOrNull?.takeIf { it.isFinite() } ?: return null
                KettuThemeTokenValue.Number(num.coerceIn(spec.min, spec.max))
            }
            is KettuThemeValueTokenSpec.EnumValues -> {
                if (!prim.isString) return null
                val v = prim.content.trim()
                if (v in spec.values) KettuThemeTokenValue.Text(v) else null
            }
            is KettuThemeValueTokenSpec.Shadow -> {
                if (!prim.isString) return null
                val v = prim.content.trim()
                if (v.isEmpty() || v.length > MAX_SHADOW || hasControlChar(v)) return null
                KettuThemeTokenValue.Text(v)
            }
        }
    }

    private fun parseBackgrounds(
        el: JsonElement,
        basePath: String,
        file: String,
        assetRefs: MutableList<KettuThemeAssetRef>,
        addIgnored: (String) -> Unit,
    ): Pair<Map<String, KettuThemeBackground>, ThemeFileError?> {
        val obj = el as? JsonObject
            ?: return emptyMap<String, KettuThemeBackground>() to
                ThemeFileError("invalid-field", path = basePath, file = file, line = 1)
        val out = LinkedHashMap<String, KettuThemeBackground>()
        for ((regionKey, raw) in obj) {
            if (raw is JsonNull) continue
            val region = KettuThemeBackgroundRegion.fromWire(regionKey)
            if (region == null) {
                addIgnored("$basePath.$regionKey")
                continue
            }
            val bgObj = raw as? JsonObject
                ?: return emptyMap<String, KettuThemeBackground>() to
                    ThemeFileError("invalid-field", path = "$basePath.$regionKey", file = file, line = 1)
            val rawSrc = (bgObj["src"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return emptyMap<String, KettuThemeBackground>() to
                    ThemeFileError("invalid-field", path = "$basePath.$regionKey.src", file = file, line = 1)
            val normSrc = KettuThemePath.normalizeAssetPath(rawSrc)
                ?: return emptyMap<String, KettuThemeBackground>() to
                    ThemeFileError("unsafe-path", path = "$basePath.$regionKey.src", file = file, line = 1)
            val fit = bgObj["fit"]?.takeIf { it !is JsonNull }?.let { fEl ->
                val fStr = (fEl as? JsonPrimitive)?.takeIf { it.isString }?.content
                KettuThemeBackgroundFit.fromWire(fStr)
                    ?: return emptyMap<String, KettuThemeBackground>() to
                        ThemeFileError("invalid-field", path = "$basePath.$regionKey.fit", file = file, line = 1)
            }
            val position = bgObj["position"]?.takeIf { it !is JsonNull }?.let { pEl ->
                val pStr = (pEl as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?.trim()?.lowercase(Locale.ROOT)?.replace(Regex("\\s+"), " ")
                val valid = when {
                    pStr == null -> null
                    pStr in POSITION_KEYWORDS -> pStr
                    else -> POSITION_PERCENT.matchEntire(pStr)?.let { m ->
                        val x = m.groupValues[1].toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: return@let null
                        val y = m.groupValues[2].toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: return@let null
                        "$x% $y%"
                    }
                }
                valid ?: return emptyMap<String, KettuThemeBackground>() to
                    ThemeFileError("invalid-field", path = "$basePath.$regionKey.position", file = file, line = 1)
            }
            val overlay = bgObj["overlay"]?.takeIf { it !is JsonNull }?.let { oEl ->
                val oStr = (oEl as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                if (oStr == null || oStr.length > MAX_COLOR || ThemeColorRGBA.parse(oStr) == null) {
                    return emptyMap<String, KettuThemeBackground>() to
                        ThemeFileError("invalid-color", path = "$basePath.$regionKey.overlay", file = file, line = 1)
                }
                oStr
            }
            val overlayOpacity = bgObj["overlayOpacity"]?.takeIf { it !is JsonNull }?.let { opEl ->
                val n = (opEl as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                    ?: return emptyMap<String, KettuThemeBackground>() to
                        ThemeFileError("invalid-field", path = "$basePath.$regionKey.overlayOpacity", file = file, line = 1)
                n.coerceIn(0.0, 1.0)
            }
            val blur = bgObj["blur"]?.takeIf { it !is JsonNull }?.let { bEl ->
                val prim = bEl as? JsonPrimitive
                val px = when {
                    prim == null -> null
                    prim.isString -> KettuThemeTokenValue.Text(prim.content).lengthPx
                    else -> prim.doubleOrNull?.takeIf { it.isFinite() }
                } ?: return emptyMap<String, KettuThemeBackground>() to
                    ThemeFileError("invalid-field", path = "$basePath.$regionKey.blur", file = file, line = 1)
                px.coerceIn(0.0, 40.0)
            }
            val opacity = bgObj["opacity"]?.takeIf { it !is JsonNull }?.let { opEl ->
                val n = (opEl as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                    ?: return emptyMap<String, KettuThemeBackground>() to
                        ThemeFileError("invalid-field", path = "$basePath.$regionKey.opacity", file = file, line = 1)
                n.coerceIn(0.0, 1.0)
            }
            out[region.wireValue] = KettuThemeBackground(
                src = normSrc,
                fit = fit,
                position = position,
                overlay = overlay,
                overlayOpacity = overlayOpacity,
                blur = blur,
                opacity = opacity,
            )
            assetRefs.add(
                KettuThemeAssetRef(
                    asset = normSrc,
                    kinds = setOf(KettuThemeAssetKind.IMAGE, KettuThemeAssetKind.SVG, KettuThemeAssetKind.VIDEO),
                    path = "$basePath.$regionKey.src",
                ),
            )
        }
        return out to null
    }

    private fun parseWindowStyle(
        el: JsonElement,
        basePath: String,
        file: String,
    ): Pair<KettuThemeWindowStyle?, ThemeFileError?> {
        val obj = el as? JsonObject
            ?: return null to ThemeFileError("invalid-field", path = basePath, file = file, line = 1)
        val material = obj["material"]?.takeIf { it !is JsonNull }?.let { mEl ->
            val m = (mEl as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            if (m != null && m in WINDOW_MATERIALS) m
            else return null to ThemeFileError("invalid-field", path = "$basePath.material", file = file, line = 1)
        }
        val opacity = obj["opacity"]?.takeIf { it !is JsonNull }?.let { oEl ->
            val n = (oEl as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                ?: return null to ThemeFileError("invalid-field", path = "$basePath.opacity", file = file, line = 1)
            n.coerceIn(0.3, 1.0)
        }
        return KettuThemeWindowStyle(material = material, opacity = opacity) to null
    }

    private fun parseIcons(
        el: JsonElement,
        basePath: String,
        file: String,
        assetRefs: MutableList<KettuThemeAssetRef>,
    ): Pair<KettuThemeIcons?, ThemeFileError?> {
        val obj = el as? JsonObject
            ?: return null to ThemeFileError("invalid-field", path = basePath, file = file, line = 1)

        fun assetPath(key: String, kinds: Set<KettuThemeAssetKind>): Pair<String?, ThemeFileError?> {
            val rawEl = obj[key]?.takeIf { it !is JsonNull } ?: return null to null
            val raw = (rawEl as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return null to ThemeFileError("invalid-field", path = "$basePath.$key", file = file, line = 1)
            val norm = KettuThemePath.normalizeAssetPath(raw)
                ?: return null to ThemeFileError("unsafe-path", path = "$basePath.$key", file = file, line = 1)
            assetRefs.add(KettuThemeAssetRef(norm, kinds, "$basePath.$key"))
            return norm to null
        }

        fun iconMap(key: String): Pair<Map<String, String>?, ThemeFileError?> {
            val rawEl = obj[key]?.takeIf { it !is JsonNull } ?: return null to null
            val mObj = rawEl as? JsonObject
                ?: return null to ThemeFileError("invalid-field", path = "$basePath.$key", file = file, line = 1)
            if (mObj.size > MAX_ICON_MAP) {
                return null to ThemeFileError("invalid-field", path = "$basePath.$key", file = file, line = 1)
            }
            val map = LinkedHashMap<String, String>()
            for ((k, v) in mObj) {
                if (!ICON_KEY_REGEX.matches(k)) {
                    return null to ThemeFileError("invalid-field", path = "$basePath.$key.$k", file = file, line = 1)
                }
                val raw = (v as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return null to ThemeFileError("invalid-field", path = "$basePath.$key.$k", file = file, line = 1)
                val norm = KettuThemePath.normalizeAssetPath(raw)
                    ?: return null to ThemeFileError("unsafe-path", path = "$basePath.$key.$k", file = file, line = 1)
                map[k] = norm
                assetRefs.add(
                    KettuThemeAssetRef(norm, setOf(KettuThemeAssetKind.SVG, KettuThemeAssetKind.IMAGE), "$basePath.$key.$k"),
                )
            }
            return map to null
        }

        val (app, appErr) = assetPath("app", setOf(KettuThemeAssetKind.IMAGE, KettuThemeAssetKind.SVG))
        if (appErr != null) return null to appErr
        val (tray, trayErr) = assetPath("tray", setOf(KettuThemeAssetKind.IMAGE, KettuThemeAssetKind.SVG))
        if (trayErr != null) return null to trayErr
        val (ui, uiErr) = iconMap("ui")
        if (uiErr != null) return null to uiErr
        val (files, filesErr) = iconMap("files")
        if (filesErr != null) return null to filesErr
        val (folders, foldersErr) = iconMap("folders")
        if (foldersErr != null) return null to foldersErr

        return KettuThemeIcons(app = app, tray = tray, ui = ui, files = files, folders = folders) to null
    }

    private fun parseSounds(
        el: JsonElement,
        file: String,
        assetRefs: MutableList<KettuThemeAssetRef>,
        addIgnored: (String) -> Unit,
    ): Pair<Map<String, String>, ThemeFileError?> {
        val obj = el as? JsonObject
            ?: return emptyMap<String, String>() to ThemeFileError("invalid-field", path = "sounds", file = file, line = 1)
        val out = LinkedHashMap<String, String>()
        for ((key, raw) in obj) {
            if (raw is JsonNull) continue
            val scenario = KettuNotificationSoundScenario.fromWire(key)
            if (scenario == null) {
                addIgnored("sounds.$key")
                continue
            }
            val rawPath = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return emptyMap<String, String>() to
                    ThemeFileError("invalid-field", path = "sounds.$key", file = file, line = 1)
            val norm = KettuThemePath.normalizeAssetPath(rawPath)
                ?: return emptyMap<String, String>() to
                    ThemeFileError("unsafe-path", path = "sounds.$key", file = file, line = 1)
            out[scenario.wireValue] = norm
            assetRefs.add(KettuThemeAssetRef(norm, setOf(KettuThemeAssetKind.AUDIO), "sounds.$key"))
        }
        return out to null
    }

    private fun parseVariant(
        el: JsonElement,
        modeName: String,
        isV2: Boolean,
        file: String,
        assetRefs: MutableList<KettuThemeAssetRef>,
        addIgnored: (String) -> Unit,
    ): Pair<KettuThemeVariant, ThemeFileError?> {
        val obj = el as? JsonObject
            ?: return KettuThemeVariant() to ThemeFileError("invalid-field", path = modeName, file = file, line = 1)
        val allowed = if (isV2) {
            setOf("colors", "tokens", "code", "backgrounds", "window", "icons")
        } else {
            setOf("colors", "code")
        }
        for (k in obj.keys) {
            if (k !in allowed) addIgnored("$modeName.$k")
        }

        val colorsEl = obj["colors"]
        val colorsObj = colorsEl as? JsonObject
            ?: return KettuThemeVariant() to
                ThemeFileError("invalid-field", path = "$modeName.colors", file = file, line = 1)
        val colors = LinkedHashMap<String, String>()
        for ((token, raw) in colorsObj) {
            if (raw is JsonNull) continue
            if (token !in KettuThemeConstants.knownColorTokens) {
                addIgnored("$modeName.colors.$token")
                continue
            }
            val str = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                ?: return KettuThemeVariant() to
                    ThemeFileError("invalid-color", path = "$modeName.colors.$token", file = file, line = 1)
            val allowsGradient = isV2 && token in KettuThemeConstants.backgroundColorTokens
            val validColor = str.length <= MAX_COLOR && ThemeColorRGBA.parse(str) != null
            val validGradient = allowsGradient && str.length <= MAX_GRADIENT && ThemeColorRGBA.isSafeGradient(str)
            if (!validColor && !validGradient) {
                return KettuThemeVariant() to
                    ThemeFileError("invalid-color", path = "$modeName.colors.$token", file = file, line = 1)
            }
            colors[token] = str
        }

        val code = obj["code"]?.takeIf { it !is JsonNull }?.let { cEl ->
            val raw = (cEl as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                ?: return KettuThemeVariant() to
                    ThemeFileError("invalid-field", path = "$modeName.code", file = file, line = 1)
            if (CODE_THEME_REGEX.matches(raw)) {
                raw
            } else if (isV2) {
                val norm = KettuThemePath.normalizeAssetPath(raw)
                    ?: return KettuThemeVariant() to
                        ThemeFileError("invalid-field", path = "$modeName.code", file = file, line = 1)
                assetRefs.add(KettuThemeAssetRef(norm, setOf(KettuThemeAssetKind.CODE), "$modeName.code"))
                norm
            } else {
                return KettuThemeVariant() to
                    ThemeFileError("invalid-field", path = "$modeName.code", file = file, line = 1)
            }
        }

        val variantTokens = if (isV2) {
            obj["tokens"]?.takeIf { it !is JsonNull }?.let { tEl ->
                val parsed = parseValueTokens(tEl, "$modeName.tokens", file, addIgnored)
                if (parsed.second != null) return KettuThemeVariant() to parsed.second
                parsed.first
            }
        } else {
            null
        }

        val variantBackgrounds = if (isV2) {
            obj["backgrounds"]?.takeIf { it !is JsonNull }?.let { bEl ->
                val parsed = parseBackgrounds(bEl, "$modeName.backgrounds", file, assetRefs, addIgnored)
                if (parsed.second != null) return KettuThemeVariant() to parsed.second
                parsed.first
            }
        } else {
            null
        }

        val variantWindow = if (isV2) {
            obj["window"]?.takeIf { it !is JsonNull }?.let { wEl ->
                val parsed = parseWindowStyle(wEl, "$modeName.window", file)
                if (parsed.second != null) return KettuThemeVariant() to parsed.second
                parsed.first
            }
        } else {
            null
        }

        val variantIcons = if (isV2) {
            obj["icons"]?.takeIf { it !is JsonNull }?.let { iEl ->
                val parsed = parseIcons(iEl, "$modeName.icons", file, assetRefs)
                if (parsed.second != null) return KettuThemeVariant() to parsed.second
                parsed.first
            }
        } else {
            null
        }

        return KettuThemeVariant(
            colors = colors,
            tokens = variantTokens,
            code = code,
            backgrounds = variantBackgrounds,
            window = variantWindow,
            icons = variantIcons,
        ) to null
    }

    /**
     * Validates a complete Format 1 or Format 2 theme package (`theme.json`, optional `theme.css`,
     * optional `assets/...`) before installation.
     */
    fun validatePackage(files: List<KettuThemePackageFile>): KettuThemePackageResult {
        if (files.isEmpty()) {
            return KettuThemePackageResult.Error(ThemeFileError("not-package", file = "theme.json", line = 1))
        }
        if (files.size > KettuThemeConstants.MAX_PACKAGE_FILES) {
            return KettuThemePackageResult.Error(ThemeFileError("too-large", file = "theme.json", line = 1))
        }

        val ordered = files.sortedBy { it.path }
        val seen = HashSet<String>(ordered.size)
        var totalBytes = 0L
        var manifestFile: KettuThemePackageFile? = null
        var cssFile: KettuThemePackageFile? = null
        val assetEntries = mutableListOf<Triple<KettuThemePackageFile, KettuThemeAssetKind, String>>()

        for (entry in ordered) {
            if (!KettuThemePath.safePackagePath(entry.path)) {
                return KettuThemePackageResult.Error(
                    ThemeFileError("unsafe-path", file = entry.path.take(200), line = 1),
                )
            }
            val key = Normalizer.normalize(entry.path, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            if (!seen.add(key)) {
                return KettuThemePackageResult.Error(ThemeFileError("unsafe-path", file = entry.path, line = 1))
            }
            totalBytes += entry.data.size
            if (totalBytes > KettuThemeConstants.MAX_PACKAGE_BYTES) {
                return KettuThemePackageResult.Error(ThemeFileError("too-large", file = entry.path, line = 1))
            }
            when {
                entry.path == "theme.json" -> {
                    if (entry.data.size > KettuThemeConstants.MAX_BYTES) {
                        return KettuThemePackageResult.Error(
                            ThemeFileError("file-too-large", file = "theme.json", line = 1),
                        )
                    }
                    manifestFile = entry
                }
                entry.path == "theme.css" -> {
                    if (entry.data.size > KettuThemeConstants.MAX_CSS_BYTES) {
                        return KettuThemePackageResult.Error(
                            ThemeFileError("file-too-large", file = "theme.css", line = 1),
                        )
                    }
                    cssFile = entry
                }
                entry.path.startsWith("assets/") -> {
                    if (KettuThemePath.isDisallowedFont(entry.path)) {
                        return KettuThemePackageResult.Error(
                            ThemeFileError("invalid-font", file = entry.path, line = 1),
                        )
                    }
                    val classified = KettuThemePath.classifyAsset(entry.path)
                        ?: return KettuThemePackageResult.Error(
                            ThemeFileError("disallowed-file", file = entry.path, line = 1),
                        )
                    assetEntries.add(Triple(entry, classified.first, classified.second))
                }
                else -> {
                    return KettuThemePackageResult.Error(
                        ThemeFileError("disallowed-file", file = entry.path, line = 1),
                    )
                }
            }
        }

        val manifest = manifestFile
            ?: return KettuThemePackageResult.Error(ThemeFileError("not-package", file = "theme.json", line = 1))
        val manifestText = KettuThemePath.decodeUtf8Strict(manifest.data)
            ?: return KettuThemePackageResult.Error(ThemeFileError("not-json", file = "theme.json", line = 1))

        val parsed = when (val res = parseManifest(manifestText, fileName = "theme.json")) {
            is KettuThemeParseResult.Error -> return KettuThemePackageResult.Error(res.error)
            is KettuThemeParseResult.Ok -> res.manifest
        }

        if (parsed.format == KettuThemeConstants.FORMAT_V1) {
            val extra = cssFile?.path ?: assetEntries.firstOrNull()?.first?.path
            if (extra != null) {
                return KettuThemePackageResult.Error(ThemeFileError("disallowed-file", file = extra, line = 1))
            }
        }

        if (cssFile != null && KettuThemePath.decodeUtf8Strict(cssFile.data) == null) {
            return KettuThemePackageResult.Error(ThemeFileError("css-syntax", file = "theme.css", line = 1))
        }

        val assets = LinkedHashMap<String, KettuThemeAssetKind>()
        for ((file, kind, ext) in assetEntries) {
            if (file.data.size > KettuThemePath.maxBytes(kind)) {
                return KettuThemePackageResult.Error(
                    ThemeFileError("file-too-large", file = file.path, line = 1),
                )
            }
            if (!KettuThemePath.validAssetMagic(kind, ext, file.data)) {
                val errCode = when (kind) {
                    KettuThemeAssetKind.FONT -> "invalid-font"
                    KettuThemeAssetKind.SVG -> "unsafe-svg"
                    else -> "invalid-asset"
                }
                return KettuThemePackageResult.Error(ThemeFileError(errCode, file = file.path, line = 1))
            }
            assets[file.path] = kind
        }

        for (ref in parsed.assetRefs) {
            val foundKind = assets[ref.asset]
                ?: return KettuThemePackageResult.Error(
                    ThemeFileError("missing-asset", asset = ref.asset, path = ref.path, file = "theme.json", line = 1),
                )
            if (foundKind !in ref.kinds) {
                val code = if (ref.kinds.size == 1 && KettuThemeAssetKind.FONT in ref.kinds) {
                    "invalid-font"
                } else {
                    "invalid-asset"
                }
                return KettuThemePackageResult.Error(
                    ThemeFileError(code, path = ref.path, file = "theme.json", line = 1),
                )
            }
        }

        return KettuThemePackageResult.Ok(
            KettuValidatedThemePackage(
                theme = parsed.theme,
                format = parsed.format,
                ignored = parsed.ignored,
                hasCss = cssFile != null,
                assets = assets,
                files = ordered,
            ),
        )
    }

    /**
     * Safely extracts files from a `.zip` theme package with zip-bomb caps and single top-level
     * directory normalization, returning `null` error or list of [KettuThemePackageFile].
     */
    fun extractZipPackage(zipBytes: ByteArray): Pair<List<KettuThemePackageFile>?, ThemeFileError?> {
        if (zipBytes.isEmpty()) {
            return null to ThemeFileError("not-package", file = "theme.json", line = 1)
        }
        if (zipBytes.size > KettuThemeConstants.MAX_PACKAGE_BYTES) {
            return null to ThemeFileError("too-large", file = "theme.json", line = 1)
        }
        val rawEntries = mutableListOf<Pair<String, ByteArray>>()
        var totalBytes = 0L
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name.replace('\\', '/').trimStart('/')
                    if (rawName.split('/').any { it == ".." }) {
                        return null to ThemeFileError("disallowed-file", file = rawName.take(200), line = 1)
                    }
                    if (entry.isDirectory || rawName.isEmpty() ||
                        rawName.startsWith("__MACOSX/") ||
                        rawName.endsWith("/.DS_Store") ||
                        rawName == ".DS_Store"
                    ) {
                        zis.closeEntry()
                        continue
                    }
                    if (rawEntries.size >= KettuThemeConstants.MAX_PACKAGE_FILES) {
                        return null to ThemeFileError("too-large", file = rawName.take(200), line = 1)
                    }
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = zis.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > KettuThemeConstants.MAX_PACKAGE_BYTES) {
                            return null to ThemeFileError("too-large", file = rawName.take(200), line = 1)
                        }
                        out.write(buf, 0, read)
                    }
                    zis.closeEntry()
                    rawEntries.add(rawName to out.toByteArray())
                }
            }
        } catch (_: Throwable) {
            return null to ThemeFileError("not-package", file = "theme.json", line = 1)
        }

        if (rawEntries.isEmpty()) {
            return null to ThemeFileError("not-package", file = "theme.json", line = 1)
        }

        // Strip a single enclosing wrapper folder if every file sits inside it and no root theme.json exists.
        val hasRootManifest = rawEntries.any { it.first == "theme.json" }
        val normalized = if (!hasRootManifest) {
            val firstSegment = rawEntries.first().first.substringBefore('/', "")
            if (firstSegment.isNotEmpty() && rawEntries.all { it.first.startsWith("$firstSegment/") }) {
                rawEntries.map { (path, bytes) ->
                    KettuThemePackageFile(path.removePrefix("$firstSegment/"), bytes)
                }
            } else {
                rawEntries.map { (path, bytes) -> KettuThemePackageFile(path, bytes) }
            }
        } else {
            rawEntries.map { (path, bytes) -> KettuThemePackageFile(path, bytes) }
        }
        return normalized to null
    }
}

// ============================================================================
// Resolved Mobile Radii, Fonts, Backgrounds, and Color Mode Policy
// ============================================================================

/** Clamped corner radii mapped from theme `tokens` onto Android Compose surfaces. */
data class KettuResolvedRadii(
    val hasCustomRadius: Boolean,
    val card: Double,
    val banner: Double,
    val control: Double,
    val pill: Double,
    val codeBlock: Double,
    val composerCard: Double,
    val composerTray: Double,
    val messageUser: Double,
    val tile: Double,
    val modal: Double,
) {
    companion object {
        val BUILT_IN = KettuResolvedRadii(
            hasCustomRadius = false,
            card = 15.0,
            banner = 12.0,
            control = 10.0,
            pill = 999.0,
            codeBlock = 10.0,
            composerCard = 20.0,
            composerTray = 18.0,
            messageUser = 16.0,
            tile = 10.0,
            modal = 20.0,
        )

        /** Resolves radii from a merged theme token map, falling back to [BUILT_IN] when omitted. */
        fun resolve(tokens: Map<String, KettuThemeTokenValue>): KettuResolvedRadii {
            if (tokens.isEmpty()) return BUILT_IN

            fun read(key: String, min: Double, max: Double): Double? =
                tokens[key]?.lengthPx?.coerceIn(min, max)

            val base = read("radius", 0.0, 24.0)
            val cardTok = read("radius-card", 0.0, 32.0) ?: read("radius-2xl", 0.0, 32.0)
            val xlTok = read("radius-xl", 0.0, 28.0)
            val lgTok = read("radius-lg", 0.0, 24.0)
            val mdTok = read("radius-md", 0.0, 18.0)
            val tileTok = read("radius-tile", 0.0, 24.0)
            val modalTok = read("radius-modal", 0.0, 32.0) ?: read("radius-dialog", 0.0, 32.0)
            val pillTok = read("radius-pill", 0.0, 9999.0)
            val buttonTok = read("button-radius", 0.0, 24.0)
            val codeTok = read("code-block-radius", 0.0, 24.0)
            val composerTok = read("composer-radius", 0.0, 32.0)
            val userMsgTok = read("message-user-radius", 0.0, 32.0)

            val hasAny = listOf(
                base, cardTok, xlTok, lgTok, mdTok, tileTok, modalTok, pillTok, buttonTok, codeTok,
                composerTok, userMsgTok,
            ).any { it != null }
            if (!hasAny) return BUILT_IN

            val scale = if (base != null) (base / 6.0).coerceIn(0.0, 2.5) else null

            fun scaled(builtIn: Double, max: Double): Double =
                if (scale != null) (builtIn * scale).coerceIn(0.0, max) else builtIn

            return KettuResolvedRadii(
                hasCustomRadius = true,
                card = cardTok ?: scaled(BUILT_IN.card, 28.0),
                banner = lgTok ?: scaled(BUILT_IN.banner, 24.0),
                control = buttonTok ?: mdTok ?: scaled(BUILT_IN.control, 22.0),
                pill = pillTok?.coerceIn(0.0, 999.0) ?: BUILT_IN.pill,
                codeBlock = codeTok ?: xlTok ?: scaled(BUILT_IN.codeBlock, 24.0),
                composerCard = composerTok ?: scaled(BUILT_IN.composerCard, 30.0),
                composerTray = composerTok ?: scaled(BUILT_IN.composerTray, 28.0),
                messageUser = userMsgTok ?: scaled(BUILT_IN.messageUser, 28.0),
                tile = tileTok ?: scaled(BUILT_IN.tile, 22.0),
                modal = modalTok ?: scaled(BUILT_IN.modal, 32.0),
            )
        }
    }
}

/** Resolved font choice for one typography role on Android. */
sealed class KettuResolvedFontChoice {
    data object Default : KettuResolvedFontChoice()
    data object System : KettuResolvedFontChoice()
    data class BuiltIn(val name: String) : KettuResolvedFontChoice()
    data class PackageFont(val family: String, val assetPath: String) : KettuResolvedFontChoice()
}

data class KettuResolvedFonts(
    val ui: KettuResolvedFontChoice = KettuResolvedFontChoice.Default,
    val prose: KettuResolvedFontChoice = KettuResolvedFontChoice.Default,
    val code: KettuResolvedFontChoice = KettuResolvedFontChoice.Default,
    val heading: KettuResolvedFontChoice = KettuResolvedFontChoice.Default,
) {
    companion object {
        val BUILT_IN = KettuResolvedFonts()

        fun resolve(fonts: KettuThemeFonts?): KettuResolvedFonts {
            if (fonts == null) return BUILT_IN
            val faceMap = LinkedHashMap<String, KettuThemeFontFace>()
            fonts.faces.orEmpty().forEach { face ->
                val norm = KettuThemePath.normalizeAssetPath(face.src) ?: return@forEach
                // Only .ttf and .otf load on Android; .woff2 falls back silently to built-in.
                if (KettuThemePath.isAndroidLoadableFont(norm) && face.family !in faceMap) {
                    faceMap[face.family] = face.copy(src = norm)
                }
            }

            fun resolveRole(raw: String?, bundled: Set<String>): KettuResolvedFontChoice {
                val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return KettuResolvedFontChoice.Default
                if (trimmed == "system") return KettuResolvedFontChoice.System
                if (trimmed in bundled) return KettuResolvedFontChoice.BuiltIn(trimmed)
                val pkgFace = faceMap[trimmed]
                if (pkgFace != null) return KettuResolvedFontChoice.PackageFont(pkgFace.family, pkgFace.src)
                return KettuResolvedFontChoice.Default
            }

            return KettuResolvedFonts(
                ui = resolveRole(fonts.ui, KettuThemeConstants.bundledUiFonts),
                prose = resolveRole(fonts.prose, KettuThemeConstants.bundledProseFonts),
                code = resolveRole(fonts.code, KettuThemeConstants.bundledCodeFonts),
                heading = resolveRole(fonts.heading, KettuThemeConstants.bundledUiFonts),
            )
        }
    }
}

/** Resolved background surface entry ready for Compose rendering. */
data class KettuResolvedBackground(
    val assetPath: String,
    val fit: KettuThemeBackgroundFit,
    val position: String,
    val opacity: Double,
    val blur: Double,
    val overlay: ThemeColorRGBA?,
    val overlayOpacity: Double,
    val staticOnly: Boolean,
)

/** Complete resolved theme properties for one active theme in a given color mode. */
data class KettuResolvedTheme(
    val themeId: String,
    val pinnedMode: KettuThemeMode?,
    val colors: Map<String, ThemeColorRGBA>,
    val radii: KettuResolvedRadii,
    val fonts: KettuResolvedFonts,
    val backgrounds: Map<KettuThemeBackgroundRegion, KettuResolvedBackground>,
    val sounds: Map<KettuNotificationSoundScenario, String>,
) {
    companion object {
        val BUILT_IN = KettuResolvedTheme(
            themeId = KettuThemeConstants.BUILTIN_ID,
            pinnedMode = null,
            colors = emptyMap(),
            radii = KettuResolvedRadii.BUILT_IN,
            fonts = KettuResolvedFonts.BUILT_IN,
            backgrounds = emptyMap(),
            sounds = emptyMap(),
        )
    }
}

/** Pure JVM theme resolver mapping a format 1 or 2 [InstalledTheme] to Android tokens and assets. */
object KettuThemeResolver {
    fun resolve(
        installed: InstalledTheme?,
        mode: KettuThemeMode,
        reduceTransparency: Boolean = false,
        reduceMotion: Boolean = false,
    ): KettuResolvedTheme {
        if (installed == null || installed.id == KettuThemeConstants.BUILTIN_ID) {
            return KettuResolvedTheme.BUILT_IN
        }
        val def = installed.theme
        val effectiveMode = def.pinnedMode ?: mode

        // Colors: parse CSS colors and gradient fallbacks; unmapped tokens fall back to built-in palette.
        val resolvedRawColors = def.resolvedColors(effectiveMode)
        val parsedColors = LinkedHashMap<String, ThemeColorRGBA>(resolvedRawColors.size)
        for ((token, css) in resolvedRawColors) {
            if (token !in KettuThemeConstants.knownColorTokens) continue
            val rgba = if (token in KettuThemeConstants.backgroundColorTokens) {
                ThemeColorRGBA.parseOrGradientFallback(css)
            } else {
                ThemeColorRGBA.parse(css)
            }
            if (rgba != null) parsedColors[token] = rgba
        }

        // Radii: clamped to desktop token bounds; omitted tokens keep built-in radii.
        val radii = KettuResolvedRadii.resolve(def.resolvedTokens(effectiveMode))

        // Fonts: bundled, system, or package .ttf/.otf (unsupported formats like .woff2 fall back silently).
        val fonts = KettuResolvedFonts.resolve(def.fonts)

        // Backgrounds: raster images only; video/SVG ignored; respects reduced transparency & reduced motion.
        val backgrounds = LinkedHashMap<KettuThemeBackgroundRegion, KettuResolvedBackground>()
        if (!reduceTransparency) {
            for ((region, bg) in def.resolvedBackgrounds(effectiveMode)) {
                val norm = KettuThemePath.normalizeAssetPath(bg.src) ?: continue
                if (!KettuThemePath.isSupportedBackgroundImage(norm)) continue
                val overlayColor = bg.overlay?.let { ThemeColorRGBA.parse(it) }
                backgrounds[region] = KettuResolvedBackground(
                    assetPath = norm,
                    fit = bg.fit ?: KettuThemeBackgroundFit.COVER,
                    position = bg.position ?: "center",
                    opacity = (bg.opacity ?: 1.0).coerceIn(0.0, 1.0),
                    blur = (bg.blur ?: 0.0).coerceIn(0.0, 40.0),
                    overlay = overlayColor,
                    overlayOpacity = (bg.overlayOpacity ?: 1.0).coerceIn(0.0, 1.0),
                    staticOnly = reduceMotion,
                )
            }
        }

        // Sounds: playable Android audio formats only; unsupported/invalid paths omitted cleanly.
        val sounds = LinkedHashMap<KettuNotificationSoundScenario, String>()
        def.sounds.orEmpty().forEach { (scenarioKey, rawPath) ->
            val scenario = KettuNotificationSoundScenario.fromWire(scenarioKey) ?: return@forEach
            val norm = KettuThemePath.normalizeAssetPath(rawPath) ?: return@forEach
            if (KettuThemePath.isPlayableAudioOnAndroid(norm)) {
                sounds[scenario] = norm
            }
        }

        return KettuResolvedTheme(
            themeId = installed.id,
            pinnedMode = def.pinnedMode,
            colors = parsedColors,
            radii = radii,
            fonts = fonts,
            backgrounds = backgrounds,
            sounds = sounds,
        )
    }
}

/** User's own color mode preference stored in Settings > Appearance. */
enum class KettuColorModePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * Resolves effective color mode while preserving the user's underlying preference whenever a
 * single-mode theme pins the active mode.
 */
data class KettuColorModePolicy(
    val userPreference: KettuColorModePreference,
    val pinnedMode: KettuThemeMode?,
) {
    val isPinned: Boolean get() = pinnedMode != null

    /** Explicit light/dark override, or `null` when following system appearance. */
    val effectiveOverride: KettuThemeMode?
        get() = pinnedMode ?: when (userPreference) {
            KettuColorModePreference.SYSTEM -> null
            KettuColorModePreference.LIGHT -> KettuThemeMode.LIGHT
            KettuColorModePreference.DARK -> KettuThemeMode.DARK
        }

    fun isDark(systemIsDark: Boolean): Boolean = when (effectiveOverride) {
        KettuThemeMode.LIGHT -> false
        KettuThemeMode.DARK -> true
        null -> systemIsDark
    }
}
