package com.movtery.zalithlauncher.core

import android.content.Context
import android.os.Build
import com.movtery.zalithlauncher.game.path.GamePathManager
import com.movtery.zalithlauncher.utils.logging.Logger
import org.json.JSONObject
import java.io.File

/**
 * One-click diagnostic archive export backed by `nativeExportBundle`.
 *
 * Collects the selected log, recent Minecraft crash reports and device info
 * into a single ZIP. All secrets (access tokens, bearer auth, passwords) are
 * redacted inside the Go core before the archive is written.
 */
object GoCoreDiagnostic {
    private const val TAG = "GoCoreDiagnostic"

    fun export(context: Context, logFile: File, diagnosisJson: String? = null): File? {
        if (!NativeCore.isAvailable) return null
        val outDir = context.getExternalFilesDir("diagnostics") ?: File(context.filesDir, "diagnostics")
        val crashDir = runCatching { File(GamePathManager.currentPath.value, "crash-reports") }
            .getOrNull()
        val deviceInfo = buildString {
            append("product=AstraGo\n")
            append("device=${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("android=${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("abi=${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}\n")
            append("logFile=${logFile.name}\n")
        }
        val req = JSONObject().apply {
            put("outputDir", outDir.absolutePath)
            put("logFile", logFile.absolutePath)
            if (crashDir?.isDirectory == true) put("crashDir", crashDir.absolutePath)
            put("maxCrashLogs", 5)
            val extras = org.json.JSONArray()
            extras.put(JSONObject().put("name", "device.txt").put("content", deviceInfo))
            put("extraFiles", extras)
            if (!diagnosisJson.isNullOrBlank()) put("diagnosis", JSONObject(diagnosisJson))
        }
        return runCatching {
            val obj = JSONObject(NativeCore.nativeExportBundle(req.toString()))
            val error = obj.optString("error")
            if (error.isNotEmpty()) {
                Logger.warning(TAG, "diagnostic bundle failed: $error")
                null
            } else {
                val zip = File(obj.getString("zipPath"))
                Logger.info(TAG, "diagnostic bundle: ${zip.name} (${obj.optLong("bytes")} bytes, " +
                    "${obj.optInt("redactions")} redactions)")
                zip.takeIf { it.isFile }
            }
        }.onFailure {
            Logger.warning(TAG, "diagnostic bundle error", it)
        }.getOrNull()
    }
}
