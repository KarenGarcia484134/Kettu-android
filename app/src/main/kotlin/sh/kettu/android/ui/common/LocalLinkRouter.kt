package sh.kettu.android.ui.common

import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.session.inferImageMimeType
import sh.kettu.kit.client.readMediaWithFallback
import sh.kettu.kit.model.KettuLink
import sh.kettu.kit.model.LocalFileLink
import sh.kettu.kit.model.MediaKind
import sh.kettu.kit.model.MediaRead
import sh.kettu.kit.model.MediaReferences

/**
 * Pure routing decision produced when the user taps a Markdown link inside a session thread,
 * side chat, or Markdown file preview.
 */
internal sealed class LinkTapDecision {
    /** Navigate to `AppRoute.FileViewer` for a file inside the current project. */
    data class OpenProjectFile(val relativePath: String, val line: Int? = null) : LinkTapDecision()

    /** Open a remote image in the full-screen `ImageViewerDialog` via `media.read`. */
    data class OpenMediaImage(val path: String, val title: String) : LinkTapDecision()

    /** Route an in-app `kettu://` deep link through `AppModel.handleIncomingUri()`. */
    data class OpenKettuUri(val uri: String) : LinkTapDecision()

    /** Prompt confirmation before launching an external `http://`, `https://`, or `mailto:` URI. */
    data class ConfirmExternalUrl(val url: String) : LinkTapDecision()

    /** Show a localized in-app toast (by `KettuStrings` key) without calling system `ACTION_VIEW`. */
    data class ShowNotice(val messageKey: String) : LinkTapDecision()

    /** Ignore silently (for empty targets or in-page `#anchor` fragments). */
    data object Ignore : LinkTapDecision()
}

/**
 * Classifies and routes a tapped Markdown link [rawUrl] in either a session thread
 * ([relativeToFile] == null, [allowOutOfProjectMedia] == true) or a Markdown file preview
 * ([relativeToFile] != null, [allowOutOfProjectMedia] == false).
 */
internal fun routeLinkTap(
    rawUrl: String,
    projectPath: String?,
    relativeToFile: String? = null,
    allowOutOfProjectMedia: Boolean = relativeToFile == null,
): LinkTapDecision {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        return LinkTapDecision.Ignore
    }

    if (KettuLink.isKettuUri(trimmed)) {
        return LinkTapDecision.OpenKettuUri(trimmed)
    }

    val normalizedProject = projectPath?.trim()?.takeIf { it.isNotEmpty() }
    if (LocalFileLink.isLocalTarget(trimmed) && normalizedProject == null) {
        return LinkTapDecision.ShowNotice("Can't open this file link.")
    }

    val action = LocalFileLink.classify(
        rawTarget = trimmed,
        projectPath = normalizedProject,
        relativeToFile = relativeToFile,
    )
    if (action != null) {
        val project = normalizedProject ?: return LinkTapDecision.ShowNotice("Can't open this file link.")
        return when (action) {
            is LocalFileLink.Action.ProjectFile -> {
                LinkTapDecision.OpenProjectFile(relativePath = action.relativePath, line = action.line)
            }
            is LocalFileLink.Action.Media -> {
                val projectRel = LocalFileLink.resolveProjectRelativePath(
                    raw = trimmed,
                    projectPath = project,
                    relativeToFile = relativeToFile,
                )
                when (action.kind) {
                    MediaKind.IMAGE -> {
                        if (allowOutOfProjectMedia) {
                            LinkTapDecision.OpenMediaImage(
                                path = projectRel ?: action.path,
                                title = MediaReferences.displayName(action.path),
                            )
                        } else if (projectRel != null) {
                            LinkTapDecision.OpenMediaImage(
                                path = projectRel,
                                title = MediaReferences.displayName(projectRel),
                            )
                        } else {
                            outOfProjectMediaNotice(trimmed)
                        }
                    }
                    MediaKind.VIDEO -> {
                        if (projectRel != null) {
                            LinkTapDecision.OpenProjectFile(relativePath = projectRel, line = null)
                        } else if (allowOutOfProjectMedia) {
                            LinkTapDecision.ShowNotice("Can't play this here")
                        } else {
                            outOfProjectMediaNotice(trimmed)
                        }
                    }
                    MediaKind.AUDIO, MediaKind.OTHER -> {
                        if (projectRel != null) {
                            LinkTapDecision.OpenProjectFile(relativePath = projectRel, line = null)
                        } else {
                            LinkTapDecision.ShowNotice("Can't play this here")
                        }
                    }
                }
            }
            is LocalFileLink.Action.Audio -> {
                val projectRel = LocalFileLink.resolveProjectRelativePath(
                    raw = trimmed,
                    projectPath = project,
                    relativeToFile = relativeToFile,
                )
                if (projectRel != null) {
                    LinkTapDecision.OpenProjectFile(relativePath = projectRel, line = null)
                } else if (allowOutOfProjectMedia) {
                    LinkTapDecision.ShowNotice("Can't play this here")
                } else {
                    outOfProjectMediaNotice(trimmed)
                }
            }
            is LocalFileLink.Action.Unreadable -> {
                val key = when (action.reason) {
                    LocalFileLink.UnreadableReason.OUTSIDE_PROJECT -> "This file is outside the project."
                    LocalFileLink.UnreadableReason.TRAVERSAL,
                    LocalFileLink.UnreadableReason.INVALID,
                    -> "Can't open this file link."
                }
                LinkTapDecision.ShowNotice(key)
            }
        }
    }

    if (LocalFileLink.isExternalLink(trimmed)) {
        return LinkTapDecision.ConfirmExternalUrl(trimmed)
    }

    return LinkTapDecision.ShowNotice("Cannot open link")
}

private fun outOfProjectMediaNotice(rawPath: String): LinkTapDecision.ShowNotice {
    val display = LocalFileLink.displayPath(rawPath)
    val isExplicitOutside = LocalFileLink.isFileUri(rawPath) ||
        display.startsWith("/") ||
        display.startsWith("~/") ||
        display.startsWith("~\\") ||
        display.matches(Regex("""^[a-zA-Z]:[\\/].*"""))
    val key = if (isExplicitOutside) {
        "This file is outside the project."
    } else {
        "Can't open this file link."
    }
    return LinkTapDecision.ShowNotice(key)
}

/** Creates a [ViewerImage] backed by host `media.read` with candidate fallback. */
internal fun createRemoteMediaViewerImage(
    host: HostModel,
    projectPath: String,
    path: String,
    title: String,
    sessionId: String?,
): ViewerImage = ViewerImage(
    id = "media:${host.id}:$projectPath:$path",
    mimeType = inferImageMimeType(title),
    title = title,
    load = {
        loadRemoteMediaImageBytes(
            host = host,
            projectPath = projectPath,
            path = path,
            sessionId = sessionId,
        )
    },
)

/** Reads full image bytes from the host via `media.read`, falling back across encoded/decoded candidates. */
internal suspend fun loadRemoteMediaImageBytes(
    host: HostModel,
    projectPath: String,
    path: String,
    sessionId: String?,
): ByteArray {
    return when (val read = host.client.readMediaWithFallback(projectPath, path, sessionId = sessionId)) {
        is MediaRead.Granted -> read.bytes.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException(KettuStrings.t("The picture has no content"))
        MediaRead.NotFound -> throw IllegalStateException(KettuStrings.t("Media file not found"))
        MediaRead.Forbidden -> throw IllegalStateException(KettuStrings.t("Media file is not accessible"))
        MediaRead.NotMedia -> throw IllegalStateException(KettuStrings.t("File is not a supported image"))
        is MediaRead.Unsupported -> throw IllegalStateException(KettuStrings.tf("Unsupported media response: %@", read.kind))
    }
}
