package com.movtery.zalithlauncher.core

import com.movtery.zalithlauncher.game.download.engine.DownloadStats
import com.movtery.zalithlauncher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "GoCoreFileDownloader"

/**
 * Real download path backed by `go-core`: ranged chunking for large files,
 * persistent `.part.json` resume, adaptive concurrency/throttling and SHA1
 * verification. Any failure falls back to the existing Kotlin/Rust Fetcher so
 * downloads never regress because of the experimental core.
 */
object GoCoreFileDownloader {
    suspend fun download(
        urls: List<String>,
        targetFile: File,
        sha1: String?,
        expectedSize: Long,
        stats: DownloadStats
    ): Boolean {
        if (!NativeCore.isAvailable || urls.isEmpty()) return false
        val httpUrls = urls.filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
        if (httpUrls.isEmpty()) return false

        val taskId = "go-file-${System.nanoTime()}"
        val req = JSONObject().apply {
            put("urls", org.json.JSONArray(httpUrls))
            put("target", targetFile.absolutePath)
            if (!sha1.isNullOrBlank()) put("sha1", sha1)
            if (expectedSize > 0) put("size", expectedSize)
            put("adaptive", true)
        }

        val reported = AtomicLong(0L)
        val listener: (JSONObject) -> Unit = listener@{ event ->
            if (event.optString("taskId") != taskId) return@listener
            if (event.optString("type") != "download_progress") return@listener
            val data = event.optJSONObject("data") ?: return@listener
            val total = data.optLong("doneBytes", 0L)
            val delta = total - reported.get()
            if (delta > 0 && reported.compareAndSet(reported.get(), total)) {
                stats.addBytes(delta)
            }
        }
        GoCoreBridge.addListener(listener)

        val raw = try {
            withContext(Dispatchers.IO) {
                val watcher = launch {
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching { NativeCore.nativeCancel(taskId) }
                    }
                }
                try {
                    NativeCore.nativeDownloadSingle(taskId, req.toString())
                } finally {
                    watcher.cancel()
                }
            }
        } catch (t: Throwable) {
            Logger.warning(TAG, "go-core download interrupted, falling back to Kotlin engine", t)
            null
        } finally {
            GoCoreBridge.removeListener(listener)
        }

        if (raw.isNullOrBlank()) return false
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return false
        if (obj.has("error")) {
            Logger.warning(TAG, "go-core download failed (${obj.optString("error")}), falling back to Kotlin engine")
            return false
        }
        if (obj.optInt("failed", 0) > 0) {
            Logger.warning(TAG, "go-core reported failed file, falling back to Kotlin engine")
            return false
        }
        val bytes = obj.optLong("bytes", 0L)
        val delta = bytes - reported.get()
        if (delta > 0) stats.addBytes(delta)
        if (expectedSize <= 0) stats.registerBytes(targetFile.length())
        Logger.info(TAG, "go-core downloaded ${targetFile.name} ($bytes bytes, chunked/resumable)")
        return true
    }
}
