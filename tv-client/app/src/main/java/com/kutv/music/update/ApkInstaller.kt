package com.kutv.music.update

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

sealed interface ApkInstallOutcome {
    data object Launched : ApkInstallOutcome
    data object PermissionRequired : ApkInstallOutcome
    data class Failed(val message: String) : ApkInstallOutcome
}

object ApkInstaller {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun validateApkForInstall(context: Context, apkFile: File): String? {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return "安装包文件不存在，请重新下载"
        }
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } ?: return "安装包解析失败，可能已损坏，请重新下载"

        val basePackage = context.packageName.removeSuffix(".debug")
        if (packageInfo.packageName != context.packageName && packageInfo.packageName != basePackage) {
            return "安装包包名与当前应用不一致，已取消安装"
        }
        return null
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun installApk(context: Context, apkFile: File): ApkInstallOutcome {
        val validationError = validateApkForInstall(context, apkFile)
        if (validationError != null) {
            apkFile.delete()
            return ApkInstallOutcome.Failed(validationError)
        }
        if (!canInstallPackages(context)) {
            val permissionSettingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )
            if (permissionSettingsIntent.resolveActivity(context.packageManager) != null) {
                return ApkInstallOutcome.PermissionRequired
            }
        }
        val contentUri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        }.getOrElse {
            return ApkInstallOutcome.Failed("无法生成安装包分享路径，请重试")
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, APK_MIME_TYPE)
            clipData = ClipData.newRawUri("apk", contentUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(viewIntent)
            return ApkInstallOutcome.Launched
        } catch (_: ActivityNotFoundException) {
            @Suppress("DEPRECATION")
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                clipData = ClipData.newRawUri("apk", contentUri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            }
            return try {
                context.startActivity(installIntent)
                ApkInstallOutcome.Launched
            } catch (_: ActivityNotFoundException) {
                ApkInstallOutcome.Failed("当前电视系统不支持应用内安装，请通过 U 盘安装")
            }
        } catch (_: Exception) {
            return ApkInstallOutcome.Failed("拉起系统安装器失败，请重试")
        }
    }
}
