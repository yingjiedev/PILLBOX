package com.pillbox.app.update

import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

internal const val MAX_MANIFEST_BYTES = 32 * 1024
internal const val MAX_APK_BYTES = 150L * 1024 * 1024
internal const val UPDATE_CACHE_DIR = "app-updates"
private const val MAX_VERSION_CODE = 2_100_000_000L
private val stableVersion = Regex("(0|[1-9][0-9]{0,8})(\\.(0|[1-9][0-9]{0,8})){2}")
private val sha256Hex = Regex("[0-9a-f]{64}")

internal enum class UpdateSource(val title: String) {
    GITHUB("GitHub"),
    CNB("CNB 国内镜像"),
}

internal data class UpdateRelease(
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val size: Long,
    val sha256: String,
    val notes: String,
) {
    val tag get() = "v$versionName"
    val apkName get() = "PILLBOX-$versionName.apk"

    fun compareWith(installedCode: Long, deviceApi: Int): UpdateStatus = when {
        versionCode <= installedCode -> UpdateStatus.Current
        minSdk > deviceApi -> UpdateStatus.Incompatible(this)
        else -> UpdateStatus.Available(this)
    }

    companion object {
        fun parse(text: String): UpdateRelease {
            try {
                val json = JSONObject(text)
                if (json.wholeNumber("schema") != 1L) throw InvalidRelease()
                val versionName = json.get("versionName") as? String ?: throw InvalidRelease()
                val versionCode = json.wholeNumber("versionCode")
                val minSdk = json.wholeNumber("minSdk")
                val size = json.wholeNumber("size")
                val sha256 = json.get("sha256") as? String ?: throw InvalidRelease()
                val notes = json.get("notes") as? String ?: throw InvalidRelease()
                if (!stableVersion.matches(versionName) || versionCode !in 1..MAX_VERSION_CODE ||
                    minSdk !in 26L..Int.MAX_VALUE.toLong() || size !in 1..MAX_APK_BYTES ||
                    !sha256Hex.matches(sha256) || notes.length > 2000
                ) throw InvalidRelease()
                return UpdateRelease(versionName, versionCode, minSdk.toInt(), size, sha256, notes)
            } catch (error: JSONException) {
                throw InvalidRelease(error)
            }
        }

        private fun JSONObject.wholeNumber(key: String): Long = when (val number = get(key)) {
            is Int -> number.toLong()
            is Long -> number
            else -> throw InvalidRelease()
        }
    }
}

internal sealed interface UpdateStatus {
    data object Current : UpdateStatus
    data class Incompatible(val release: UpdateRelease) : UpdateStatus
    data class Available(val release: UpdateRelease) : UpdateStatus
}

internal class InvalidRelease(cause: Throwable? = null) : IOException(cause)

internal class UpdateNotPublished : IOException()

internal data class CheckedUpdate(val source: UpdateSource, val status: UpdateStatus)

private const val GITHUB_RELEASES = "https://github.com/yingjiedev/PILLBOX/releases"

internal class UpdateEndpoint(val source: UpdateSource, private val base: String) {
    val manifestUrl get() = "$base/latest/download/latest.json"
    fun apkUrl(release: UpdateRelease) = "$base/download/${release.tag}/${release.apkName}"

    fun allowsHost(host: String): Boolean = when (source) {
        UpdateSource.GITHUB -> host in githubHosts
        UpdateSource.CNB -> host in cnbHosts
    }

    companion object {
        private val githubHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
        private val cnbHosts = setOf("cnb.cool", "asset.cnb.cool")

        fun configured(cnbRepository: String): List<UpdateEndpoint> = buildList {
            add(UpdateEndpoint(UpdateSource.GITHUB, GITHUB_RELEASES))
            if (cnbRepository.isNotEmpty()) {
                add(UpdateEndpoint(UpdateSource.CNB, "https://cnb.cool/$cnbRepository/-/releases"))
            }
        }
    }
}
