package io.github.xzifork.echinos.data.update

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONException
import org.json.JSONObject

/** One published version: its APK for this build, with the size and SHA-256 GitHub states. */
data class AppRelease(val version: String, val url: String, val bytes: Long, val sha256: String) {
    /** The same file, wherever it is downloaded from. */
    fun isSameFile(other: AppRelease?): Boolean = other != null && version == other.version && sha256 == other.sha256
}

/**
 * Where this build's updates are published, and under which file name; the number in the name is the version. The names
 * are the ones release.yml and android-ci.yml give the APKs: a renamed file would cut installed apps off from updates.
 *
 * The debug app is a separate app that no release can update, so it looks at the pre-release `update-test`, which holds a
 * CI build while updating is tried on a phone. The real app never sees it: a pre-release never counts as the latest.
 */
class UpdateChannel(isDebug: Boolean, isNoGooglePlay: Boolean) {
    val address = "https://api.github.com/repos/xzifork/echinos/releases/" + if (isDebug) "tags/update-test" else "latest"

    private val apkName = Regex(
        (if (isDebug) "Echinos-debug-(run[0-9]+)-[0-9a-f]{7}" else "Echinos-([0-9]+\\.[0-9]+\\.[0-9]+)") +
            (if (isNoGooglePlay) "-no-google-play" else "") + "\\.apk",
    )

    /** "0.5.0" or "run812" when [fileName] is an APK of this build, else null. */
    fun versionOf(fileName: String): String? = apkName.matchEntire(fileName)?.groupValues?.get(1)
}

/**
 * Whether [version] ("0.5.0", "run812") is higher than [installed], the app's versionName ("0.4.0", "run800-1a2b3c4").
 * A local build ("dev") has no number, so nothing is newer.
 */
fun isNewerVersion(version: String, installed: String): Boolean {
    val new = versionNumbers(version) ?: return false
    val old = versionNumbers(installed) ?: return false
    return compareNumbers(new, old) > 0
}

private fun versionNumbers(version: String): List<Long>? =
    version.removePrefix("run").substringBefore('-').split('.').map { it.toLongOrNull() ?: return null }

private fun compareNumbers(a: List<Long>, b: List<Long>): Int =
    a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)

sealed interface ReleaseAnswer {
    /** What is published now; it may be the installed version or, after a withdrawn release, an older one. */
    data class Published(val release: AppRelease) : ReleaseAnswer

    /** No internet, or GitHub cannot be reached. */
    data object Unreachable : ReleaseAnswer

    /** GitHub was reached but gave no usable answer, for example after too many requests. */
    data object Refused : ReleaseAnswer

    /** GitHub has no release, or none with an APK for this build: whatever was published is withdrawn. */
    data object NothingPublished : ReleaseAnswer
}

/**
 * Asks GitHub for the newest release of [channel]. Only the app's name is sent. The network security configuration
 * (res/xml/network_security_config.xml) lets the app reach nothing but GitHub.
 */
class GitHubReleases(private val channel: UpdateChannel, private val address: String = channel.address) {

    /** Blocks until GitHub answered or a timeout ended. */
    fun newest(): ReleaseAnswer {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Echinos")
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> parse(connection.inputStream.use { it.readBytes() }.decodeToString())
                HttpURLConnection.HTTP_NOT_FOUND -> ReleaseAnswer.NothingPublished.also { Log.w(TAG, "There is no release") }
                else -> ReleaseAnswer.Refused.also { Log.w(TAG, "GitHub answered $code") }
            }
        } catch (e: Exception) {
            // Whatever goes wrong, also where a phone lets the user take the internet away from an app (SecurityException):
            // the app asks at every opening, so an exception let through would keep it from ever opening again.
            Log.w(TAG, "Could not reach GitHub", e)
            ReleaseAnswer.Unreachable
        } finally {
            connection?.disconnect()
        }
    }

    private fun parse(text: String): ReleaseAnswer = try {
        val assets = JSONObject(text).getJSONArray("assets")
        (0 until assets.length()).mapNotNull { releaseOf(assets.getJSONObject(it)) }
            .maxWithOrNull { a, b -> compareNumbers(versionNumbers(a.version)!!, versionNumbers(b.version)!!) }
            ?.let { ReleaseAnswer.Published(it) }
            ?: ReleaseAnswer.NothingPublished.also { Log.w(TAG, "The release has no APK for this build") }
    } catch (e: JSONException) {
        Log.w(TAG, "GitHub's answer cannot be read", e)
        ReleaseAnswer.Refused
    }

    /** Null for a file that is not an APK of this build, or that cannot be checked after the download. */
    private fun releaseOf(asset: JSONObject): AppRelease? {
        val version = channel.versionOf(asset.getString("name")) ?: return null
        val sha256 = SHA256_DIGEST.matchEntire(asset.optString("digest"))?.groupValues?.get(1) ?: return null
        val bytes = asset.getLong("size")
        if (bytes <= 0 || versionNumbers(version) == null) return null
        return AppRelease(version, asset.getString("browser_download_url"), bytes, sha256)
    }

    private companion object {
        const val TAG = "GitHubReleases"
        const val TIMEOUT_MILLIS = 10_000
        val SHA256_DIGEST = Regex("sha256:([0-9a-f]{64})")
    }
}
