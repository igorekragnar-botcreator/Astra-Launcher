package com.movtery.zalithlauncher.core

import com.google.gson.JsonObject
import com.movtery.zalithlauncher.utils.GSON
import com.movtery.zalithlauncher.utils.logging.Logger
import org.json.JSONObject
import java.io.File

/**
 * Bridges Forge / NeoForge installer processor planning to `nativeRunProcessors`.
 *
 * Go resolves Maven coordinates, `{KEY}` data, `/data/...` installer entries,
 * processor `Main-Class` and output SHA1 checks. Execution stays in the
 * launcher's isolated `:jvm` service (Android runtime env required), so this
 * uses Go's `dryRun` mode to obtain exact JVM arguments instead of spawning
 * `java` directly from the Go process.
 */
object GoCoreInstaller {
    private const val TAG = "GoCoreInstaller"

    data class PlannedCommand(
        val index: Int,
        val main: String,
        val args: List<String>,
        val outputs: Map<String, String>
    )

    data class Plan(
        val commands: List<PlannedCommand>,
        val skipped: Int,
        val total: Int
    )

    fun plan(
        installerJar: File,
        installProfile: JsonObject,
        vars: Map<String, String>,
        librariesDir: File,
        workDir: File,
        minecraftDir: File
    ): Plan? {
        if (!NativeCore.isAvailable) return null
        return runCatching {
            val profileCopy = installProfile.deepCopy()
            val data = profileCopy.getAsJsonObject("data") ?: JsonObject().also { profileCopy.add("data", it) }
            // Quote host paths so Go treats them as literals rather than
            // installer-jar "/data/..." entries (Android paths also start with /).
            for ((key, value) in vars) {
                val entry = JsonObject()
                entry.addProperty("client", "'$value'")
                data.add(key, entry)
            }
            val req = JSONObject().apply {
                put("javaPath", minecraftDir.absolutePath) // unused in dry-run
                put("installerJar", installerJar.absolutePath)
                put("librariesDir", librariesDir.absolutePath)
                put("workDir", workDir.absolutePath)
                put("side", "client")
                put("profileJson", GSON.toJson(profileCopy))
                put("dryRun", true)
                put("skipCompletedOutput", true)
            }
            val obj = JSONObject(NativeCore.nativeRunProcessors(req.toString()))
            val error = obj.optString("error")
            if (error.isNotEmpty()) {
                Logger.warning(TAG, "Go processor planning failed: $error")
                return@runCatching null
            }
            val arr = obj.optJSONArray("commands") ?: return@runCatching null
            val commands = ArrayList<PlannedCommand>(arr.length())
            val skipped = obj.optInt("skipped", 0)
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val argsArr = c.optJSONArray("args") ?: continue
                val args = List(argsArr.length()) { idx -> argsArr.getString(idx) }
                val outputs = mutableMapOf<String, String>()
                c.optJSONObject("outputs")?.let { o ->
                    o.keys().forEach { key -> outputs[key] = o.getString(key) }
                }
                commands.add(PlannedCommand(c.optInt("index", i), c.optString("main"), args, outputs))
            }
            Logger.info(TAG, "Go core planned ${commands.size} processors (skipped=$skipped)")
            Plan(commands = commands, skipped = skipped, total = commands.size + skipped)
        }.onFailure {
            Logger.warning(TAG, "Go processor planning error, using Kotlin fallback", it)
        }.getOrNull()
    }
}
