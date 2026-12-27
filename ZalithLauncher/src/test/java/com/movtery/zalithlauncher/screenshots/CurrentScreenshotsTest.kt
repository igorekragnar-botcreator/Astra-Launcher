/*
 * Astra Launcher — test-only JVM screenshot harness.
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.screenshots

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import com.movtery.zalithlauncher.context.GlobalContext
import com.movtery.zalithlauncher.context.refreshContext
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.game.version.installed.VersionConfig
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import kotlinx.coroutines.flow.MutableStateFlow
import com.movtery.zalithlauncher.game.version.installed.VersionType
import com.movtery.zalithlauncher.game.version.installed.VersionInfo
import com.movtery.zalithlauncher.game.renderer.Renderers
import com.movtery.zalithlauncher.game.plugin.driver.DriverPluginManager
import com.movtery.zalithlauncher.game.download.assets.favorites.FavoriteProjectsRepository
import com.movtery.zalithlauncher.game.versioninfo.MinecraftVersions
import com.movtery.zalithlauncher.game.versioninfo.models.VersionManifest
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.runBlocking
import com.movtery.zalithlauncher.ui.screens.NestedNavKey
import com.movtery.zalithlauncher.ui.screens.NormalNavKey
import com.movtery.zalithlauncher.ui.screens.content.*
import com.movtery.zalithlauncher.ui.theme.ZalithLauncherTheme
import com.movtery.zalithlauncher.viewmodel.*
import java.io.File
import org.junit.Before
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
import org.robolectric.shadow.api.Shadow

/** Calls the production composables, not drawings or reconstructed previews. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35],
    qualifiers = "ru-rRU-w960dp-h432dp-land-xxhdpi", shadows = [EmptyScreenshotMmkv::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CurrentScreenshotsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>

    @Before fun prepare() {
        GlobalContext = RuntimeEnvironment.getApplication()
        GlobalContext.applicationInfo.nativeLibraryDir =
            File(GlobalContext.filesDir, "native-libs").apply { mkdirs() }.absolutePath
        refreshContext(GlobalContext)
        Renderers.init()
        DriverPluginManager.initDriver(GlobalContext)
        // Empty, already-loaded favorites: bypass only the Android MMKV JNI store.
        @Suppress("UNCHECKED_CAST")
        val favoritesLoaded = FavoriteProjectsRepository::class.java
            .getDeclaredField("initialized\$delegate").apply { isAccessible = true }
            .get(null) as MutableState<Boolean>
        favoritesLoaded.value = true
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }

    @After fun finish() { if (::activity.isInitialized) activity.pause().stop().destroy() }

    private fun capture(name: String, ready: () -> Boolean = { true }, content: @Composable () -> Unit) {
        activity.get().setContent {
            ZalithLauncherTheme(darkTheme = true, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(3000)
        compose.waitUntil(10_000, ready)
        compose.waitForIdle()
        val directory = File("build/screenshots/current").apply { mkdirs() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        check(image.width == 2880 && image.height == 1296) {
            "Unexpected screenshot size: ${image.width}x${image.height}"
        }
        File(directory, "$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun settings() {
        val navigation = ScreenBackStackViewModel()
        val events = EventViewModel()
        navigation.mainScreen.currentKey = navigation.settingsScreen
        capture("settings") {
            SettingsScreen(navigation.settingsScreen, navigation, {}, events, {})
        }
    }

    private fun homeFixture(installed: Boolean, suffix: String = "") {
        val versions = if(installed) listOf("Лесная застава", "Тихая гавань", "Небесный архипелаг").map { name ->
            val home = File(System.getProperty("java.io.tmpdir"), "astra-horizon-jvm-fixture").apply { mkdirs() }
            val folder = File(home, "versions/$name").apply { mkdirs() }
            Version(name, home.absolutePath, VersionConfig(folder),
                VersionInfo("1.21.4", VersionInfo.QuickPlay(true,true,true), emptyList()),
                true, VersionType.VANILLA)
        } else emptyList()
        @Suppress("UNCHECKED_CAST")
        val state=VersionsManager::class.java.getDeclaredField("_versions")
            .apply { isAccessible=true }.get(null) as MutableStateFlow<List<Version>>
        state.value=versions
        @Suppress("UNCHECKED_CAST")
        val current=VersionsManager::class.java.getDeclaredField("_currentVersion")
            .apply { isAccessible=true }.get(null) as MutableStateFlow<Version?>
        current.value=versions.firstOrNull()
        val navigation = ScreenBackStackViewModel()
        navigation.mainScreen.currentKey = NormalNavKey.LauncherMain
        capture((if(installed) "home" else "home-empty") + suffix, ready = {
            compose.onAllNodesWithTag("horizon-scene", useUnmergedTree = true).fetchSemanticsNodes().size == if (installed) 3 else 1
        }) {
            Column {
                Box(androidx.compose.ui.Modifier.weight(1f)) {
                    LauncherScreen(navigation, {}, {}, { _, _ -> }, {}, {})
                }
                HorizonBottomBar(0,{},{},{},{},{},{},{})
            }
        }
        val english = RuntimeEnvironment.getQualifiers().startsWith("en")
        val labels = if (english) listOf(
            "▣  Add account", "All versions", "Cards and servers",
            "⌂  Home", "▤  Catalog", "⌗  Network", "⚙  Settings", "Files", "Tasks", "✦  Play"
        ) else listOf(
            "▣  Добавить аккаунт", "Все версии", "Карточки и серверы",
            "⌂  Главная", "▤  Каталог", "⌗  Сеть", "⚙  Настройки", "Файлы", "Задачи", "✦  Играть"
        )
        labels.forEach { compose.onNodeWithText(it).assertExists() }
        val play = compose.onNodeWithText(if (english) "✦  Play" else "✦  Играть")
        if (installed) {
            compose.onNodeWithText("Лесная застава").assertExists()
            val actions = if (english) listOf("⚙  Configure", "▣  Worlds", "▤  Mods", "+\nAll versions")
                else listOf("⚙  Настроить", "▣  Миры", "▤  Моды", "+\nВсе версии")
            actions.forEach { compose.onNodeWithText(it).assertExists() }
            play.assertIsEnabled()
        } else {
            val empty = if (english) listOf("No versions yet", "Choose a world for a new journey", "Download version")
                else listOf("Версий пока нет", "Выберите мир для нового путешествия", "Скачать версию")
            empty.forEach { compose.onNodeWithText(it).assertExists() }
            play.assertIsNotEnabled()
        }
    }
    @Test fun home() = homeFixture(true)
    @Test fun homeEmpty() = homeFixture(false)

    @Test @Config(qualifiers = "en-rUS-w960dp-h432dp-land-xxhdpi")
    fun homeEnglish() = homeFixture(true, "-en")

    @Test @Config(qualifiers = "en-rUS-w960dp-h432dp-land-xxhdpi")
    fun homeEmptyEnglish() = homeFixture(false, "-en")

    @Test @Config(qualifiers = "en-rUS-w960dp-h432dp-land-xxhdpi")
    fun homeCardsReturnEnglish() {
        homeFixture(true, "-cards-en")
        compose.onNodeWithText("Cards and servers").performClick()
        compose.onNodeWithText("← Horizon").performClick()
        compose.onNodeWithText("Cards and servers").assertExists()
    }

    @Test fun download() {
        // Seed the real repository before composition: no live network, stable list.
        val fixture = VersionManifest(VersionManifest.Latest("1.21.4", "1.21.4"),
            listOf("1.21.4", "1.21.3", "1.21.2", "1.21.1", "1.21").map {
                VersionManifest.Version(it, "release", "https://example.invalid/$it.json",
                    "2024-12-03T10:00:00+00:00", "2024-12-03T10:00:00+00:00")
            })
        MinecraftVersions::class.java.getDeclaredField("manifest")
            .apply { isAccessible = true }.set(null, fixture)
        runBlocking { MinecraftVersions.refreshVersions() }
        val navigation = ScreenBackStackViewModel()
        val imports = ModpackImportViewModel()
        val events = EventViewModel()
        navigation.downloadScreen.clearWith(navigation.downloadGameScreen)
        navigation.mainScreen.currentKey = navigation.downloadScreen
        capture("download") {
            DownloadScreen(navigation.downloadScreen, navigation, imports, events, {})
        }
        compose.onNodeWithText("1.21.4").assertExists()
    }

    @Test fun versionSettings() {
        val home = File(GlobalContext.filesDir, "screenshot-game").apply { mkdirs() }
        val folder = File(home, "versions/1.21.4").apply { mkdirs() }
        val info = VersionInfo("1.21.4", VersionInfo.QuickPlay(true, true, true), emptyList())
        val version = Version("1.21.4", home.absolutePath, VersionConfig(folder),
            info, true, VersionType.VANILLA)
        val key = NestedNavKey.VersionSettings(version)
        val navigation = ScreenBackStackViewModel()
        val modifications = ModifyVersionViewModel()
        val events = EventViewModel()
        navigation.mainScreen.currentKey = key
        capture("version-settings") {
            VersionSettingsScreen(key, modifications, navigation, {}, {}, events, {})
        }
    }
}

/** No native MMKV library is loaded; only the read-only empty-store seam is replaced. */
@Implements(value = MMKV::class, isInAndroidSdk = false)
class EmptyScreenshotMmkv {
    companion object {
        @JvmStatic @Implementation
        fun mmkvWithID(id: String): MMKV = Shadow.newInstanceOf(MMKV::class.java)
    }
    @Implementation
    fun decodeString(key: String, defaultValue: String?): String? = defaultValue
}
