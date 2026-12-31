package com.movtery.zalithlauncher.core

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-wide initialization and event dispatch for the Go launch core.
 *
 * The Go side invokes [NativeCore.CoreCallback.onEvent] from its own goroutines
 * (never the Android main thread), so every callback is forwarded to a
 * thread-safe listener list and logged without touching UI state directly.
 */
object GoCoreBridge {
    private const val TAG = "GoCoreBridge"

    private val listeners = CopyOnWriteArrayList<(JSONObject) -> Unit>()
    private var initialized = false

    val isAvailable: Boolean get() = NativeCore.isAvailable

    fun addListener(listener: (JSONObject) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (JSONObject) -> Unit) {
        listeners.remove(listener)
    }

    fun init(context: Context): String? {
        if (!NativeCore.isAvailable) return null
        synchronized(this) {
            if (initialized) return null
            initialized = true
        }
        return runCatching {
            val filesDir = context.filesDir.absolutePath
            val info = NativeCore.nativeInit(filesDir, NativeCore.CoreCallback { raw ->
                runCatching {
                    val event = JSONObject(raw)
                    listeners.forEach { listener ->
                        runCatching { listener(event) }
                    }
                    if (event.optString("type").startsWith("installer_") ||
                        event.optString("type") == "game_crash"
                    ) {
                        com.movtery.zalithlauncher.utils.logging.Logger.info(TAG, raw)
                    }
                }
            })
            com.movtery.zalithlauncher.utils.logging.Logger.info(TAG, "go-core initialized: $info")
            info
        }.onFailure {
            com.movtery.zalithlauncher.utils.logging.Logger.warning(TAG, "go-core init failed", it)
        }.getOrNull()
    }

    /** Returns the Go heap/GC policy or null when the core is unavailable. */
    fun launchPolicy(ramMb: Int, deviceRamMb: Int, gcProfile: String = "balanced"): LaunchPolicy? {
        if (!NativeCore.isAvailable) return null
        val req = JSONObject().apply {
            put("mode", "manual")
            put("ramMb", ramMb)
            put("deviceRamMb", deviceRamMb)
            put("gcProfile", gcProfile)
        }
        return runCatching {
            val obj = JSONObject(NativeCore.nativeLaunchPolicy(req.toString()))
            if (obj.has("error")) return@runCatching null
            LaunchPolicy(
                xmsMb = obj.getInt("xmsMb"),
                xmxMb = obj.getInt("xmxMb"),
                gcProfile = obj.optString("gcProfile", gcProfile),
                jvmArgs = obj.optJSONArray("jvmArgs")?.let { arr ->
                    List(arr.length()) { idx -> arr.getString(idx) }
                } ?: emptyList(),
                reason = obj.optString("reason", "")
            )
        }.onFailure {
            com.movtery.zalithlauncher.utils.logging.Logger.warning(TAG, "launchPolicy failed", it)
        }.getOrNull()
    }

    data class LaunchPolicy(
        val xmsMb: Int,
        val xmxMb: Int,
        val gcProfile: String,
        val jvmArgs: List<String>,
        val reason: String
    )
}
