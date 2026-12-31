package com.pillbox.app.update

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

class UpdateFileProvider : FileProvider()

internal class AndroidUpdateInstaller(private val context: Context) {
    private val packages = context.packageManager

    fun verify(apk: File, release: UpdateRelease) {
        try {
            val installed = packages.getPackageInfo(context.packageName, signatureFlags)
            val archive = packages.getPackageArchiveInfo(apk.absolutePath, signatureFlags) ?: throw RejectedApk()
            val installedSigners = installed.signers()
            if (archive.packageName != installed.packageName || archive.versionName != release.versionName ||
                PackageInfoCompat.getLongVersionCode(archive) != release.versionCode ||
                release.versionCode <= PackageInfoCompat.getLongVersionCode(installed) ||
                archive.applicationInfo?.minSdkVersion != release.minSdk ||
                installedSigners.isEmpty() || archive.signers() != installedSigners
            ) throw RejectedApk()
        } catch (error: PackageManager.NameNotFoundException) {
            throw RejectedApk(error)
        } catch (error: IllegalArgumentException) {
            throw RejectedApk(error)
        } catch (error: SecurityException) {
            throw RejectedApk(error)
        }
    }

    fun open(apk: File): InstallHandoff {
        if (!apk.isFile) return InstallHandoff.FileMissing
        return try {
            if (!packages.canRequestPackageInstalls()) {
                val appUri = "package:${context.packageName}".toUri()
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, appUri))
                InstallHandoff.PermissionRequired
            } else {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    clipData = ClipData.newRawUri("PILLBOX APK", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                InstallHandoff.Opened
            }
        } catch (_: ActivityNotFoundException) {
            InstallHandoff.Unavailable
        } catch (_: SecurityException) {
            InstallHandoff.Unavailable
        } catch (_: IllegalArgumentException) {
            InstallHandoff.Unavailable
        }
    }

    @Suppress("DEPRECATION")
    private val signatureFlags: Int
        get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<Signature> =
        if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.toSet().orEmpty()
        else signatures?.toSet().orEmpty()
}

internal enum class InstallHandoff {
    Opened, PermissionRequired, FileMissing, Unavailable,
}
