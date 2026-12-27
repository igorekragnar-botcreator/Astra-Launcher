package com.movtery.zalithlauncher.engine

import com.movtery.zalithlauncher.game.account.Account
import com.movtery.zalithlauncher.game.launch.LaunchConfig
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.game.version.installed.VersionConfig
import com.movtery.zalithlauncher.game.version.installed.VersionType
import com.movtery.zalithlauncher.ui.screens.content.elements.LaunchGameOperation
import com.movtery.zalithlauncher.ui.screens.content.elements.QuickPlay
import com.movtery.zalithlauncher.viewmodel.LaunchGameViewModel
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RecoveryLaunchTest {
    private fun version(name: String = "fixture") =
        Version(name, "/tmp/astra-fixture", VersionConfig(File("/tmp/astra-fixture/$name")), null, true, VersionType.VANILLA)

    private fun account() = Account(uniqueUUID = "fixture-account", profileId = "fixture-profile")

    @Test fun `recovery enters ordinary TryLaunch with original version account and quick play`() {
        val version = version().apply { quickPlaySingle = QuickPlay.Save("Fixture world") }
        val config = LaunchConfig(version, account(), 3072, true)
        val model = LaunchGameViewModel()
        model.tryLaunch(version, recoveryConfig = config)
        val operation = model.launchGameOperation.value as LaunchGameOperation.TryLaunch
        assertSame(version, operation.version)
        assertSame(config, operation.recoveryConfig)
        assertEquals(QuickPlay.Save("Fixture world"), operation.quickPlay)
        assertTrue(operation.recoveryConfig!!.recoveryAttempted)
        assertEquals("fixture-account", operation.recoveryConfig!!.account.uniqueUUID)
    }

    @Test fun `cancelled preflight never leaks override into later ordinary Play`() {
        val version = version()
        val model = LaunchGameViewModel()
        model.tryLaunch(version, LaunchConfig(version, account(), 3072, true))
        model.updateOperation(LaunchGameOperation.None)
        model.tryLaunch(version)
        val ordinary = model.launchGameOperation.value as LaunchGameOperation.TryLaunch
        assertNull(ordinary.recoveryConfig)
        assertNull(ordinary.quickPlay)
    }

    @Test fun `final runGame config uses pipeline prepared version and refreshed account`() {
        val original = LaunchConfig(version("old"), account(), 3072, true)
        val prepared = version("prepared").apply { launchManifest = "prepared-by-normal-flow" }
        val refreshed = account().copy(accessToken = "fixture-refreshed")
        val final = LaunchConfig.forLaunch(prepared, refreshed, original)
        assertSame(prepared, final.version)
        assertSame(refreshed, final.account)
        assertEquals("prepared-by-normal-flow", final.version.launchManifest)
        assertEquals(3072, final.recoveryHeapMb)
        assertTrue(final.recoveryAttempted)
        // A subsequent crash still cannot offer the fix again.
        assertNull(CrashRecovery.safeHeap(null, 3072, 8192, 7168, final.recoveryAttempted))
    }

    @Test fun `invalid or ordinary configs cannot request a heap override`() {
        val version = version()
        val account = account()
        for (config in listOf(
            LaunchConfig(version, account),
            LaunchConfig(version, account, 3072, false),
            LaunchConfig(version, account, null, true),
            LaunchConfig(version, account, 0, true),
            LaunchConfig(version, account, -1, true),
            LaunchConfig(version, account, 255, true)
        )) {
            assertFalse(config.isRecoveryRequest)
            val final = LaunchConfig.forLaunch(version, account, config)
            assertNull(final.recoveryHeapMb)
            assertFalse(final.recoveryAttempted)
        }
        assertNull(LaunchConfig.forLaunch(version, account, null).recoveryHeapMb)
    }

    @Test fun `account error dialog updates preserve one attempt marker`() {
        val version = version()
        val config = LaunchConfig(version, account(), 3072, true)
        val relogin = LaunchGameOperation.AccountRelogin(
            account(), version, null, recoveryConfig = config
        )
        val updated = relogin.copy(logging = true, error = IllegalStateException("fixture"))
        assertSame(config, updated.recoveryConfig)
        assertTrue(updated.recoveryConfig!!.recoveryAttempted)
    }
}
