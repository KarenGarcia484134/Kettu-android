package sh.kettu.kit.model

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Platform-independent parser for `kettu://` deep links and in-thread artifact/session URIs.
 *
 * Aligns with desktop's `kettu://artifact/<id>` location format (`/page/<id>`, `/frame/<id>`,
 * `/file/<path>`, `/section/<slug>[/<n>[-<slug>]]`, `/slide/<n>[-<slug>]`, `/range/<sheet>/<range>`)
 * while preserving OAuth callback detection and producing structured reasons for invalid links.
 */
sealed class KettuLink {
    /** Link to an artifact and an optional sub-location inside it. */
    data class Artifact(
        val artifactId: String,
        val place: Place? = null,
    ) : KettuLink() {
        sealed class Place {
            data class Page(val id: String) : Place()
            data class Frame(val id: String) : Place()
            data class File(val path: String) : Place()
            data class Section(
                val slug: String,
                val paragraphNumber: Int? = null,
                val paragraphSlug: String? = null,
            ) : Place()

            data class Slide(val number: Int, val slug: String? = null) : Place()
            data class Range(val sheet: String, val range: String) : Place()

            /** Encodes this sub-location as a canonical relative path for route state persistence. */
            fun toPathString(): String = when (this) {
                is Page -> "page/$id"
                is Frame -> "frame/$id"
                is File -> "file/" + path.split('/').joinToString("/") { encodeSegment(it) }
                is Section -> buildString {
                    append("section/")
                    append(encodeSegment(slug))
                    if (paragraphNumber != null) {
                        append('/')
                        append(formatNumbered(paragraphNumber, paragraphSlug))
                    }
                }
                is Slide -> "slide/${formatNumbered(number, slug)}"
                is Range -> "range/${encodeSegment(sheet)}/$range"
            }
        }
    }

    /** Link to a session (`kettu://session/<sessionId>` or `kettu://session/<hostId>/<sessionId>`). */
    data class Session(
        val sessionId: String,
        val hostId: String? = null,
    ) : KettuLink()

    /** OAuth redirect callback (`kettu://callback?...` or carrying a `code` query parameter). */
    data object OAuthCallback : KettuLink()

    /** Recognized `kettu://` URI whose route, identifier, or sub-location is unsupported or malformed. */
    data class Invalid(
        val raw: String,
        val reason: InvalidReason,
    ) : KettuLink()

    enum class InvalidReason {
        UNKNOWN_ROUTE,
        INVALID_ARTIFACT_ID,
        INVALID_ARTIFACT_PLACE,
        INVALID_SESSION_ID,
    }

    companion object {
        const val SCHEME_PREFIX = "kettu://"

        private val ARTIFACT_ID_REGEX = Regex("""^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$""")
        private val SESSION_ID_REGEX = Regex("""^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$""")
        private val FRAME_ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,64}$""")
        private val SLUG_REGEX = Regex("""^[\p{L}\p{N}_-]+$""")
        private val NUMBERED_REGEX = Regex("""^([1-9][0-9]{0,5})(?:-(.+))?$""")
        private val RANGE_REGEX = Regex("""^[A-Z]{1,3}[1-9][0-9]{0,6}(?::[A-Z]{1,3}[1-9][0-9]{0,6})?$""")
        private val NON_SLUG_CHARS_REGEX = Regex("""[^\p{L}\p{N}\s_-]""")
        private val SLUG_SPACES_REGEX = Regex("""[\s-]+""")

        private const val MAX_SLUG_CHARS = 120
        private const val MAX_SLIDE_NUMBER = 10_000
        private const val MAX_PARAGRAPH_NUMBER = 100_000
        private const val MAX_SHEET_NAME_CHARS = 120

        /** Returns true when [raw] begins with the `kettu://` scheme and has no control characters. */
        fun isKettuUri(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.length < SCHEME_PREFIX.length) return false
            if (trimmed.any { it == '\n' || it == '\r' || it == '\u0000' }) return false
            return trimmed.regionMatches(0, SCHEME_PREFIX, 0, SCHEME_PREFIX.length, ignoreCase = true)
        }

        /**
         * Parses a `kettu://` URI into a [KettuLink].
         * Returns `null` when [raw] does not use the `kettu://` scheme.
         */
        fun parse(raw: String): KettuLink? {
            val trimmed = raw.trim()
            if (!isKettuUri(trimmed)) return null

            val afterScheme = trimmed.substring(SCHEME_PREFIX.length)
            val hashIdx = afterScheme.indexOf('#')
            val beforeFragment = if (hashIdx >= 0) afterScheme.substring(0, hashIdx) else afterScheme
            val queryIdx = beforeFragment.indexOf('?')
            val authorityAndPath = if (queryIdx >= 0) beforeFragment.substring(0, queryIdx) else beforeFragment
            val rawQuery = if (queryIdx >= 0) beforeFragment.substring(queryIdx + 1) else null

            val slashIdx = authorityAndPath.indexOf('/')
            val host = (if (slashIdx >= 0) authorityAndPath.substring(0, slashIdx) else authorityAndPath)
                .lowercase(Locale.ROOT)
            val path = if (slashIdx >= 0) authorityAndPath.substring(slashIdx) else ""

            if (isOAuthCallback(host, path, rawQuery)) {
                return OAuthCallback
            }

            return when (host) {
                "artifact" -> parseArtifact(trimmed, path)
                "session" -> parseSession(trimmed, path)
                else -> Invalid(trimmed, InvalidReason.UNKNOWN_ROUTE)
            }
        }

        /** Parses a serialized [Artifact.Place.toPathString] back into an [Artifact.Place]. */
        fun parseArtifactPlace(serialized: String?): Artifact.Place? {
            if (serialized.isNullOrBlank()) return null
            val parts = serialized.trimStart('/').trimEnd('/').split('/')
            return parsePlaceParts(parts)
        }

        /**
         * Produces a lowercase hyphen-separated heading slug aligned with desktop `headingSlug`,
         * falling back to `"section"` when no letters or digits remain.
         */
        fun headingSlug(heading: String): String {
            val cleaned = NON_SLUG_CHARS_REGEX
                .replace(heading.lowercase(Locale.ROOT), "")
                .trim()
                .let { SLUG_SPACES_REGEX.replace(it, "-") }
            val limited = limitCodePoints(cleaned, MAX_SLUG_CHARS).trimEnd('-')
            return limited.ifEmpty { "section" }
        }

        /**
         * Finds the 0-based slide index for [place] in [slides], preferring a matching title slug
         * nearest to the requested 1-based slide number and falling back to the 1-based number.
         */
        fun resolveSlideIndex(slides: List<Slide>, place: Artifact.Place.Slide): Int? {
            if (slides.isEmpty()) return null
            val targetNumber = place.number
            val slug = place.slug
            if (slug != null) {
                val matching = slides.indices.filter { idx ->
                    val title = slideTitle(slides[idx])?.takeIf { it.isNotBlank() } ?: return@filter false
                    headingSlug(title) == slug
                }
                if (matching.isNotEmpty()) {
                    return matching.minByOrNull { idx -> kotlin.math.abs((idx + 1) - targetNumber) }
                }
            }
            val byNumber = targetNumber - 1
            return byNumber.takeIf { it in slides.indices }
        }

        private fun slideTitle(slide: Slide): String? = when (val layout = slide.layout) {
            is Slide.Layout.Title -> layout.title
            is Slide.Layout.Section -> layout.title
            is Slide.Layout.Bullets -> layout.title
            is Slide.Layout.TwoColumn -> layout.title
            is Slide.Layout.Image -> layout.title
            is Slide.Layout.Stats -> layout.title
            is Slide.Layout.Table -> layout.title
            is Slide.Layout.Quote -> null
        }

        private fun isOAuthCallback(host: String, path: String, rawQuery: String?): Boolean {
            if (host == "callback" || path.lowercase(Locale.ROOT).contains("callback")) return true
            if (rawQuery.isNullOrEmpty()) return false
            return rawQuery.split('&').any { param ->
                val eq = param.indexOf('=')
                val key = if (eq >= 0) param.substring(0, eq) else param
                key == "code"
            }
        }

        private fun parseArtifact(raw: String, path: String): KettuLink {
            val trimmedPath = path.removePrefix("/").removeSuffix("/")
            if (trimmedPath.isEmpty()) {
                return Invalid(raw, InvalidReason.INVALID_ARTIFACT_ID)
            }
            val parts = trimmedPath.split('/')
            val rawId = parts[0]
            if (!ARTIFACT_ID_REGEX.matches(rawId)) {
                return Invalid(raw, InvalidReason.INVALID_ARTIFACT_ID)
            }
            if (parts.size == 1) {
                return Artifact(artifactId = rawId, place = null)
            }
            val place = parsePlaceParts(parts.drop(1))
                ?: return Invalid(raw, InvalidReason.INVALID_ARTIFACT_PLACE)
            return Artifact(artifactId = rawId, place = place)
        }

        private fun parsePlaceParts(parts: List<String>): Artifact.Place? {
            if (parts.size < 2) return null
            val kind = parts[0]
            if (kind == "file" && parts.size >= 2) {
                val decodedSegments = ArrayList<String>(parts.size - 1)
                for (segment in parts.drop(1)) {
                    val decoded = LocalFileLink.percentDecode(segment) ?: return null
                    if (decoded.isEmpty()) return null
                    decodedSegments.add(decoded)
                }
                val filePath = decodedSegments.joinToString("/")
                return if (ArtifactPaths.pathProblem(filePath) == null && ArtifactPaths.isHtml(filePath)) {
                    Artifact.Place.File(filePath)
                } else {
                    null
                }
            }
            if (kind == "range" && parts.size == 3) {
                val sheet = LocalFileLink.percentDecode(parts[1]) ?: return null
                val range = parts[2]
                return if (isValidSheetName(sheet) && RANGE_REGEX.matches(range)) {
                    Artifact.Place.Range(sheet = sheet, range = range)
                } else {
                    null
                }
            }
            if (kind == "section" && parts.size == 3) {
                val slug = LocalFileLink.percentDecode(parts[1]) ?: return null
                val paragraphRaw = LocalFileLink.percentDecode(parts[2]) ?: return null
                val numbered = readNumbered(paragraphRaw, MAX_PARAGRAPH_NUMBER) ?: return null
                return if (isValidSlug(slug)) {
                    Artifact.Place.Section(
                        slug = slug,
                        paragraphNumber = numbered.first,
                        paragraphSlug = numbered.second,
                    )
                } else {
                    null
                }
            }
            if (parts.size != 2) return null
            val value = LocalFileLink.percentDecode(parts[1]) ?: return null
            return when (kind) {
                "page" -> if (FRAME_ID_REGEX.matches(value)) Artifact.Place.Page(value) else null
                "frame" -> if (FRAME_ID_REGEX.matches(value)) Artifact.Place.Frame(value) else null
                "section" -> if (isValidSlug(value)) Artifact.Place.Section(slug = value) else null
                "slide" -> readNumbered(value, MAX_SLIDE_NUMBER)?.let { (num, slug) ->
                    Artifact.Place.Slide(number = num, slug = slug)
                }
                else -> null
            }
        }

        private fun parseSession(raw: String, path: String): KettuLink {
            val trimmedPath = path.removePrefix("/").removeSuffix("/")
            if (trimmedPath.isEmpty()) {
                return Invalid(raw, InvalidReason.INVALID_SESSION_ID)
            }
            val parts = trimmedPath.split('/')
            return when (parts.size) {
                1 -> {
                    val sessionId = LocalFileLink.percentDecode(parts[0])
                    if (sessionId != null && SESSION_ID_REGEX.matches(sessionId)) {
                        Session(sessionId = sessionId, hostId = null)
                    } else {
                        Invalid(raw, InvalidReason.INVALID_SESSION_ID)
                    }
                }
                2 -> {
                    val hostId = LocalFileLink.percentDecode(parts[0])
                    val sessionId = LocalFileLink.percentDecode(parts[1])
                    if (
                        hostId != null &&
                        sessionId != null &&
                        SESSION_ID_REGEX.matches(hostId) &&
                        SESSION_ID_REGEX.matches(sessionId)
                    ) {
                        Session(sessionId = sessionId, hostId = hostId)
                    } else {
                        Invalid(raw, InvalidReason.INVALID_SESSION_ID)
                    }
                }
                else -> Invalid(raw, InvalidReason.INVALID_SESSION_ID)
            }
        }

        private fun isValidSlug(value: String): Boolean {
            if (value.isEmpty()) return false
            if (value.codePointCount(0, value.length) > MAX_SLUG_CHARS) return false
            return SLUG_REGEX.matches(value)
        }

        private fun isValidSheetName(name: String): Boolean {
            if (name.isEmpty() || name.length > MAX_SHEET_NAME_CHARS) return false
            return name.none { it.code < 0x20 || it.code == 0x7F || it == '/' || it == '\\' }
        }

        private fun readNumbered(value: String, max: Int): Pair<Int, String?>? {
            val match = NUMBERED_REGEX.matchEntire(value) ?: return null
            val number = match.groupValues[1].toIntOrNull() ?: return null
            if (number !in 1..max) return null
            val slug = match.groupValues[2].takeIf { it.isNotEmpty() }
            if (slug != null && !isValidSlug(slug)) return null
            return number to slug
        }

        private fun formatNumbered(number: Int, slug: String?): String =
            if (slug.isNullOrEmpty()) number.toString() else "$number-${encodeSegment(slug)}"

        private fun encodeSegment(segment: String): String =
            URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")

        private fun limitCodePoints(text: String, maxCodePoints: Int): String {
            if (text.codePointCount(0, text.length) <= maxCodePoints) return text
            val endOffset = text.offsetByCodePoints(0, maxCodePoints)
            return text.substring(0, endOffset)
        }
    }
}
