package com.movtery.zalithlauncher.engine

import org.junit.Assert.*
import org.junit.Test

class CrashTriageTest {
    @Test fun `all typed fixes from JNI JSON decode without displaying engine prose`() {
        val cases = listOf(
            """{"type":"setHeap","heapMb":3072}""" to CrashDiagnosis.Fix.SetHeap(3072),
            """{"type":"setRenderer","renderer":"Zink"}""" to CrashDiagnosis.Fix.SetRenderer("Zink"),
            """{"type":"useJava","major":21}""" to CrashDiagnosis.Fix.UseJava(21),
            """{"type":"refetch","paths":["a.jar"]}""" to CrashDiagnosis.Fix.Refetch(listOf("a.jar")),
            """{"type":"disableMods","files":["mod.jar"]}""" to CrashDiagnosis.Fix.DisableMods(listOf("mod.jar")),
            """{"type":"none"}""" to CrashDiagnosis.Fix.None
        )
        for ((fix, expected) in cases) {
            val report = CrashTriage.parse(
                """{"kind":"heap_exhausted","headline":"English engine headline","exitCode":7,"fix":$fix,"evidence":["java.lang.OutOfMemoryError: Java heap space"],"tail":["last line"]}"""
            )!!
            assertEquals(expected, report.fix)
            assertEquals(7, report.exitCode)
            assertEquals(listOf("last line"), report.tail)
            assertEquals(listOf("java.lang.OutOfMemoryError: Java heap space"), report.evidence)
        }
    }

    @Test fun `unavailable engine and future fix types have no automatic action`() {
        assertNull(CrashTriage.parse("""{"error":"engine unavailable"}"""))
        val report = CrashTriage.parse("""{"fix":{"type":"future-action"}}""")!!
        assertEquals("unknown", report.kind)
        assertEquals(CrashDiagnosis.Fix.None, report.fix)
        assertNull(CrashRecovery.safeHeap(report, 2048, 4096, 4096, false))
    }

    @Test fun `headlines always use localized resources including unknown future kinds`() {
        val kinds = listOf("heap_exhausted", "renderer_init", "dependency_resolution",
            "mixin_failure", "unsupported_java", "corrupt_asset", "jvm_start_failure", "unknown")
        assertEquals(kinds.size, kinds.map { CrashRecovery.causeString(it) }.toSet().size)
        assertEquals(CrashRecovery.causeString("unknown"), CrashRecovery.causeString(null))
        assertEquals(CrashRecovery.causeString("unknown"), CrashRecovery.causeString("future_kind"))
        assertEquals(CrashRecovery.adviceString("unknown"), CrashRecovery.adviceString(null))
        assertEquals(CrashRecovery.adviceString("unknown"), CrashRecovery.adviceString("future_kind"))
    }
}
