package com.movtery.zalithlauncher.engine

import java.io.File
import java.io.RandomAccessFile

/**
 * Android's conservative recovery policy. Diagnosis is not permission to mutate files or
 * settings: only a proven Java-heap failure gets a one-launch heap override.
 */
object CrashRecovery {
    private const val MAX_LOG_BYTES = 512 * 1024

    /** A bounded tail, read off the UI thread. A missing/unreadable log is an unknown cause. */
    fun readLogTail(file: File): List<String> = try {
        RandomAccessFile(file, "r").use { input ->
            val start = (input.length() - MAX_LOG_BYTES).coerceAtLeast(0)
            input.seek(start)
            val bytes = ByteArray((input.length() - start).coerceAtMost(MAX_LOG_BYTES.toLong()).toInt())
            input.readFully(bytes)
            val text = bytes.toString(Charsets.UTF_8)
            // The first line can start in the middle of a UTF-8 character/signature.
            val complete = if (start > 0) text.substringAfter('\n', "") else text
            complete.lineSequence().map { it.take(4096) }.toList()
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Apply the host ceiling as well as the engine's 75%-of-physical-RAM budget. */
    fun boundedHeap(requested: Int, current: Int, ramMb: Int, hostMaxMb: Int): Int? {
        if (current < 256 || ramMb <= 0 || hostMaxMb < 256) return null
        val ceiling = minOf(ramMb.toLong() * 3 / 4, hostMaxMb.toLong()).toInt()
        val target = requested.coerceAtMost(ceiling)
        return target.takeIf { it >= 256 && it > current }
    }

    fun safeHeap(
        report: CrashDiagnosis?,
        current: Int?,
        ramMb: Int,
        hostMaxMb: Int,
        alreadyRetried: Boolean
    ): Int? {
        if (alreadyRetried || current == null || report?.kind != "heap_exhausted") return null
        val fix = report.fix as? CrashDiagnosis.Fix.SetHeap ?: return null
        // Rust groups heap, metaspace and native-thread failures together. More heap is
        // only appropriate for an explicit Java heap-space error, not these other cases.
        if (report.evidence.none { it.contains("OutOfMemoryError: Java heap space") }) return null
        if (report.evidence.any {
                it.contains("Metaspace") || it.contains("Compressed class space") ||
                    it.contains("native thread") || it.contains("Could not reserve enough space")
            }) return null
        return fix.heapMb?.let { boundedHeap(it, current, ramMb, hostMaxMb) }
    }
}
