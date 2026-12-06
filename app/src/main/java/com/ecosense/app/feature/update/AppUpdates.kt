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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Offer(
        val update: OfferedUpdate,
        val message: String? = null,
        val confirmMetered: Boolean = false
    ) : UpdateState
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
    // A tap during an automatic check should reuse the request but still show its result.
    @Volatile private var showCheckResult = false
    @Volatile private var transfer: Job? = null
    @Volatile private var downloadCall: Call? = null

    fun dismiss() {
        if (_state.value is UpdateState.Offer || _state.value is UpdateState.Message) _state.value = UpdateState.Idle
    }

    // Called from the UI. Start first to prevent duplicate checks across activity recreation.
    fun check(manual: Boolean) {
        if (!enabled) return
        if (manual) showCheckResult = true
        if (_state.value != UpdateState.Idle) return
        showCheckResult = manual
        val now = System.currentTimeMillis()
        val then = prefs.getLong("last_check", 0L)
        if (!manual && now >= then && now - then < 24 * 60 * 60 * 1000L) return
        prefs.edit().putLong("last_check", now).apply()
        _state.value = UpdateState.Checking
        scope.launch {
            val next = try {
                val update = try {
                    checkApi()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    checkPublic()
                }
                if (update != null) UpdateState.Offer(update)
                else if (showCheckResult) UpdateState.Message("已是最新版本。")
                else UpdateState.Idle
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
                if (showCheckResult) UpdateState.Message("检查更新：$message", showReleaseLink = true) else UpdateState.Idle
            }
            _state.value = next
        }
    }

    private fun checkApi(): OfferedUpdate? {
        val release = parseUpdateRelease(fetchSmall(
            "https://api.github.com/repos/$UPDATE_REPO/releases/latest", 1024L * 1024,
            "application/vnd.github+json"))
        if (isCurrentOrOlderRelease(release, BuildConfig.VERSION_NAME)) return null
        val meta = manifestAsset(release) ?: throw UpdateError("正式版本缺少有效的更新清单。")
        return resolveUpdate(release, fetchManifest(meta), BuildConfig.VERSION_CODE.toLong())
            ?: throw UpdateError("新版本的更新清单不符合校验要求。")
    }

    private fun checkPublic(): OfferedUpdate? {
        val tag = client.newCall(Request.Builder().url(UPDATE_RELEASE_PAGE).head().build())
            .execute().use { response ->
                if (!response.isSuccessful) throw UpdateError("无法读取 GitHub 发布页（HTTP ${response.code}）。")
                tagFromLatestReleasePage(response.request.url.toString())
                    ?: throw UpdateError("无法从 GitHub 发布页识别正式版本。")
            }
        // The exact official Latest redirect determines the version, not parsed HTML.
        val stableRelease = UpdateRelease(tag, false, false, assets = emptyList())
        if (isCurrentOrOlderRelease(stableRelease, BuildConfig.VERSION_NAME)) return null
        val metadata = fetchSmall(publicAssetUrl(tag, "update.json"), 8192)
        val name = "EcoSense-$tag.apk"
        val size = client.newCall(Request.Builder().url(publicAssetUrl(tag, name))
            .header("Accept-Encoding", "identity").head().build()).execute().use { response ->
            if (!response.isSuccessful) throw UpdateError("无法读取安装包大小（HTTP ${response.code}）。")
            response.header("Content-Length")?.toLongOrNull()
                ?: throw UpdateError("无法读取安装包大小。")
        }
        return resolveUpdate(publicRelease(tag, metadata.toByteArray(Charsets.UTF_8).size.toLong(), size),
            metadata, BuildConfig.VERSION_CODE.toLong())
            ?: throw UpdateError("新版本的更新清单不符合校验要求。")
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
    fun startDownload(confirmedMetered: Boolean = false) {
        if (!enabled) return
        val offer = _state.value as? UpdateState.Offer ?: return
        // Consent applies only to the current offer and this attempted transfer.
        val allowMetered = confirmedMetered && offer.confirmMetered
        when (downloadNetworkDecision(allowMetered)) {
            UpdateDownloadDecision.OFFLINE -> {
                _state.value = UpdateState.Offer(offer.update, "当前没有可用的网络，请连接后重试。")
                return
            }
            UpdateDownloadDecision.CONFIRM_METERED -> {
                _state.value = offer.copy(confirmMetered = true)
                return
            }
            UpdateDownloadDecision.PROCEED -> Unit
        }
        _state.value = UpdateState.Downloading(0)
        transfer = scope.launch(start = kotlinx.coroutines.CoroutineStart.ATOMIC) {
            val update = offer.update
            val dir = File(app.cacheDir, "app-updates")
            val part = File(dir, "download.part")
            val result = try {
                requireDownloadNetwork(allowMetered)
                if (!dir.isDirectory && !dir.mkdirs()) throw UpdateError("无法创建下载目录。")
                if (dir.usableSpace < update.asset.size + 16 * 1024 * 1024L) throw UpdateError("手机存储空间不足。")
                val apk = File(dir, update.asset.name)
                val active = currentCoroutineContext()
                try {
                    downloadTo(update.asset.browser_download_url, update, part, active, allowMetered)
                } catch (e: IOException) {
                    active.ensureActive()
                    // Integrity/size or metered-network errors must not be retried on another route.
                    if (e is UpdateError) throw e
                    val alternate = releaseAssetApiUrl(update.asset) ?: throw e
                    _state.value = UpdateState.Downloading(0)
                    downloadTo(alternate, update, part, active, allowMetered, apiAsset = true)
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
            } catch (_: MeteredConfirmationRequired) {
                UpdateState.Offer(update, "网络已切换到计费网络。确认后可重新下载。", confirmMetered = true)
            } catch (e: UpdateError) {
                UpdateState.Offer(update, e.message)
            } catch (e: Exception) {
                val message = when {
                    !currentCoroutineContext().isActive -> "已取消下载。"
                    e is UnknownHostException -> "下载更新：无法解析 GitHub 下载域名。"
                    e is SocketTimeoutException -> "下载更新：连接 GitHub 超时，请重试或打开发布页。"
                    e is IOException && e.message?.contains("HTTP ") == true -> e.message
                    else -> "下载未完成。请检查网络或可用空间后重试。"
                }
                UpdateState.Offer(update, message)
            } finally {
                downloadCall = null
                part.delete()
            }
            _state.value = result
        }
    }

    private fun downloadTo(
        url: String, update: OfferedUpdate, part: File, active: kotlin.coroutines.CoroutineContext,
        allowMetered: Boolean, apiAsset: Boolean = false
    ) {
        requireDownloadNetwork(allowMetered)
        val digest = MessageDigest.getInstance("SHA-256")
        val call = client.newCall(Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
            if (apiAsset) {
                header("Accept", "application/octet-stream")
                header("X-GitHub-Api-Version", "2022-11-28")
            }
        }.build())
        downloadCall = call
        active.ensureActive()
        call.execute().use { response ->
            if (!response.isSuccessful)
                throw IOException("下载安装包失败（HTTP ${response.code}）。")
            if (apiAsset && response.request.url.host == "api.github.com" &&
                response.header("Content-Type").orEmpty().startsWith("application/json", ignoreCase = true))
                throw IOException("GitHub 未返回可下载的安装包。")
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
                        requireDownloadNetwork(allowMetered)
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

    private fun downloadNetworkDecision(allowMetered: Boolean): UpdateDownloadDecision {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        return decideUpdateDownload(
            hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true,
            allowMetered = allowMetered
        )
    }

    private fun requireDownloadNetwork(allowMetered: Boolean) {
        when (downloadNetworkDecision(allowMetered)) {
            UpdateDownloadDecision.OFFLINE -> throw UpdateError("当前没有可用的网络，请连接后重试。")
            UpdateDownloadDecision.CONFIRM_METERED -> throw MeteredConfirmationRequired()
            UpdateDownloadDecision.PROCEED -> Unit
        }
    }
}

private open class UpdateError(message: String) : IOException(message)
private class MeteredConfirmationRequired : UpdateError("请确认使用计费网络。")
private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
