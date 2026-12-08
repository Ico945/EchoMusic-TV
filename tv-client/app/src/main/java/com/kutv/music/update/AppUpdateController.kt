package com.kutv.music.update

import android.content.Context
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val checkedVersion: String) : UpdateUiState
    data class Available(val release: GithubReleaseInfo) : UpdateUiState
    data class Downloading(
        val release: GithubReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState

    data class ReadyToInstall(val release: GithubReleaseInfo, val apkFile: File) : UpdateUiState
    data class PermissionRequired(val release: GithubReleaseInfo, val apkFile: File) : UpdateUiState
    data class Error(val message: String, val release: GithubReleaseInfo? = null) : UpdateUiState
}

val UpdateUiState.hasAvailableUpdate: Boolean
    get() = when (this) {
        is UpdateUiState.Available,
        is UpdateUiState.Downloading,
        is UpdateUiState.ReadyToInstall,
        is UpdateUiState.PermissionRequired,
        -> true
        is UpdateUiState.Error -> release != null
        UpdateUiState.Idle,
        UpdateUiState.Checking,
        is UpdateUiState.UpToDate,
        -> false
    }

class AppUpdateController(
    private val appContext: Context,
    private val client: GithubUpdateClient,
    private val currentVersionName: String,
    private val scope: CoroutineScope,
) {
    private val updatesDir = File(appContext.cacheDir, "updates")
    private val mutableState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = mutableState.asStateFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    init {
        cleanupObsoleteApks()
    }

    fun checkForUpdates(silent: Boolean, onNotify: (String) -> Unit) {
        val current = mutableState.value
        if (current is UpdateUiState.Checking || current is UpdateUiState.Downloading) return
        checkJob?.cancel()
        val previous = current
        if (!silent) {
            mutableState.value = UpdateUiState.Checking
        }
        checkJob = scope.launch {
            try {
                val release = withContext(Dispatchers.IO) {
                    client.fetchLatestRelease(currentVersionName)
                }
                if (AppVersionComparator.isNewer(release.tagName, currentVersionName)) {
                    val cached = File(updatesDir, GithubUpdatePolicy.safeApkFileName(release.tagName))
                    val cachedValid = withContext(Dispatchers.IO) {
                        isCachedApkUsable(cached, release.expectedSha256)
                    }
                    if (cachedValid) {
                        mutableState.value = UpdateUiState.ReadyToInstall(release, cached)
                    } else {
                        mutableState.value = UpdateUiState.Available(release)
                    }
                    if (silent) {
                        onNotify("发现新版本 ${release.tagName}，前往「设置」即可更新")
                    }
                } else {
                    mutableState.value = UpdateUiState.UpToDate(currentVersionName)
                    if (!silent) {
                        onNotify("当前已是最新版本")
                    }
                }
            } catch (e: CancellationException) {
                if (!silent && mutableState.value is UpdateUiState.Checking) {
                    mutableState.value = previous
                }
                throw e
            } catch (_: Exception) {
                if (silent) {
                    mutableState.value = previous
                } else {
                    val msg = "检查更新失败，请检查电视网络后重试"
                    mutableState.value = UpdateUiState.Error(msg)
                    onNotify(msg)
                }
            }
        }
    }

    fun downloadAndInstall(onNotify: (String) -> Unit) {
        val release = when (val current = mutableState.value) {
            is UpdateUiState.Available -> current.release
            is UpdateUiState.ReadyToInstall -> current.release
            is UpdateUiState.PermissionRequired -> current.release
            is UpdateUiState.Error -> current.release
            else -> null
        } ?: return

        if (downloadJob?.isActive == true) return
        val targetFile = File(updatesDir, GithubUpdatePolicy.safeApkFileName(release.tagName))
        mutableState.value = UpdateUiState.Downloading(
            release = release,
            downloadedBytes = 0L,
            totalBytes = release.assetSizeBytes,
        )
        downloadJob = scope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    client.downloadApk(release, targetFile) { done, total ->
                        mutableState.value = UpdateUiState.Downloading(
                            release = release,
                            downloadedBytes = done,
                            totalBytes = if (total > 0L) total else release.assetSizeBytes,
                        )
                    }
                }
                val validationError = withContext(Dispatchers.IO) {
                    ApkInstaller.validateApkForInstall(appContext, downloaded)
                }
                if (validationError != null) {
                    downloaded.delete()
                    mutableState.value = UpdateUiState.Error(validationError, release)
                    onNotify(validationError)
                    return@launch
                }
                mutableState.value = UpdateUiState.ReadyToInstall(release, downloaded)
                installDownloaded(onNotify)
            } catch (e: CancellationException) {
                mutableState.value = UpdateUiState.Available(release)
                throw e
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() && it.any { ch -> ch.code > 127 } }
                    ?: "下载安装包失败，请检查网络后重试"
                mutableState.value = UpdateUiState.Error(msg, release)
                onNotify(msg)
            }
        }
    }

    fun cancelDownload() {
        val current = mutableState.value as? UpdateUiState.Downloading ?: return
        downloadJob?.cancel()
        downloadJob = null
        File(updatesDir, "${GithubUpdatePolicy.safeApkFileName(current.release.tagName)}.tmp").delete()
        mutableState.value = UpdateUiState.Available(current.release)
    }

    fun installDownloaded(onNotify: (String) -> Unit) {
        val (release, apkFile) = when (val current = mutableState.value) {
            is UpdateUiState.ReadyToInstall -> current.release to current.apkFile
            is UpdateUiState.PermissionRequired -> current.release to current.apkFile
            else -> return
        }
        when (val outcome = ApkInstaller.installApk(appContext, apkFile)) {
            ApkInstallOutcome.Launched -> {
                mutableState.value = UpdateUiState.ReadyToInstall(release, apkFile)
            }
            ApkInstallOutcome.PermissionRequired -> {
                mutableState.value = UpdateUiState.PermissionRequired(release, apkFile)
                val opened = ApkInstaller.openUnknownSourcesSettings(appContext)
                onNotify(
                    if (opened) "请允许「EchoMusic」安装未知应用，返回后再点立即安装"
                    else "请在系统设置中允许安装未知应用后再点击立即安装",
                )
            }
            is ApkInstallOutcome.Failed -> {
                val nextRelease = if (apkFile.isFile) release else release
                mutableState.value = UpdateUiState.Error(outcome.message, nextRelease)
                onNotify(outcome.message)
            }
        }
    }

    fun openInstallPermissionSettings(onNotify: (String) -> Unit) {
        if (!ApkInstaller.openUnknownSourcesSettings(appContext)) {
            onNotify("当前电视系统不支持跳转授权页面，请手动在系统设置中开启安装未知应用权限")
        }
    }

    fun refreshPermissionState() {
        val current = mutableState.value as? UpdateUiState.PermissionRequired ?: return
        if (ApkInstaller.canInstallPackages(appContext)) {
            mutableState.value = UpdateUiState.ReadyToInstall(current.release, current.apkFile)
        }
    }

    private fun isCachedApkUsable(file: File, expectedSha256: String?): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (ApkInstaller.validateApkForInstall(appContext, file) != null) {
            file.delete()
            return false
        }
        if (expectedSha256 != null) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            val actual = digest.digest().joinToString("") { "%02X".format(it) }
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                file.delete()
                return false
            }
        }
        return true
    }

    private fun cleanupObsoleteApks() {
        val files = updatesDir.listFiles() ?: return
        for (file in files) {
            if (file.name.endsWith(".tmp", ignoreCase = true)) {
                file.delete()
                continue
            }
            if (file.name.endsWith(".apk", ignoreCase = true)) {
                val tag = file.name.removePrefix("EchoMusic-TV-").removeSuffix(".apk")
                if (!AppVersionComparator.isNewer(tag, currentVersionName)) {
                    file.delete()
                }
            }
        }
    }
}
