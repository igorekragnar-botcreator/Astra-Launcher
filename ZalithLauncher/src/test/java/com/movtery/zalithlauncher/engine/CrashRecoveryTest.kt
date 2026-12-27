package com.movtery.zalithlauncher.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CrashRecoveryTest {
    private fun heap(evidence: List<String> = listOf("java.lang.OutOfMemoryError: Java heap space")) =
        CrashDiagnosis("heap_exhausted", "ignored", 1, "ignored",
            CrashDiagnosis.Fix.SetHeap(3072), evidence, emptyList())

    @Test fun `explicit heap exhaustion offers bounded one launch fix`() {
        assertEquals(3072, CrashRecovery.safeHeap(heap(), 2048, 4096, 4096, false))
        assertEquals(2500, CrashRecovery.safeHeap(heap(), 2048, 4096, 2500, false))
        assertNull(CrashRecovery.safeHeap(heap(), 3072, 4096, 4096, false))
        assertNull(CrashRecovery.safeHeap(heap(), 2048, 4096, 4096, true))
    }

    @Test fun `unknown missing facts wrong fix and native exhaustion never grow heap`() {
        assertNull(CrashRecovery.safeHeap(null, 2048, 4096, 4096, false))
        assertNull(CrashRecovery.safeHeap(heap(), null, 4096, 4096, false))
        for (message in listOf("OutOfMemoryError", "OutOfMemoryError: Metaspace",
            "OutOfMemoryError: unable to create new native thread",
            "Could not reserve enough space for object heap")) {
            assertNull(CrashRecovery.safeHeap(heap(listOf(message)), 2048, 4096, 4096, false))
        }
        assertNull(CrashRecovery.safeHeap(heap().copy(kind = "unknown"), 2048, 4096, 4096, false))
        assertNull(CrashRecovery.safeHeap(heap().copy(fix = CrashDiagnosis.Fix.None), 2048, 4096, 4096, false))
        assertNull(CrashRecovery.safeHeap(heap().copy(fix = CrashDiagnosis.Fix.SetHeap(null)), 2048, 4096, 4096, false))
    }

    @Test fun `malformed budgets never request more RAM`() {
        for (ram in listOf(-1, 0, 256, 1024)) {
            assertNull(CrashRecovery.boundedHeap(3072, 1024, ram, 4096))
        }
        assertNull(CrashRecovery.boundedHeap(-1, 1024, 4096, 4096))
        assertNull(CrashRecovery.boundedHeap(3072, 0, 4096, 4096))
        assertNull(CrashRecovery.boundedHeap(3072, 1024, 4096, 0))
        assertNull(CrashRecovery.boundedHeap(3072, 1024, 4096, 1024))
        assertEquals(1024, CrashRecovery.boundedHeap(3072, 512, 8192, 1024))
        assertEquals(3072, CrashRecovery.boundedHeap(3072, 2048, Int.MAX_VALUE, 4096))
    }

    @Test fun `reads bounded tail and tolerates missing empty and unicode logs`() {
        val file = File.createTempFile("astra-crash", ".log")
        try {
            assertEquals(listOf(""), CrashRecovery.readLogTail(file))
            file.writeText("Ошибка запуска\nOutOfMemoryError: Java heap space\n")
            assertTrue(CrashRecovery.readLogTail(file).first().startsWith("Ошибка"))
            file.writeText("x".repeat(600_000) + "\nfinal crash\n")
            assertEquals(listOf("final crash", ""), CrashRecovery.readLogTail(file))
            file.writeText("z".repeat(10_000))
            assertEquals(4096, CrashRecovery.readLogTail(file).single().length)
        } finally { file.delete() }
        assertTrue(CrashRecovery.readLogTail(file).isEmpty())
    }

    @Test fun `mixed native and Java exhaustion is not an automatic fix`() {
        val mixed = heap(listOf("OutOfMemoryError: Java heap space", "OutOfMemoryError: Metaspace"))
        assertNull(CrashRecovery.safeHeap(mixed, 2048, 4096, 4096, false))
    }
}
