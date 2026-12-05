package com.ecosense.app.feature.advisor

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class LocalModelState(
    val installed: Set<String>,
    val selected: String?,
    val transfer: String? = null,
    val progress: Int = 0,
    val message: String? = null
)

internal class LocalModelStore(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.noBackupFilesDir, "offline-ai")
    private val prefs = app.getSharedPreferences("local-ai-model", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val transferLock = Any()
    private var job: Job? = null
    @Volatile private var activeCall: Call? = null

    private val initial = installedIds()
    private val _state = MutableStateFlow(LocalModelState(initial,
        prefs.getString("selected", LocalModelCatalog.legacy.id)?.takeIf { it in initial }))
    val state = _state.asStateFlow()
    val selected get() = LocalModelCatalog.byId(state.value.selected)

    fun file(model: LocalModel) = File(dir, model.filename)
    private fun installedIds() = LocalModelCatalog.models
        .filter { file(it).isFile && file(it).length() == it.bytes }.map { it.id }.toSet()

    fun markSelected(model: LocalModel) {
        prefs.edit().putString("selected", model.id).apply()
        _state.update { it.copy(selected = model.id, message = "已启用 ${model.name}，可离线使用。") }
    }

    fun remove(model: LocalModel) = synchronized(transferLock) {
        if (state.value.transfer != null || selected == model) return@synchronized
        if (file(model).delete() || !file(model).exists()) {
            _state.update { it.copy(installed = installedIds(), message = "已删除 ${model.name}。") }
        } else message("删除失败，请重试。")
    }

    fun message(text: String?) { _state.update { it.copy(message = text) } }

    fun download(model: LocalModel) = start(model) { installFromNetwork(model) }

    fun import(model: LocalModel, uri: Uri) = start(model) {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException("unreadable document")
        input.use { install(model, it) }
    }

    fun cancel() = synchronized(transferLock) {
        job?.cancel()
        activeCall?.cancel()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun start(model: LocalModel, transfer: suspend () -> Unit) = synchronized(transferLock) {
        if (state.value.transfer != null || model.id in state.value.installed) return@synchronized
        _state.update { it.copy(transfer = model.id, progress = 0, message = null) }
        job = scope.launch(start = CoroutineStart.ATOMIC) {
            var result = "已取消传输。"
            try {
                transfer()
                result = "${model.name} 已就绪，点「使用」切换。"
            } catch (e: CancellationException) {
                throw e
            } catch (e: TransferError) {
                result = e.label
            } catch (_: IOException) {
                result = if (currentCoroutineContext().isActive) {
                    "传输失败。请检查网络或文件后重试；原模型不受影响。"
                } else "已取消传输。"
            } catch (_: SecurityException) {
                result = "无法读取该文件，请用系统文件选择器重新选择。"
            } finally {
                synchronized(transferLock) {
                    activeCall = null
                    _state.update { it.copy(transfer = null, installed = installedIds(), message = result) }
                }
            }
        }
    }

    private fun isUnmetered(): Boolean {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private suspend fun installFromNetwork(model: LocalModel) {
        if (!isUnmetered()) throw TransferError("请连接 Wi-Fi 或不计费网络，再下载模型。")
        val coroutine = currentCoroutineContext()
        val call = client.newCall(Request.Builder().url(model.downloadUrl)
            .header("Accept-Encoding", "identity").build())
        synchronized(transferLock) {
            coroutine.ensureActive()
            activeCall = call
        }
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("missing body")
            if (body.contentLength() >= 0 && body.contentLength() != model.bytes) throw badFile()
            install(model, body.byteStream(), guard = {
                if (!isUnmetered()) throw TransferError("网络已切换为计费网络。请重新连接 Wi-Fi 后重试。")
            })
        }
    }

    private suspend fun install(model: LocalModel, input: InputStream, guard: () -> Unit = {}) {
        if (!dir.isDirectory && !dir.mkdirs()) throw TransferError("无法创建模型目录。")
        if (dir.usableSpace < model.bytes + 32L * 1024 * 1024) {
            throw TransferError("可用存储不足：至少需要 ${model.sizeLabel}，另加少量临时空间。")
        }
        val target = file(model)
        val partial = File(dir, "${model.filename}.part")
        val coroutine = currentCoroutineContext()
        try {
            FileOutputStream(partial).use { output ->
                verifyLocalModelStream(input, output, model.bytes, model.sha256) { bytes ->
                    coroutine.ensureActive()
                    guard()
                    val percent = (bytes * 100 / model.bytes).toInt().coerceIn(0, 99)
                    if (percent != state.value.progress) _state.update { it.copy(progress = percent) }
                }
                output.fd.sync()
            }
            coroutine.ensureActive()
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            partial.delete()
        }
    }
}

private class TransferError(val label: String) : IOException(label)
private fun badFile() = TransferError("文件大小或 SHA-256 不符。请选择目录中对应的 GGUF 版本。")

internal fun verifyLocalModelStream(
    input: InputStream, output: java.io.OutputStream, size: Long, sha256: String,
    onBytes: (Long) -> Unit = {}
) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(256 * 1024)
    var bytes = 0L
    onBytes(0)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        bytes += count
        if (bytes > size) throw badFile()
        onBytes(bytes)
        digest.update(buffer, 0, count)
        output.write(buffer, 0, count)
    }
    if (bytes != size || digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw badFile()
}
