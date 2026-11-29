package sgnv.anubis.app.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import sgnv.anubis.app.BuildConfig
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal fun <T> githubRequest(url: String, accept: String, read: (HttpsURLConnection) -> T): T {
    val connection = (URL(url).openConnection() as HttpsURLConnection).apply {
        setRequestProperty("Accept", accept)
        setRequestProperty("User-Agent", "Anubis/${BuildConfig.VERSION_NAME}")
        connectTimeout = 10_000
        readTimeout = 10_000
    }
    return try {
        read(connection)
    } finally {
        connection.disconnect()
    }
}

enum class ApkStatus { MISSING, INCOMPATIBLE, INVALID }

internal class UpdateApk(private val context: Context) {
    private val directory = File(context.cacheDir, "updates")

    private fun file(asset: UpdateAsset) = File(directory, "${asset.id}.apk")
    fun hasCached(asset: UpdateAsset) = file(asset).isFile

    suspend fun download(info: UpdateInfo, progress: (Int?) -> Unit): File = withContext(Dispatchers.IO) {
        val asset = requireNotNull(info.asset)
        val destination = file(asset)
        check(directory.isDirectory || directory.mkdirs())
        val partial = File.createTempFile("update-", ".apk", directory)
        var saved = false
        try {
            val coroutine = currentCoroutineContext()
            val digest = MessageDigest.getInstance("SHA-256")
            githubRequest(asset.url, "application/octet-stream") { connection ->
                check(connection.responseCode == 200) { "GitHub returned HTTP ${connection.responseCode}" }
                connection.inputStream.use { input ->
                    partial.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var received = 0L
                        var previousPercent = 0
                        while (true) {
                            coroutine.ensureActive()
                            val count = input.read(buffer)
                            if (count == -1) break
                            received += count
                            if (received > asset.size) throw ApkException(ApkStatus.INVALID)
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            val percent = (received * 100 / asset.size).toInt()
                            if (percent != previousPercent) {
                                progress(percent)
                                previousPercent = percent
                            }
                        }
                        verifyBytes(asset, received, digest)
                    }
                }
            }
            progress(null)
            verifyPackage(partial, info)
            coroutine.ensureActive()
            check(partial.renameTo(destination))
            saved = true
            // Keep the APK just verified and clean up older or interrupted downloads.
            directory.listFiles()?.filter { it != destination }?.forEach { it.delete() }
            destination
        } finally {
            if (!saved) partial.delete()
        }
    }

    suspend fun verifyCached(info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val asset = requireNotNull(info.asset)
        val file = file(asset)
        if (!file.isFile) throw ApkException(ApkStatus.MISSING)
        try {
            if (file.length() != asset.size) throw ApkException(ApkStatus.INVALID)
            val coroutine = currentCoroutineContext()
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutine.ensureActive()
                    val count = input.read(buffer)
                    if (count == -1) break
                    digest.update(buffer, 0, count)
                }
            }
            verifyBytes(asset, file.length(), digest)
            verifyPackage(file, info)
            file
        } catch (e: ApkException) {
            file.delete()
            throw e
        }
    }

    private fun verifyBytes(asset: UpdateAsset, size: Long, digest: MessageDigest) {
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (size != asset.size || (asset.sha256 != null && !hash.equals(asset.sha256, ignoreCase = true))) {
            throw ApkException(ApkStatus.INVALID)
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, info: UpdateInfo) {
        val manager = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = manager.getPackageInfo(context.packageName, flags)
        val archive = manager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw ApkException(ApkStatus.INVALID)
        val installedSigners = installed.signingInfo?.apkContentsSigners.orEmpty().toSet()
        val archiveSigners = archive.signingInfo?.apkContentsSigners.orEmpty().toSet()
        val versionMatches = if (BuildConfig.IS_NIGHTLY) {
            archive.versionName?.endsWith("-nightly.${info.latestVersion.removePrefix("nightly ")}", ignoreCase = true) == true
        } else {
            archive.versionName == info.latestVersion
        }
        if (archive.packageName != installed.packageName || !versionMatches ||
            archive.longVersionCode <= installed.longVersionCode ||
            (archive.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) > Build.VERSION.SDK_INT ||
            installedSigners.isEmpty() || installedSigners != archiveSigners
        ) {
            throw ApkException(ApkStatus.INCOMPATIBLE)
        }
    }
}

internal class ApkException(val status: ApkStatus) : Exception(status.name)
