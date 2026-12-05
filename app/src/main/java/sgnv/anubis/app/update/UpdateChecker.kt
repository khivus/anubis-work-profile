package sgnv.anubis.app.update

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import sgnv.anubis.app.BuildConfig
import java.net.URI

object UpdateChecker {
    private const val API = "https://api.github.com/repos/khivus/anubis-work-profile/releases"
    private const val PREFS = "settings"
    private const val KEY_ENABLED = "update_check_enabled"
    private const val KEY_INCLUDE_PRERELEASES = "update_include_prereleases"
    private const val KEY_LAST_CHECK_MS = "update_last_check_ms"
    private const val KEY_SKIPPED_VERSION = "update_skipped_version"
    private const val MIN_INTERVAL_MS = 60 * 60 * 1000L
    private const val MAX_APK_BYTES = 100 * 1024 * 1024L
    private val nightlyName = Regex("""anubis-nightly-([0-9a-f]+)\.apk""", RegexOption.IGNORE_CASE)
    private val versionTag = Regex("""v?(\d+(?:\.\d+)+(?:-[a-zA-Z0-9.-]+)?)""")
    private val sha256 = Regex("[0-9a-fA-F]{64}")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }

    fun isIncludePrereleases(context: Context, versionName: String) =
        prefs(context).getBoolean(KEY_INCLUDE_PRERELEASES, versionName.contains('-'))

    fun setIncludePrereleases(context: Context, enabled: Boolean) =
        prefs(context).edit { putBoolean(KEY_INCLUDE_PRERELEASES, enabled) }

    fun skipVersion(context: Context, version: String) =
        prefs(context).edit { putString(KEY_SKIPPED_VERSION, version) }

    fun isDue(context: Context): Boolean {
        val elapsed = System.currentTimeMillis() - prefs(context).getLong(KEY_LAST_CHECK_MS, 0)
        return elapsed !in 0 until MIN_INTERVAL_MS
    }

    suspend fun check(context: Context, currentVersion: String, includePreviews: Boolean): UpdateInfo? = withContext(Dispatchers.IO) {
        val result = if (BuildConfig.IS_NIGHTLY) {
            fetch("$API/tags/nightly") { body ->
                body?.let { parseRelease(JSONObject(it), currentVersion, includePreviews = true) }
            }
        } else {
            fetch("$API?per_page=100") { body ->
                val list = JSONArray(body ?: "[]")
                val candidates = (0 until list.length()).mapNotNull {
                    parseRelease(list.getJSONObject(it), currentVersion, includePreviews)
                }
                val newest = Comparator<UpdateInfo> { a, b ->
                    UpdateInfo.compareVersions(a.latestVersion, b.latestVersion)
                }
                candidates.filter { it.asset != null && it.isUpdateAvailable }.maxWithOrNull(newest)
                    ?: candidates.maxWithOrNull(newest)
            }
        }
        prefs(context).edit { putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()) }
        result
    }

    private fun <T> fetch(url: String, parse: (String?) -> T): T =
        githubRequest(url, "application/vnd.github+json") { connection ->
            when (val status = connection.responseCode) {
                200 -> connection.inputStream.bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
                404 -> parse(null)
                else -> error("GitHub returned HTTP $status")
            }
        }

    private fun parseRelease(json: JSONObject, currentVersion: String, includePreviews: Boolean): UpdateInfo? {
        val tag = json.optString("tag_name")
        if (json.optBoolean("draft") || (tag == "nightly") != BuildConfig.IS_NIGHTLY) return null
        val version = if (BuildConfig.IS_NIGHTLY) null
        else versionTag.matchEntire(tag)?.groupValues?.get(1) ?: return null
        if (!includePreviews && (json.optBoolean("prerelease") || version?.contains('-') == true)) return null

        val releaseUrl = json.optString("html_url").takeIf(::isReleaseUrl) ?: return null
        val assets = json.optJSONArray("assets") ?: JSONArray()
        val asset = (0 until assets.length()).mapNotNull { index ->
            val entry = assets.getJSONObject(index)
            val name = entry.optString("name")
            val nameMatches = when {
                BuildConfig.IS_NIGHTLY -> nightlyName.matches(name)
                else -> matchesUpdateApk(name, requireNotNull(version), BuildConfig.DEBUG)
            }
            if (nameMatches) parseAsset(entry, name) else null
        }.maxByOrNull { it.id }
        val latest = version ?: asset?.name?.let {
            nightlyName.matchEntire(it)?.groupValues?.get(1)?.let { commit -> "nightly ${commit.lowercase()}" }
        } ?: return null

        return UpdateInfo(
            latestVersion = latest,
            currentVersion = currentVersion,
            releaseUrl = releaseUrl,
            asset = asset,
            releaseNotes = json.optString("body").takeUnless { json.isNull("body") }.orEmpty(),
        )
    }

    private fun parseAsset(entry: JSONObject, name: String): UpdateAsset? {
        val url = entry.optString("browser_download_url")
        val digest = entry.optString("digest").takeUnless { entry.isNull("digest") || it.isBlank() }
        val hash = digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        val id = entry.optLong("id")
        val size = entry.optLong("size")
        if (id <= 0 || size !in 1..MAX_APK_BYTES || entry.optString("state") != "uploaded" ||
            !isReleaseUrl(url) || (digest != null && (hash == null || !sha256.matches(hash)))
        ) return null
        return UpdateAsset(id, name, url, size, hash)
    }

    fun shouldNotify(context: Context, info: UpdateInfo): Boolean {
        if (!info.isUpdateAvailable) return false
        val skipped = prefs(context).getString(KEY_SKIPPED_VERSION, null) ?: return true
        if (BuildConfig.IS_NIGHTLY) return info.latestVersion != skipped
        return UpdateInfo.compareVersions(info.latestVersion, skipped) > 0
    }
}

internal fun isReleaseUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val path = uri.path ?: return false
    return uri.scheme == "https" && uri.host.equals("github.com", ignoreCase = true) &&
        uri.rawUserInfo == null && uri.port == -1 &&
        (path.startsWith("/khivus/anubis-work-profile/releases/", ignoreCase = true) ||
            path.startsWith("/khivus/anubis/releases/", ignoreCase = true))
}

internal fun matchesUpdateApk(name: String, version: String, debug: Boolean): Boolean {
    val variant = if (debug) "debug" else "release"
    return name.equals("anubis-$version-$variant.apk", ignoreCase = true) ||
        name.equals("anubis-work-profile-$version-$variant.apk", ignoreCase = true)
}
