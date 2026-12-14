package sh.kettu.kit.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

// Per-device offline theme cache: persists this device's chosen theme ID, cached host themes,
// active theme snapshot, and local copies of mapped package assets so the chosen theme applies
// cleanly offline and on cold launch before any computer connects.

@Serializable
data class KettuThemeSelectionRecord(
    val selectedId: String = KettuThemeConstants.BUILTIN_ID,
    val sourceHostId: String? = null,
    val sourceHostName: String? = null,
    val updatedAt: Long = 0L,
)

data class KettuCachedThemesState(
    val selection: KettuThemeSelectionRecord = KettuThemeSelectionRecord(),
    val hostThemes: HostThemes = HostThemes.EMPTY,
    /**
     * Independent cached snapshot of the chosen theme so it survives offline launches even if
     * the host list has not refreshed yet or temporarily switched to another computer.
     */
    val activeSnapshot: InstalledTheme? = null,
    /** Non-null when the chosen theme's cached file was corrupted on disk. */
    val cacheError: String? = null,
) {
    /** Resolves the active installed theme for the current selection, or null for built-in Kettu. */
    val resolvedActiveTheme: InstalledTheme?
        get() {
            if (selection.selectedId == KettuThemeConstants.BUILTIN_ID) return null
            hostThemes.installed.firstOrNull { it.id == selection.selectedId }?.let { return it }
            val snap = activeSnapshot
            if (snap != null && snap.id == selection.selectedId) return snap
            return null
        }
}

/** Disk-backed offline cache for theme packages and per-device selection. */
class KettuThemeCache(
    val rootDirectory: File,
) {
    private val selectionFile: File get() = File(rootDirectory, "selection.json")
    private val hostThemesFile: File get() = File(rootDirectory, "host-themes.json")
    private val packagesDirectory: File get() = File(rootDirectory, "packages")

    /** Loads selection, cached host themes, and the chosen theme snapshot from disk. */
    fun load(): KettuCachedThemesState {
        val selection = readJson<KettuThemeSelectionRecord>(selectionFile) ?: KettuThemeSelectionRecord()
        val hostThemes = readJson<HostThemes>(hostThemesFile) ?: HostThemes.EMPTY

        var activeSnapshot: InstalledTheme? = null
        var cacheError: String? = null
        if (selection.selectedId != KettuThemeConstants.BUILTIN_ID) {
            val dir = packageDirectory(selection.selectedId)
            val snapshotFile = dir?.let { File(it, "installed-theme.json") }
            if (snapshotFile != null && snapshotFile.exists()) {
                val decoded = readJson<InstalledTheme>(snapshotFile)
                if (decoded != null) {
                    activeSnapshot = decoded
                } else {
                    cacheError = "Cached theme snapshot could not be read."
                }
            }
        }
        return KettuCachedThemesState(
            selection = selection,
            hostThemes = hostThemes,
            activeSnapshot = activeSnapshot,
            cacheError = cacheError,
        )
    }

    fun saveSelection(selection: KettuThemeSelectionRecord) {
        writeAtomic(selectionFile, CacheJson.encodeToString(selection).toByteArray(Charsets.UTF_8))
    }

    fun saveHostThemes(themes: HostThemes) {
        writeAtomic(hostThemesFile, CacheJson.encodeToString(themes).toByteArray(Charsets.UTF_8))
    }

    /** Saves a full snapshot of an installed theme into its per-theme package folder on disk. */
    fun saveThemeSnapshot(theme: InstalledTheme) {
        val dir = packageDirectory(theme.id)
            ?: throw IllegalArgumentException("Unsafe theme id: ${theme.id}")
        val target = File(dir, "installed-theme.json")
        writeAtomic(target, CacheJson.encodeToString(theme).toByteArray(Charsets.UTF_8))
    }

    /** Writes one validated package asset (`assets/...`) into the theme's offline cache directory. */
    fun saveAsset(data: ByteArray, themeId: String, relativePath: String): File {
        val target = resolvedAssetFile(themeId, relativePath)
            ?: throw IllegalArgumentException("Unsafe theme asset path: $relativePath")
        writeAtomic(target, data)
        return target
    }

    /** Returns the cached local file for [relativePath] (`assets/...`) if it exists on disk. */
    fun assetFile(themeId: String, relativePath: String): File? {
        val file = resolvedAssetFile(themeId, relativePath) ?: return null
        return if (file.isFile) file else null
    }

    /** Returns all existing cached local files for a list of package-relative asset paths. */
    fun cachedAssets(themeId: String, paths: Collection<String>): Map<String, File> {
        val result = LinkedHashMap<String, File>()
        for (path in paths) {
            val normalized = KettuThemePath.normalizeAssetPath(path) ?: continue
            val file = assetFile(themeId, normalized) ?: continue
            result[normalized] = file
        }
        return result
    }

    /** Removes cached package directories whose theme IDs are not in [keeping]. */
    fun prunePackages(keeping: Set<String>) {
        val entries = packagesDirectory.listFiles() ?: return
        for (entry in entries) {
            if (entry.name !in keeping) {
                entry.deleteRecursively()
            }
        }
    }

    /** Removes a single theme's cached package folder and assets. */
    fun removePackage(themeId: String) {
        packageDirectory(themeId)?.deleteRecursively()
    }

    private fun packageDirectory(themeId: String): File? {
        if (!KettuThemePath.isValidThemeId(themeId) || themeId == KettuThemeConstants.BUILTIN_ID) {
            return null
        }
        return File(packagesDirectory, themeId)
    }

    private fun resolvedAssetFile(themeId: String, relativePath: String): File? {
        val dir = packageDirectory(themeId) ?: return null
        val normalized = KettuThemePath.normalizeAssetPath(relativePath) ?: return null
        val baseCanonical = dir.canonicalFile
        var candidate = baseCanonical
        for (segment in normalized.split('/')) {
            candidate = File(candidate, segment)
        }
        val resolvedCanonical = candidate.canonicalFile
        val basePrefix = baseCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (!resolvedCanonical.path.startsWith(basePrefix)) return null
        return resolvedCanonical
    }

    private inline fun <reified T> readJson(file: File): T? {
        if (!file.isFile) return null
        return runCatching {
            CacheJson.decodeFromString<T>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File(parent ?: rootDirectory, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    companion object {
        private val CacheJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
    }
}
