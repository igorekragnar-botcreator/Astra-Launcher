/*
 * Astra Launcher — production Compose orientation workflow checks.
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.screenshots

import android.app.Application
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.context.GlobalContext
import com.movtery.zalithlauncher.context.refreshContext
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.setting.enums.LauncherOrientation
import com.movtery.zalithlauncher.ui.screens.main.*
import com.movtery.zalithlauncher.ui.theme.ZalithLauncherTheme
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35],
    qualifiers = "ru-rRU-w960dp-h432dp-land-xxhdpi", shadows = [OrientationMmkv::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrientationFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>
    private var fontScale = 1f

    @Before fun prepare() {
        OrientationMmkv.values.clear()
        GlobalContext = RuntimeEnvironment.getApplication()
        GlobalContext.applicationInfo.nativeLibraryDir =
            File(GlobalContext.filesDir, "native-libs").apply { mkdirs() }.absolutePath
        refreshContext(GlobalContext)
        AllSettings.launcherOrientation.init()
        AllSettings.launcherOrientationChosen.init()
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }

    @After fun finish() {
        if (::activity.isInitialized) activity.pause().stop().destroy()
        AllSettings.launcherOrientation.updateState(LauncherOrientation.LANDSCAPE)
        AllSettings.launcherOrientationChosen.updateState(false)
    }

    private fun render(dark: Boolean = true, content: @Composable () -> Unit) {
        activity.get().setContent {
            ZalithLauncherTheme(darkTheme = dark, dynamicColor = false) {
                Surface(Modifier.fillMaxSize()) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit.Density(density.density, fontScale)) { content() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(3000)
        compose.waitForIdle()
    }
    private fun capture(name: String) {
        val folder = File("build/screenshots/orientation").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun firstRunChoosePortraitConfirmAndReload() {
        var confirmed: LauncherOrientation? = null
        render {
            OrientationChoiceScreen {
                AllSettings.launcherOrientation.save(it)
                AllSettings.launcherOrientationChosen.save(true)
                confirmed = it
            }
        }
        compose.onNodeWithText("Горизонтально").assertIsSelected()
        compose.onNodeWithText("Вертикально").performClick().assertIsSelected()
        assertNull(confirmed)
        assertFalse(AllSettings.launcherOrientationChosen.getValue())
        capture("first-run-landscape-after")
        compose.onNodeWithText("Продолжить").performClick()
        assertEquals(LauncherOrientation.PORTRAIT, confirmed)
        // Simulate a fresh settings load, not just Compose's in-memory state.
        AllSettings.launcherOrientation.updateState(LauncherOrientation.LANDSCAPE)
        AllSettings.launcherOrientationChosen.updateState(false)
        AllSettings.launcherOrientation.init()
        AllSettings.launcherOrientationChosen.init()
        assertEquals(LauncherOrientation.PORTRAIT, AllSettings.launcherOrientation.state)
        assertTrue(AllSettings.launcherOrientationChosen.state)
    }

    @Test @Config(qualifiers = "ru-rRU-w360dp-h800dp-port-xxhdpi")
    fun portraitOnboarding() {
        render { OrientationChoiceScreen {} }
        compose.onNodeWithText("Продолжить").assertIsDisplayed()
        compose.onNodeWithText("Вертикально").performClick().assertIsSelected()
        capture("first-run-portrait-after")
    }

    @Test @Config(qualifiers = "en-rUS-w360dp-h640dp-port-xxhdpi")
    fun englishLightOnboarding() {
        render(dark = false) { OrientationChoiceScreen {} }
        compose.onNodeWithText("Continue").assertIsDisplayed()
        capture("first-run-portrait-light-en")
    }

    @Test @Config(qualifiers = "ru-rRU-w360dp-h640dp-port-xxhdpi")
    fun largeTypeCanScrollToConfirm() {
        fontScale = 1.3f
        var confirmed: LauncherOrientation? = null
        render { OrientationChoiceScreen { confirmed = it } }
        compose.onNodeWithText("Продолжить").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(LauncherOrientation.LANDSCAPE, confirmed)
    }

    @Test fun settingsSwitchesBothWaysAndPersists() {
        render {
            ObserveLauncherOrientation(AllSettings.launcherOrientation.state)
            Box(Modifier.fillMaxSize().padding(24.dp)) {
                Column(Modifier.widthIn(max = 600.dp)) { LauncherOrientationSetting() }
            }
        }
        compose.onNodeWithText("Ориентация лаунчера").performClick()
        compose.onNodeWithText("Вертикально").performClick()
        compose.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.get().requestedOrientation)
        assertEquals(LauncherOrientation.PORTRAIT, AllSettings.launcherOrientation.getValue())
        capture("orientation-settings-after")
        compose.onNodeWithText("Ориентация лаунчера").performClick()
        compose.onNodeWithText("Горизонтально").performClick()
        compose.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.get().requestedOrientation)
        assertEquals(LauncherOrientation.LANDSCAPE, AllSettings.launcherOrientation.getValue())
    }

    @Test fun missingAndInvalidPreferenceUseLandscape() {
        assertFalse(AllSettings.launcherOrientationChosen.getValue())
        assertEquals(LauncherOrientation.LANDSCAPE, AllSettings.launcherOrientation.getValue())
        OrientationMmkv.values["launcherOrientation"] = "unknown"
        assertEquals(LauncherOrientation.LANDSCAPE, AllSettings.launcherOrientation.getValue())
    }
}

/** Only the MMKV storage boundary is replaced; production settings do the writes/reads. */
@Implements(value = com.tencent.mmkv.MMKV::class, isInAndroidSdk = false)
class OrientationMmkv {
    @org.robolectric.annotation.RealObject lateinit var real: com.tencent.mmkv.MMKV
    companion object {
        val values = mutableMapOf<String, Any?>()
        @JvmStatic @Implementation
        fun mmkvWithID(id: String, mode: Int): com.tencent.mmkv.MMKV =
            org.robolectric.shadow.api.Shadow.newInstanceOf(com.tencent.mmkv.MMKV::class.java)
    }
    @Implementation fun getString(key: String, fallback: String?): String? = values[key] as? String ?: fallback
    @Implementation fun getBoolean(key: String, fallback: Boolean): Boolean = values[key] as? Boolean ?: fallback
    @Implementation fun putString(key: String, value: String?): com.tencent.mmkv.MMKV {
        values[key] = value
        return real
    }
    @Implementation fun putBoolean(key: String, value: Boolean): com.tencent.mmkv.MMKV {
        values[key] = value
        return real
    }
    @Implementation fun apply() = Unit
}
