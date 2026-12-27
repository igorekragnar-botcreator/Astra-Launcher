package com.movtery.zalithlauncher.game.launch

import com.movtery.zalithlauncher.game.version.saves.WorldInUseException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BackupLaunchGateTest {
    @Test fun `failure stops by default`() = runBlocking {
        var launched = false
        try {
            BackupLaunchGate {}.prepare({ throw IOException("Full storage") })
            launched = true
        } catch (_: CancellationException) {
        }
        assertFalse(launched)
    }

    @Test fun `explicit permission applies only to the failed invocation and exposes its reason`() = runBlocking {
        val gate = BackupLaunchGate {}
        var confirmations = 0
        repeat(2) {
            gate.prepare({ throw IOException("Full storage") }) { error ->
                assertEquals("Full storage", error.message)
                confirmations++
                true
            }
        }
        assertEquals(2, confirmations)
        try {
            gate.prepare({ throw IOException("Still full") })
            fail("An earlier approval must not be remembered")
        } catch (_: CancellationException) {
        }
    }

    @Test fun `healthy backup does not ask for a bypass`() = runBlocking {
        BackupLaunchGate {}.prepare({}) { fail("No failure to bypass"); true }
    }

    @Test fun `busy process guard cannot be bypassed`() = runBlocking {
        try {
            BackupLaunchGate { throw IOException("Another game") }.prepare(
                { fail("Backup must not run") },
                { fail("Guard must not offer bypass"); true }
            )
            fail("Expected guard failure")
        } catch (e: IOException) {
            assertEquals("Another game", e.message)
        }
    }

    @Test fun `world lock cannot be bypassed`() = runBlocking {
        try {
            BackupLaunchGate {}.prepare({ throw WorldInUseException() }) {
                fail("World lock must not offer bypass"); true
            }
            fail("Expected world lock failure")
        } catch (_: WorldInUseException) {
        }
    }

    @Test fun `process guard is repeated after the decision`() = runBlocking {
        var busy = false
        try {
            BackupLaunchGate { if (busy) throw IOException("Another game") }.prepare(
                { throw IOException("Full storage") }
            ) { busy = true; true }
            fail("Expected second guard failure")
        } catch (e: IOException) {
            assertEquals("Another game", e.message)
        }
    }

    @Test fun `cancellation during copy never offers bypass`() = runBlocking {
        try {
            BackupLaunchGate {}.prepare({ throw CancellationException("Cancelled") }) {
                fail("Cancellation must not offer bypass"); true
            }
            fail("Expected cancellation")
        } catch (_: CancellationException) {
        }
    }

    @Test fun `cancellation while awaiting a choice cannot launch even if approved later`() = runBlocking {
        val shown = CompletableDeferred<Unit>()
        val choice = CompletableDeferred<Boolean>()
        var launched = false
        val work = async {
            BackupLaunchGate {}.prepare({ throw IOException("Full storage") }) {
                shown.complete(Unit)
                choice.await()
            }
            launched = true
        }
        shown.await()
        work.cancel()
        choice.complete(true)
        work.join()
        assertFalse(launched)
    }
}
