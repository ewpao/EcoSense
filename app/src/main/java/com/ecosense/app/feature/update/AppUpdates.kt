package com.ecosense.app.feature.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.ecosense.app.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Offer(val update: OfferedUpdate, val message: String? = null) : UpdateState
    data class Downloading(val progress: Int) : UpdateState
    data class Ready(val update: OfferedUpdate, val file: File, val message: String? = null) : UpdateState
    data class Message(val text: String, val showReleaseLink: Boolean = false) : UpdateState
}

internal class AppUpdates(context: Context) {
    private val app = context.applicationContext
    val enabled = !BuildConfig.DEBUG && app.packageName == UPDATE_PACKAGE
    private val prefs = app.getSharedPreferences("app-updates", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val client = OkHttpClient.Builder().followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()
    @Volatile private var transfer: Job? = null
    @Volatile private var downloadCall: Call? = null

    fun dismiss() {
        if (_state.value is UpdateState.Offer || _state.value is UpdateState.Message) _state.value = UpdateState.Idle
    }

    // Called from the UI. Start first to prevent duplicate checks across activity recreation.
    fun check(manual: Boolean) {
        if (!enabled || _state.value != UpdateState.Idle) return
        val now = System.currentTimeMillis()
        val then = prefs.getLong("last_check", 0L)
        if (!manual && now >= then && now - then < 24 * 60 * 60 * 1000L) return
        prefs.edit().putLong("last_check", now).apply()
        _state.value = UpdateState.Checking
        scope.launch {
            val next = try {
                val release = parseUpdateRelease(fetchSmall(
                    "https://api.github.com/repos/$UPDATE_REPO/releases/latest", 1024L * 1024,
                    "application/vnd.github+json"))
                if (isCurrentOrOlderRelease(release, BuildConfig.VERSION_NAME)) {
                    if (manual) UpdateState.Message("已是最新版本。") else UpdateState.Idle
                } else {
                    val meta = manifestAsset(release)
                        ?: throw UpdateError("正式版本缺少有效的更新清单。")
                    val metadata = fetchManifest(meta)
                    val update = resolveUpdate(release, metadata, BuildConfig.VERSION_CODE.toLong())
                        ?: throw UpdateError("新版本的更新清单不符合校验要求。")
                    UpdateState.Offer(update)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = when (e) {
                    is UpdateError -> e.message ?: "GitHub 更新信息无法读取。"
                    is UnknownHostException -> "无法解析 GitHub 域名，请切换网络后重试。"
                    is SocketTimeoutException -> "连接 GitHub 超时，请稍后重试。"
                    is IOException -> "无法连接 GitHub，请检查网络后重试。"
                    else -> "GitHub 返回的更新信息无法读取。"
                }
                if (manual) UpdateState.Message(message, showReleaseLink = true) else UpdateState.Idle
            }
            _state.value = next
        }
    }

    private fun fetchManifest(asset: UpdateAsset): String {
        releaseAssetApiUrl(asset)?.let { url ->
            try {
                return fetchSmall(url, 8192, apiAsset = true)
            } catch (_: IOException) {
                // Some networks or API responses can only use the public browser asset route.
            }
        }
        return fetchSmall(asset.browser_download_url, 8192)
    }

    private fun fetchSmall(
        url: String, limit: Long, accept: String = "application/octet-stream", apiAsset: Boolean = false
    ): String = client.newCall(Request.Builder().url(url).header("Accept", accept).apply {
        if (apiAsset) header("X-GitHub-Api-Version", "2022-11-28")
    }.build()).execute().use { response ->
            if (apiAsset && response.isSuccessful && response.request.url.host == "api.github.com" &&
                response.header("Content-Type").orEmpty().startsWith("application/json", ignoreCase = true)) {
                throw UpdateError("GitHub 未返回可下载的更新清单。")
            }
            if (!response.isSuccessful) {
                val message = when {
                    response.code == 429 || (response.code == 403 && response.header("X-RateLimit-Remaining") == "0") ->
                        "GitHub 请求过多，请稍后重试。"
                    else -> "GitHub 更新请求失败（HTTP ${response.code}）。"
                }
                throw UpdateError(message)
            }
            val source = response.body?.source() ?: throw UpdateError("GitHub 返回了空的更新信息。")
            if (source.request(limit + 1)) throw UpdateError("GitHub 返回的更新信息超过大小限制。")
            source.readUtf8()
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun startDownload() {
        if (!enabled) return
        val offer = _state.value as? UpdateState.Offer ?: return
        _state.value = UpdateState.Downloading(0)
        transfer = scope.launch(start = kotlinx.coroutines.CoroutineStart.ATOMIC) {
            val update = offer.update
            val dir = File(app.cacheDir, "app-updates")
            val part = File(dir, "download.part")
            val result = try {
                requireUnmetered()
                if (!dir.isDirectory && !dir.mkdirs()) throw UpdateError("无法创建下载目录。")
                if (dir.usableSpace < update.asset.size + 16 * 1024 * 1024L) throw UpdateError("手机存储空间不足。")
                val apk = File(dir, update.asset.name)
                val digest = MessageDigest.getInstance("SHA-256")
                val active = currentCoroutineContext()
                val call = client.newCall(Request.Builder().url(update.asset.browser_download_url)
                    .header("Accept-Encoding", "identity").build())
                downloadCall = call
                active.ensureActive()
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Update APK HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Empty APK")
                    if (body.contentLength() >= 0 && body.contentLength() != update.asset.size)
                        throw UpdateError("安装包大小不匹配。")
                    body.byteStream().use { input ->
                        FileOutputStream(part).use { out ->
                            val buffer = ByteArray(256 * 1024)
                            var total = 0L
                            var prior = -1
                            while (true) {
                                active.ensureActive()
                                requireUnmetered()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > update.asset.size) throw UpdateError("安装包大小不匹配。")
                                digest.update(buffer, 0, count)
                                out.write(buffer, 0, count)
                                val percent = (total * 100 / update.asset.size).toInt().coerceAtMost(99)
                                if (percent != prior) {
                                    _state.value = UpdateState.Downloading(percent)
                                    prior = percent
                                }
                            }
                            if (total != update.asset.size || digest.digest().hex() != update.sha256)
                                throw UpdateError("安装包完整性校验失败，未启动安装。")
                        }
                    }
                }
                active.ensureActive()
                // PackageManager expects a real APK path; this file remains private until explicitly shared.
                if (!part.renameTo(apk)) throw UpdateError("无法保存安装包。")
                if (!matchesInstalled(apk, update)) {
                    apk.delete()
                    throw UpdateError("安装包的包名、版本或发布证书不匹配，未启动安装。")
                }
                active.ensureActive()
                UpdateState.Ready(update, apk)
            } catch (_: CancellationException) {
                UpdateState.Offer(update, "已取消下载。")
            } catch (e: UpdateError) {
                UpdateState.Offer(update, e.message)
            } catch (_: Exception) {
                UpdateState.Offer(update, "下载未完成。请检查网络或可用空间后重试。")
            } finally {
                downloadCall = null
                part.delete()
            }
            _state.value = result
        }
    }

    fun cancelDownload() {
        // Cancel the network call so a blocked read returns promptly.
        transfer?.cancel()
        downloadCall?.cancel()
    }

    fun install(context: Context) {
        if (!enabled) return
        val next = _state.value as? UpdateState.Ready ?: return
        if (!next.file.isFile) {
            _state.value = UpdateState.Offer(next.update, "安装包已被清理，请重新下载。")
            return
        }
        try {
            if (!app.packageManager.canRequestPackageInstalls()) {
                _state.value = next.copy(message = "请允许 EcoSense 安装应用，返回后再点「安装更新」。")
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
                return
            }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", next.file)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {
            _state.value = next.copy(message = "无法打开系统安装器，请从 GitHub Releases 手动安装。")
        }
    }

    fun discardDownload() {
        val ready = _state.value as? UpdateState.Ready ?: return
        ready.file.delete()
        _state.value = UpdateState.Idle
    }

    @Suppress("DEPRECATION")
    private fun matchesInstalled(file: File, update: OfferedUpdate): Boolean {
        val pm = app.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(app.packageName, flags)
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        val expected = signingSet(installed)
        return archive.packageName == app.packageName && archive.versionName == update.version &&
            PackageInfoCompat.getLongVersionCode(archive) == update.versionCode &&
            update.versionCode > PackageInfoCompat.getLongVersionCode(installed) &&
            expected.isNotEmpty() && signingSet(archive) == expected
    }

    @Suppress("DEPRECATION")
    private fun signingSet(info: PackageInfo): Set<String> {
        val values = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return values.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }.toSet()
    }

    private fun requireUnmetered() {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: throw UpdateError("无法检查网络状态。")
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            throw UpdateError("请连接 Wi-Fi 或其他不计费网络，再下载更新。")
    }
}

private class UpdateError(message: String) : IOException(message)
private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
