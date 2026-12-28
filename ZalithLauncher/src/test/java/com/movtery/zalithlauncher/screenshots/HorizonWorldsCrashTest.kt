/*
 * Astra Launcher — production Compose interaction checks and captures.
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.screenshots

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.movtery.zalithlauncher.context.GlobalContext
import com.movtery.zalithlauncher.context.refreshContext
import com.movtery.zalithlauncher.ui.activities.CrashType
import com.movtery.zalithlauncher.ui.screens.main.ErrorScreen
import com.movtery.zalithlauncher.ui.screens.content.versions.SavesList
import com.movtery.zalithlauncher.game.version.saves.SaveData
import com.movtery.zalithlauncher.game.version.installed.VersionInfo
import com.movtery.zalithlauncher.ui.screens.content.versions.CopyTimeline
import com.movtery.zalithlauncher.ui.components.StepDialog
import com.movtery.zalithlauncher.ui.theme.ZalithLauncherTheme
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35],
    qualifiers = "ru-rRU-w960dp-h432dp-land-xxhdpi", shadows = [EmptyScreenshotMmkv::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HorizonWorldsCrashTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>

    @Before fun prepare() {
        GlobalContext = RuntimeEnvironment.getApplication()
        GlobalContext.applicationInfo.nativeLibraryDir =
            File(GlobalContext.filesDir, "native-libs").apply { mkdirs() }.absolutePath
        refreshContext(GlobalContext)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }
    @After fun finish() { if (::activity.isInitialized) activity.pause().stop().destroy() }

    private fun show(content: @Composable () -> Unit) {
        activity.get().setContent {
            ZalithLauncherTheme(darkTheme = true, dynamicColor = false) {
                Surface(Modifier.fillMaxSize()) { content() }
            }
        }
        compose.waitForIdle()
    }
    private fun capture(name: String) {
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        val dir = File("build/screenshots/worlds-crash").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private val archives = listOf(
        File("/fixture/0000001735862400000-new.zip"),
        File("/fixture/0000001735776000000-mid.zip"),
        File("/fixture/0000001735689600000-old.zip")
    )

    @Test fun copyTapSelectsWithoutRestoring() {
        val restored = mutableListOf<File>()
        show { CopyTimeline(archives, false, { restored.add(it) }) }
        compose.onNodeWithTag("restore-copy").assertIsNotEnabled()
        // Radio markers are selection controls, not restore controls.
        compose.onAllNodes(isSelectable())[0].performClick()
        assertTrue(restored.isEmpty())
        compose.onNodeWithTag("restore-copy").assertIsEnabled().performClick()
        assertEquals(listOf(archives.last()), restored)
        compose.onNodeWithText("Сейчас").performClick()
        compose.onNodeWithTag("restore-copy").assertIsNotEnabled()
        capture("copy-timeline")
    }

    @Test fun gameOpenPreventsRestore() {
        var restored = false
        show { CopyTimeline(archives, true, { restored = true }) }
        compose.onAllNodes(isSelectable())[0].performClick()
        compose.onNodeWithTag("restore-copy").assertIsNotEnabled()
        assertFalse(restored)
    }

    @Test fun emptyCopiesExplainNextLaunch() {
        show { CopyTimeline(emptyList(), false, {}) }
        compose.onNodeWithText("Автокопий пока нет. Они появятся при следующем запуске.").assertExists()
        compose.onNodeWithTag("restore-copy").assertIsNotEnabled()
    }

    @Test fun crashRecoveryStaysOutsideLongAdvice() {
        var recovered = 0
        show {
            ErrorScreen(CrashType.GAME_CRASH, canRecover = true, onRecoverClick = { recovered++ }) {
                Text("Недостаточно памяти", style = MaterialTheme.typography.displaySmall)
                Text(("Длинный совет. ").repeat(200))
            }
        }
        capture("crash-recovery")
        compose.onNodeWithText("Исправить и запустить снова").assertIsDisplayed().performClick()
        assertEquals(1, recovered)
    }

    @Test fun crashWithoutFixOffersShareAndMenuActions() {
        var shared = 0
        var restarted = 0
        show {
            ErrorScreen(CrashType.GAME_CRASH, canUpload = true, onShareLogsClick = { shared++ },
                onRestartClick = { restarted++ }) { Text("Неизвестная причина") }
        }
        compose.onNodeWithText("Исправить и запустить снова").assertDoesNotExist()
        // Strings are the exact existing crash strings, independent of our new resources.
        val context = activity.get()
        compose.onNodeWithText(context.getString(com.movtery.zalithlauncher.R.string.crash_share_logs)).performClick()
        assertEquals(1, shared)
        compose.onNodeWithText(context.getString(com.movtery.zalithlauncher.R.string.generic_more)).performClick()
        compose.onNodeWithText(context.getString(com.movtery.zalithlauncher.R.string.crash_restart)).performClick()
        assertEquals(1, restarted)
        capture("crash-share")
    }

    @Test fun blockingDialogHasThreeIndependentChoices() {
        var retry = 0
        var skip = 0
        var cancel = 0
        show {
            StepDialog("Не удалось скопировать миры", { cancel++ }, actions = {
                Button(onClick = { retry++ }) { Text("Повторить") }
                TextButton(onClick = { skip++ }) { Text("Запустить без копии") }
                TextButton(onClick = { cancel++ }) { Text("Отмена") }
            }) { Text("Недостаточно места") }
        }
        compose.onNodeWithText("Повторить").performClick()
        assertEquals(1, retry); assertEquals(0, skip); assertEquals(0, cancel)
        compose.onNodeWithText("Запустить без копии").performClick()
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(1, skip); assertEquals(1, cancel)
    }
    private fun worldsFixture() {
        val saves = File(activity.get().filesDir, "world-fixture/saves").apply { mkdirs() }
        val data = listOf("Лесная застава", "Тихая гавань", "Небесный архипелаг").map { name ->
            SaveData(File(saves, name).apply { mkdirs() }, true, levelName = name,
                levelMCVersion = "1.21.4", worldSeed = 8675309L)
        }
        show {
            SavesList(Modifier.fillMaxSize().padding(12.dp), data, VersionInfo.QuickPlay(true, true, true),
                "1.21.4", {}, saves, { _, _ -> })
        }
        compose.onNodeWithText("Лесная застава").performClick()
    }

    @Test fun worldsListAndDetail() {
        worldsFixture()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Автокопий пока нет. Они появятся при следующем запуске.", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        capture("worlds-split")
    }

    @Test @Config(qualifiers = "ru-rRU-w640dp-h360dp-land-xxhdpi")
    fun compactWorldsUseSeparateDetailAndBack() {
        worldsFixture()
        compose.onNodeWithText("‹  Миры").assertIsDisplayed().performClick()
        compose.onNodeWithText("Тихая гавань").assertIsDisplayed()
        compose.onNodeWithText("Лесная застава").performClick()
        capture("worlds-compact")
    }

    @Test @Config(qualifiers = "en-rUS-w640dp-h360dp-land-xxhdpi")
    fun compactEnglishCrashKeepsPrimaryActionVisible() {
        show {
            ErrorScreen(CrashType.GAME_CRASH) {
                Text("Unknown cause", style = MaterialTheme.typography.displaySmall)
                Text("Advice ".repeat(200))
            }
        }
        compose.onNodeWithText(activity.get().getString(
            com.movtery.zalithlauncher.R.string.crash_share_logs)).assertIsDisplayed()
        capture("crash-compact-en")
    }

}
