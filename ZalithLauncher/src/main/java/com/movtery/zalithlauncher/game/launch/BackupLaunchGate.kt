package com.movtery.zalithlauncher.game.launch

import com.movtery.zalithlauncher.game.version.saves.WorldInUseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * A failed copy stops by default. Only an explicit decision for this invocation can
 * continue; no bypass flag is stored. The process/world guards and cancellation
 * are deliberately outside that choice.
 */
internal class BackupLaunchGate(private val ensureGameStopped: () -> Unit) {
    suspend fun prepare(
        backup: () -> Unit,
        confirmWithoutBackup: suspend (Exception) -> Boolean = { false }
    ) {
        currentCoroutineContext().ensureActive()
        ensureGameStopped()
        try {
            backup()
        } catch (e: CancellationException) {
            throw e
        } catch (e: WorldInUseException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (!confirmWithoutBackup(e)) throw CancellationException("Launch cancelled after backup failure")
        }
        currentCoroutineContext().ensureActive()
        // A game could have been started while the player was considering the choice.
        ensureGameStopped()
    }
}
