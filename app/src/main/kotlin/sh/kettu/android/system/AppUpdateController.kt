package sh.kettu.android.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import sh.kettu.android.BuildConfig
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.update.AndroidReleaseInfo
import sh.kettu.kit.update.AppUpdateHelper
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Android 应用内在线更新状态机。
 */
sealed class AppUpdateState {
    /** 初始空闲态。 */
    data object Idle : AppUpdateState()

    /** 正在向官方下载服务检查新版本。 */
    data class Checking(val manual: Boolean) : AppUpdateState()

    /** 已确认当前即为最新版本。 */
    data class UpToDate(val checkedAtMs: Long) : AppUpdateState()

    /** 发现高于本机的新版本。 */
    data class Available(val release: AndroidReleaseInfo) : AppUpdateState()

    /** 正在流式下载新版本 APK。 */
    data class Downloading(
        val release: AndroidReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState() {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    /** 正在比对安装包 SHA-256 完整性摘要。 */
    data class Verifying(val release: AndroidReleaseInfo) : AppUpdateState()

    /** 系统尚未授予“允许安装来自此来源的应用”权限，等待用户开启后自动继续。 */
    data class NeedsInstallPermission(
        val release: AndroidReleaseInfo,
        val apkFile: File,
    ) : AppUpdateState()

    /** 安装包已下载并通过 SHA-256 校验，随时可再次拉起系统安装器。 */
    data class ReadyToInstall(
        val release: AndroidReleaseInfo,
        val apkFile: File,
    ) : AppUpdateState()

    /** 检查或下载失败。 */
    data class Failed(
        val message: String,
        val release: AndroidReleaseInfo? = null,
    ) : AppUpdateState()
}

/**
 * Android 应用内在线更新管理器：
 * - 自动节流（6 小时）与手动检查 `https://download.kettu.sh/android/latest.json`；
 * - 流式下载 APK 并实时汇报进度，边下边算 SHA-256 严格验签，防止坏包与中间人篡改；
 * - 自动处理 Android 8.0+ 未知来源安装权限引导，从设置返回后自动续拉系统安装器；
 * - 升级完成后自动清理旧缓存 APK。
 */
class AppUpdateController(
    private val context: Context,
    private val latestUrl: String = AppUpdateHelper.DEFAULT_LATEST_URL,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updatesDir = File(context.cacheDir, "updates")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    /** 最近一次检测到的可升级新版本（即便用户点击“跳过此版本”，关于页依然可手动触发）。 */
    private val _availableRelease = MutableStateFlow<AndroidReleaseInfo?>(null)
    val availableRelease: StateFlow<AndroidReleaseInfo?> = _availableRelease.asStateFlow()

    /** 控制全局更新弹窗是否展示。 */
    private val _dialogVisible = MutableStateFlow(false)
    val dialogVisible: StateFlow<Boolean> = _dialogVisible.asStateFlow()

    private var activeJob: Job? = null

    init {
        cleanupStaleApks()
    }

    /** 清理缓存目录里早于当前已安装版本的临时 APK 与未完成分片。 */
    fun cleanupStaleApks() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!updatesDir.exists()) return@runCatching
                val current = BuildConfig.VERSION_NAME
                updatesDir.listFiles()?.forEach { file ->
                    if (file.name.endsWith(".part")) {
                        file.delete()
                    } else if (file.name.startsWith("Kettu-") && file.name.endsWith(".apk")) {
                        val ver = file.name.removePrefix("Kettu-").removeSuffix(".apk")
                        if (!AppUpdateHelper.isNewer(ver, current)) {
                            file.delete()
                        }
                    }
                }
            }
        }
    }

    /**
     * 向官方下载服务检查是否有新版本。
     * - [manual] 为 false 时遵守 6 小时节流且尊重用户选择的“跳过此版本”；
     * - [manual] 为 true 时立即请求并在发现新版本时主动弹出更新对话框。
     */
    fun checkForUpdates(manual: Boolean = false) {
        val currentState = _state.value
        if (currentState is AppUpdateState.Downloading || currentState is AppUpdateState.Verifying) {
            if (manual) _dialogVisible.value = true
            return
        }
        if (currentState is AppUpdateState.Checking) return

        val now = System.currentTimeMillis()
        if (!manual) {
            val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
            if (now - lastCheck < AUTO_CHECK_INTERVAL_MS) return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = AppUpdateState.Checking(manual = manual)
            val result = withContext(Dispatchers.IO) { fetchLatestRelease() }
            result.onSuccess { remote ->
                prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
                if (remote != null && AppUpdateHelper.isNewer(remote.version, BuildConfig.VERSION_NAME)) {
                    _availableRelease.value = remote
                    _state.value = AppUpdateState.Available(remote)
                    val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)
                    if (manual || skipped != remote.version) {
                        _dialogVisible.value = true
                    }
                } else {
                    _availableRelease.value = null
                    _state.value = AppUpdateState.UpToDate(System.currentTimeMillis())
                }
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                if (manual) {
                    _state.value = AppUpdateState.Failed(
                        message = err.message ?: defaultCheckFailureMessage(),
                        release = _availableRelease.value,
                    )
                } else {
                    // 静默自动检查失败不打扰用户
                    _state.value = _availableRelease.value?.let { AppUpdateState.Available(it) }
                        ?: AppUpdateState.Idle
                }
            }
        }
    }

    /** 打开更新弹窗（如用户从“关于”页点击已有更新提示）。 */
    fun openDialog() {
        val known = _availableRelease.value
        if (_state.value is AppUpdateState.Idle && known != null) {
            _state.value = AppUpdateState.Available(known)
        }
        _dialogVisible.value = true
    }

    /** 仅收起更新弹窗（若正在下载则保持后台下载）。 */
    fun dismissDialog() {
        _dialogVisible.value = false
    }

    /** 记录跳过指定版本，静默检查时不再反复弹窗提醒。 */
    fun skipVersion(version: String) {
        prefs.edit().putString(KEY_SKIPPED_VERSION, version).apply()
        _dialogVisible.value = false
    }

    /** 取消正在进行的下载任务并恢复为可更新态。 */
    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
        val release = _availableRelease.value
        _state.value = if (release != null) AppUpdateState.Available(release) else AppUpdateState.Idle
    }

    /** 开始流式下载新版本 APK、校验 SHA-256 并在通过后自动拉起系统安装器。 */
    fun downloadAndInstall(release: AndroidReleaseInfo) {
        if (!AppUpdateHelper.isTrustedDownloadUrl(release.url)) {
            _state.value = AppUpdateState.Failed(
                message = if (KettuStrings.isChinese()) "更新包来源不受信任，已拒绝下载。" else "Untrusted update URL.",
                release = release,
            )
            return
        }
        if (release.sha256.isNullOrBlank()) {
            _state.value = AppUpdateState.Failed(
                message = if (KettuStrings.isChinese()) {
                    "服务端缺少 SHA-256 校验值，请稍后重试或前往官网下载。"
                } else {
                    "Missing SHA-256 checksum for this release. Try again later or download from kettu.sh."
                },
                release = release,
            )
            return
        }

        activeJob?.cancel()
        _dialogVisible.value = true
        activeJob = scope.launch {
            val targetApk = File(updatesDir, "Kettu-${release.version}.apk")
            // 若本地已有同名完整安装包，先复验 SHA-256，命中直接秒装
            val cachedOk = withContext(Dispatchers.IO) {
                if (targetApk.isFile && targetApk.length() > 0L) {
                    val existingHash = computeFileSha256(targetApk)
                    AppUpdateHelper.verifySha256(existingHash, release.sha256)
                } else {
                    false
                }
            }
            if (cachedOk) {
                launchOrAskPermission(release, targetApk)
                return@launch
            }

            _state.value = AppUpdateState.Downloading(
                release = release,
                downloadedBytes = 0L,
                totalBytes = release.sizeBytes,
            )

            val downloadResult = withContext(Dispatchers.IO) {
                runCatching {
                    updatesDir.mkdirs()
                    val partFile = File(updatesDir, "Kettu-${release.version}.apk.part")
                    if (partFile.exists()) partFile.delete()

                    val req = Request.Builder()
                        .url(release.url)
                        .header("User-Agent", userAgent())
                        .get()
                        .build()

                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                        val finalUrl = resp.request.url.toString()
                        if (!AppUpdateHelper.isTrustedDownloadUrl(finalUrl)) {
                            throw SecurityException("Redirected to untrusted host")
                        }
                        val body = resp.body ?: throw IllegalStateException("Empty response")
                        val total = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes
                        val digest = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        var lastUiEmitMs = 0L
                        val buffer = ByteArray(16 * 1024)

                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    digest.update(buffer, 0, read)
                                    downloaded += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastUiEmitMs >= 120L || downloaded == total) {
                                        lastUiEmitMs = now
                                        _state.value = AppUpdateState.Downloading(
                                            release = release,
                                            downloadedBytes = downloaded,
                                            totalBytes = maxOf(total, downloaded),
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }

                        _state.value = AppUpdateState.Verifying(release)
                        val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                        if (!AppUpdateHelper.verifySha256(actualHex, release.sha256)) {
                            partFile.delete()
                            throw SecurityException(
                                if (KettuStrings.isChinese()) {
                                    "安装包 SHA-256 校验失败，已自动丢弃，请重试。"
                                } else {
                                    "Package SHA-256 verification failed. The download was discarded."
                                },
                            )
                        }

                        if (targetApk.exists()) targetApk.delete()
                        if (!partFile.renameTo(targetApk)) {
                            partFile.copyTo(targetApk, overwrite = true)
                            partFile.delete()
                        }
                        targetApk
                    }
                }
            }

            downloadResult.onSuccess { apkFile ->
                launchOrAskPermission(release, apkFile)
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                _state.value = AppUpdateState.Failed(
                    message = err.message ?: if (KettuStrings.isChinese()) "下载更新失败，请检查网络后重试。" else "Failed to download update.",
                    release = release,
                )
            }
        }
    }

    /** 前往系统设置开启“允许安装来自 Kettu 的应用”权限页。 */
    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Activity 回到前台时调用：若用户刚刚授予了安装权限，自动续拉系统安装器。 */
    fun onActivityResumed() {
        val current = _state.value
        if (current is AppUpdateState.NeedsInstallPermission && canRequestPackageInstalls()) {
            launchInstallerIntent(current.release, current.apkFile)
        }
    }

    /** 在就绪状态下再次主动拉起系统安装器。 */
    fun retryInstall() {
        when (val current = _state.value) {
            is AppUpdateState.ReadyToInstall -> launchOrAskPermission(current.release, current.apkFile)
            is AppUpdateState.NeedsInstallPermission -> launchOrAskPermission(current.release, current.apkFile)
            is AppUpdateState.Available -> downloadAndInstall(current.release)
            is AppUpdateState.Failed -> current.release?.let { downloadAndInstall(it) } ?: checkForUpdates(manual = true)
            else -> Unit
        }
    }

    private fun launchOrAskPermission(release: AndroidReleaseInfo, apkFile: File) {
        if (!canRequestPackageInstalls()) {
            _state.value = AppUpdateState.NeedsInstallPermission(release, apkFile)
            return
        }
        launchInstallerIntent(release, apkFile)
    }

    private fun launchInstallerIntent(release: AndroidReleaseInfo, apkFile: File) {
        if (!apkFile.isFile) {
            _state.value = AppUpdateState.Available(release)
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        }.getOrElse { err ->
            _state.value = AppUpdateState.Failed(
                message = err.message ?: if (KettuStrings.isChinese()) "无法准备安装包。" else "Unable to prepare installer.",
                release = release,
            )
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
            _state.value = AppUpdateState.ReadyToInstall(release, apkFile)
        }.onFailure { err ->
            _state.value = AppUpdateState.Failed(
                message = err.message ?: if (KettuStrings.isChinese()) "无法拉起系统安装器。" else "Unable to launch package installer.",
                release = release,
            )
        }
    }

    private fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    private fun fetchLatestRelease(): Result<AndroidReleaseInfo?> = runCatching {
        val req = Request.Builder()
            .url(latestUrl)
            .header("User-Agent", userAgent())
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@runCatching null
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val text = resp.body?.string().orEmpty()
            AppUpdateHelper.parseLatestJson(text)
                ?: throw IllegalStateException(
                    if (KettuStrings.isChinese()) "更新信息格式无效。" else "Invalid update metadata.",
                )
        }
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun userAgent(): String =
        AppUpdateHelper.buildUserAgent(
            version = BuildConfig.VERSION_NAME,
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
        )

    private fun defaultCheckFailureMessage(): String =
        if (KettuStrings.isChinese()) "检查更新失败，请检查网络连接。" else "Couldn't check for updates. Check your connection."

    companion object {
        private const val PREFS_NAME = "kettu_app_update_prefs"
        private const val KEY_LAST_CHECK_MS = "last_check_ms"
        private const val KEY_SKIPPED_VERSION = "skipped_version"
        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
