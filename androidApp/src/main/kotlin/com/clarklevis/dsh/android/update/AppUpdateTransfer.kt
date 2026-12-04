package com.clarklevis.dsh.android.update

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.content.pm.PackageInfoCompat
import com.clarklevis.dsh.android.AndroidCacheDiskManager
import com.clarklevis.dsh.android.AndroidCacheStorage
import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.android.platform.LocalAppLog
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class UpdateTransferProgress(val detail: String, val percent: Int? = null)

internal data class DownloadedApk(val file: File, val lease: Closeable)

internal class AppUpdateTransfer(private val context: Context) {
    private val cacheStorage = AndroidCacheStorage.shared(context.applicationContext)
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).build()
    private val canInstallUpdates = supportsInPlaceUpdates(
        context.packageName,
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    )

    suspend fun download(
        release: AndroidRelease,
        progress: suspend (UpdateTransferProgress) -> Unit
    ): DownloadedApk {
        check(supportsUpdateChecks(context.packageName)) { appText("当前为独立测试版本，请在正式版中检查更新") }
        val directory = File(context.cacheDir, AndroidCacheDiskManager.UPDATES)
        val lease = cacheStorage.access {
            check(cacheStorage.safeManagedDirectory(directory) && cacheStorage.canRemove(directory)) {
                appText("安装器仍在使用缓存安装包，请稍后再试")
            }
            cacheStorage.lease(directory)
        }
        var ready = false
        val partial = File(directory, AndroidCacheDiskManager.UPDATE_PART)
        val identity = File(directory, AndroidCacheDiskManager.UPDATE_CHECKPOINT)
        val target = File(directory, "update.apk")
        // 只有可用发布清单中的 SHA-256 验证为同一份 APK 时，才跨请求或下载源复用字节。
        val key = release.digest?.takeIf { it.matches(Regex("sha256:[0-9a-fA-F]{64}")) && release.size > 0 }
            ?.let { "${it.lowercase()}:${release.size}" }
        try {
            directory.mkdirs()
            val matching = key != null && identity.isFile && identity.readText() == key
            if (!matching) {
                check(!partial.exists() || partial.delete()) { appText("无法保存安装包") }
                check(!target.exists() || target.delete()) { appText("无法保存安装包") }
                if (key != null) identity.writeText(key) else identity.delete()
            }
            if (matching && target.length() == release.size) {
                if (runCatching { verify(target, release) }.getOrElse { error ->
                        if (error is CancellationException) throw error
                        false
                    }) {
                    ready = true
                    return DownloadedApk(target, lease)
                }
                check(target.delete()) { appText("无法保存安装包") }
            }
            suspend fun downloadFrom(url: String) {
                coroutineContext.ensureActive()
                if (partial.length() != release.size || key == null) {
                    val offset = partial.length().takeIf { key != null && it in 1 until release.size } ?: 0
                    if (!receive(url, release.size, partial, offset, progress)) {
                        receive(url, release.size, partial, 0, progress)
                    }
                }
                try {
                    verify(partial, release)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    check(!partial.exists() || partial.delete()) { appText("无法保存安装包") }
                    throw error
                }
            }
            val fallback = release.fallbackUrl
            if (fallback == null) downloadFrom(release.url)
            else withUpdateFallback(
                primary = { downloadFrom(release.url) },
                fallback = {
                    progress(UpdateTransferProgress(appText("加速源下载失败，正在切换 GitHub…")))
                    downloadFrom(fallback)
                }
            )
            coroutineContext.ensureActive()
            check(!target.exists() || target.delete()) { appText("无法保存安装包") }
            check(partial.renameTo(target)) { appText("无法保存安装包") }
            ready = true
            return DownloadedApk(target, lease)
        } finally {
            if (key == null) partial.delete()
            if (!ready) lease.close()
        }
    }

    private suspend fun receive(
        url: String,
        expectedSize: Long,
        partial: File,
        offset: Long,
        progress: suspend (UpdateTransferProgress) -> Unit
    ): Boolean {
        val host = url.toHttpUrl().host
        progress(UpdateTransferProgress(appText("正在连接下载源 %1\$s…", host), updateDownloadPercent(offset, expectedSize)))
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
            if (offset > 0) header("Range", "bytes=$offset-")
        }.build()
        return client.newCall(request).withUpdateResponse { response ->
            if (response.code == 416 && offset > 0) return@withUpdateResponse false
            check(response.isSuccessful) { appText("下载失败（%1\$s）", response.code) }
            val append = response.code == 206 && offset > 0
            if (response.code == 206 && !matchesApkContentRange(response.header("Content-Range"), offset, expectedSize)) {
                if (offset > 0) return@withUpdateResponse false
                error(appText("安装包大小异常"))
            }
            val body = response.body ?: error(appText("下载内容为空"))
            val start = if (append) offset else 0L
            if (append) LocalAppLog.i("AppUpdate", "Resuming APK offset=$offset size=$expectedSize")
            val size = expectedSize.takeIf { it > 0 } ?: body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(partial, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = start
                    var lastProgressAt = SystemClock.elapsedRealtime()
                    var lastProgressBytes = start
                    var spaceCheckedAt = start
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        coroutineContext.ensureActive()
                        total += count
                        check(size <= 0 || total <= size) { appText("安装包大小异常") }
                        if (total >= spaceCheckedAt) {
                            check(cacheStorage.canWriteTemporary(maxOf(count.toLong(), minOf(size - total, 1024 * 1024L)))) {
                                appText("可用存储空间不足")
                            }
                            spaceCheckedAt = total + 1024 * 1024L
                        }
                        output.write(buffer, 0, count)
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastProgressAt >= 500 || total == size) {
                            val speed = (total - lastProgressBytes) * 1000 / maxOf(1, now - lastProgressAt)
                            val percent = updateDownloadPercent(total, size)
                            val label = if (percent != null) appText("正在下载 %1\$s%", percent)
                                else appText("正在下载 %1\$s MB", total / 1024 / 1024)
                            val downloaded = Formatter.formatShortFileSize(context, total)
                            val expected = if (size > 0) Formatter.formatShortFileSize(context, size) else "—"
                            progress(UpdateTransferProgress(
                                "$label · $downloaded / $expected\n${Formatter.formatShortFileSize(context, speed)}/s · $host",
                                percent
                            ))
                            lastProgressAt = now
                            lastProgressBytes = total
                        }
                    }
                    check((size <= 0 || total == size) && total > 0) { appText("安装包下载不完整") }
                }
            }
            true
        }
    }

    private suspend fun verify(file: File, release: AndroidRelease): Boolean {
        release.digest?.takeIf { it.startsWith("sha256:") }?.let { expected ->
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    hash.update(buffer, 0, count)
                }
            }
            check(hash.digest().joinToString("") { "%02x".format(it) }.equals(expected.removePrefix("sha256:"), ignoreCase = true)) {
                appText("安装包校验失败")
            }
        }
        validateApk(file, release)
        return true
    }

    @Suppress("DEPRECATION")
    private fun validateApk(file: File, release: AndroidRelease) {
        val flags = when {
            !canInstallUpdates -> 0
            Build.VERSION.SDK_INT >= 28 -> PackageManager.GET_SIGNING_CERTIFICATES
            else -> PackageManager.GET_SIGNATURES
        }
        val archive = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: error(appText("无效的 APK 安装包"))
        check(archive.packageName == context.packageName) { appText("安装包不属于当前应用") }
        release.versionCode?.let { expected ->
            check(PackageInfoCompat.getLongVersionCode(archive) == expected && archive.versionName == release.version) {
                appText("安装包版本与更新配置不一致")
            }
        }
        if (!canInstallUpdates) return
        val current = context.packageManager.getPackageInfo(context.packageName, flags)
        check(PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(current)) { appText("安装包构建号未高于当前版本") }
        val archiveSignatures = if (Build.VERSION.SDK_INT >= 28) archive.signingInfo?.apkContentsSigners else archive.signatures
        val currentSignatures = if (Build.VERSION.SDK_INT >= 28) current.signingInfo?.apkContentsSigners else current.signatures
        check(!archiveSignatures.isNullOrEmpty() && !currentSignatures.isNullOrEmpty() &&
            archiveSignatures.toSet() == currentSignatures.toSet()) { appText("安装包签名不一致，无法覆盖安装") }
    }
}

internal fun matchesApkContentRange(header: String?, offset: Long, total: Long): Boolean =
    total > offset && header == "bytes $offset-${total - 1}/$total"

private fun updateDownloadPercent(bytes: Long, total: Long): Int? =
    if (total > 0) (bytes.toDouble() * 100 / total).toInt().coerceIn(0, 100) else null
