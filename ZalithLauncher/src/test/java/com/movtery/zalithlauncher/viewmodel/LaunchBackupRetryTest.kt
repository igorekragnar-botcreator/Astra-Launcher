/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.viewmodel

import android.app.Application
import com.movtery.zalithlauncher.game.launch.BackupFailurePrompt
import com.movtery.zalithlauncher.game.launch.GameLaunchFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LaunchBackupRetryTest {
    @Suppress("UNCHECKED_CAST")
    @Test fun retryCancelsPromptBeforeRequestAndConsumesItOnce() {
        val model = LaunchGameViewModel()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val flow = GameLaunchFlow(scope)
            val prompt = BackupFailurePrompt("disk full")
            val failure = GameLaunchFlow::class.java.getDeclaredField("_backupFailure")
                .apply { isAccessible = true }.get(flow) as MutableStateFlow<BackupFailurePrompt?>
            failure.value = prompt
            val state = LaunchGameViewModel::class.java.getDeclaredField("_launchFlow")
                .apply { isAccessible = true }.get(model) as MutableStateFlow<GameLaunchFlow?>
            state.value = flow
            var restarted = 0
            LaunchGameViewModel::class.java.getDeclaredField("retryLaunch")
                .apply { isAccessible = true }.set(model, {
                    assertTrue(prompt.decision.isCancelled)
                    assertNull(model.launchFlow.value)
                    restarted++
                })
            model.retryBackup()
            assertEquals(1, restarted)
            model.retryBackup()
            assertEquals(1, restarted)
        } finally { scope.cancel() }
    }

    @Test fun retryWithoutFailureDoesNothing() {
        val model = LaunchGameViewModel()
        model.retryBackup()
        assertNull(model.launchFlow.value)
    }
}
