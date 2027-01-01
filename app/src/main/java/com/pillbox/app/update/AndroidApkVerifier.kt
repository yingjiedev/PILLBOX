package com.pillbox.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

internal class AndroidApkVerifier(private val context: Context) {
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

    @Suppress("DEPRECATION")
    private val signatureFlags: Int
        get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<Signature> =
        if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.toSet().orEmpty()
        else signatures?.toSet().orEmpty()
}
