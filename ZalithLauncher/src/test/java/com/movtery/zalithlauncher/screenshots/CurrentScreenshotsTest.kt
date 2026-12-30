/*
 * Astra Launcher — test-only JVM screenshot harness.
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.screenshots

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.movtery.zalithlauncher.ui.components.*
import com.movtery.zalithlauncher.game.download.assets.platform.*
import com.movtery.zalithlauncher.ui.screens.content.download.assets.search.HorizonProjectPreview

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction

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
import androidx.compose.ui.test.assertIsDisplayed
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
    private var fontScale = 1f
    private lateinit var activity: ActivityController<ComponentActivity>

    @Before fun prepare() {
        EmptyScreenshotMmkv.clear()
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
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        Box(Modifier.fillMaxSize()) { content() }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(3000)
        compose.waitUntil(10_000, ready)
        compose.waitForIdle()
        saveCapture(name)
    }

    private fun saveCapture(name: String) {
        val directory = File("build/screenshots/current").apply { mkdirs() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        check(image.width > 0 && image.height > 0) { "Empty Compose capture" }
        File(directory, "$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }


    @Test @Config(qualifiers = "en-rUS-w960dp-h720dp-land-xxhdpi")
    fun mobileGluesConfig() {
        activity.get().setContent {
            ZalithLauncherTheme(darkTheme = true, dynamicColor = false) {
                com.movtery.zalithlauncher.ui.screens.content.settings.RendererConfigDialog(
                    renderer = com.movtery.zalithlauncher.game.renderer.renderers.MobileGluesRenderer,
                    onDismissRequest = {}
                )
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Launch Session Reporting").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Launch Session Reporting").performClick()
        compose.waitForIdle()
        val id = com.movtery.zalithlauncher.game.renderer.renderers.MobileGluesRenderer.getUniqueIdentifier()
        org.junit.Assert.assertEquals(
            com.movtery.zalithlauncher.game.renderer.config.ConfigScalar.BooleanValue(false),
            com.movtery.zalithlauncher.game.renderer.config.GlobalRendererConfigStore.getValue(id, "MG_COUNT_LAUNCH")
        )
        val directory = File("build/screenshots/current").apply { mkdirs() }
        val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        File(directory, "mobileglues-config.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test @Config(qualifiers = "en-rUS-w960dp-h720dp-land-xxhdpi")
    fun renderers() {
        // JVM fixture: native code is not loaded; only the installed-library marker is needed.
        val library = File(GlobalContext.applicationInfo.nativeLibraryDir, "libltw.so")
        library.writeBytes(byteArrayOf())
        Renderers.init(reset = true)
        try {
            val items = Renderers.getRenderers()
            val defaultId = items.first().getUniqueIdentifier()
            capture("renderers-collapsed") {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                    com.movtery.zalithlauncher.ui.screens.content.settings.layouts.ListSettingsCard(
                        modifier = Modifier.width(600.dp),
                        items = items,
                        currentId = defaultId,
                        defaultId = defaultId,
                        title = "Renderer",
                        position = com.movtery.zalithlauncher.ui.screens.content.settings.layouts.CardPosition.Single,
                        getItemId = { it.getUniqueIdentifier() },
                        getItemText = { it.getRendererName() },
                        getItemSummary = {
                            com.movtery.zalithlauncher.ui.screens.content.settings.RendererSummaryLayout(it)
                        }
                    )
                }
            }
            compose.onNodeWithText("Renderer").performClick()
            compose.mainClock.advanceTimeBy(3000)
            compose.waitForIdle()
            compose.onNodeWithText(items.last().getRendererName()).assertExists()
            saveCapture("renderers")
        } finally {
            library.delete()
            Renderers.init(reset = true)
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
            compose.onAllNodesWithTag("horizon-scene", useUnmergedTree = true).fetchSemanticsNodes().size == if (installed && !suffix.startsWith("-portrait")) 3 else 1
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
            "✦  Play"
        ) else listOf(
            "▣  Добавить аккаунт", "Все версии", "Карточки и серверы",
            "✦  Играть"
        )
        labels.forEach { compose.onNodeWithText(it).assertExists() }
        val navLabels = if (english) listOf("⌂  Home", "▤  Catalog", "⌗  Network", "⚙  Settings")
            else listOf("⌂  Главная", "▤  Каталог", "⌗  Сеть", "⚙  Настройки")
        navLabels.forEach { compose.onNodeWithContentDescription(it).assertExists() }
        if (suffix != "-1000") {
            compose.onNodeWithContentDescription(if (english) "More" else "Ещё").performClick()
            compose.onAllNodesWithText(if (english) "Files" else "Файлы").onFirst().assertExists()
            compose.onNodeWithText(if (english) "Tasks" else "Задачи").performClick()
        } else {
            compose.onAllNodesWithText("Files").onFirst().assertExists()
            compose.onNodeWithText("Tasks").assertExists()
        }
        val play = compose.onNodeWithText(if (english) "✦  Play" else "✦  Играть")
        if (installed) {
            compose.onNodeWithText("Лесная застава").assertExists()
            val actions = if (english) listOf("⚙  Configure", "▣  Worlds", "▤  Mods", "+\nAll versions")
                else listOf("⚙  Настроить", "▣  Миры", "▤  Моды", "+\nВсе версии")
            actions.filterNot { suffix.startsWith("-portrait") && it.startsWith("+") }
                .forEach { compose.onNodeWithText(it).assertExists() }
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

    @Test @Config(qualifiers = "ru-rRU-w360dp-h800dp-port-xxhdpi")
    fun homePortrait() {
        homeFixture(true, "-portrait")
        compose.onNodeWithText("✦  Играть").assertIsDisplayed()
        compose.onNodeWithContentDescription("⚙  Настройки").assertIsDisplayed()
        compose.onNodeWithText("Лесная застава").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-rUS-w360dp-h800dp-port-xxhdpi")
    fun homePortraitEmpty() {
        homeFixture(false, "-portrait-empty-en")
        compose.onNodeWithText("Download version").assertIsDisplayed()
        compose.onNodeWithContentDescription("⚙  Settings").assertIsDisplayed()
    }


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

    @Test @Config(qualifiers = "ru-rRU-w640dp-h360dp-land-xxhdpi")
    fun homeCompact() = homeFixture(true, "-640")

    @Test @Config(qualifiers = "ru-rRU-w800dp-h360dp-land-xxhdpi")
    fun homeLargeType() {
        fontScale = 1.3f
        homeFixture(true, "-800-font130")
    }

    @Test @Config(qualifiers = "en-rUS-w1000dp-h450dp-land-xxhdpi")
    fun homeWide() {
        // Wide bar exposes utilities directly. Use a separate fixture capture without compact menu assertions.
        homeFixture(true, "-1000")
    }

    @Test fun settingsSearch() {
        val navigation = ScreenBackStackViewModel()
        navigation.mainScreen.currentKey = navigation.settingsScreen
        val events = EventViewModel()
        capture("settings-search") {
            SettingsScreen(navigation.settingsScreen, navigation, {}, events, {})
        }
        compose.onNode(hasSetTextAction()).performTextInput("zz-no-such-setting")
        compose.onNodeWithText("Ничего не найдено. Попробуйте другое слово.").assertExists()
    }

    @Test fun steppedControls() {
        var switch = false
        var sliderValue = 23f
        var disabledClicked = false
        capture("stepped-controls") {
            Column(Modifier.padding(36.dp)) {
                var checked by remember { mutableStateOf(false) }
                var value by remember { mutableStateOf(23f) }
                DefaultSwitch(checked, { checked=it; switch=it }, Modifier.testTag("step-switch"))
                DefaultSwitch(false, {}, Modifier.testTag("disabled-switch"), enabled=false)
                CellSlider(value, { value=it; sliderValue=it }, Modifier.fillMaxWidth().testTag("cells"),
                    valueRange=0f..100f, steps=99)
                PositionButton(onClick={disabledClicked=true}, enabled=false) {
                    androidx.compose.material3.Text("Disabled action")
                }
            }
        }
        compose.onNode(hasTestTag("step-switch")).assertIsOff().performClick().assertIsOn()
        check(switch)
        compose.onNode(hasTestTag("disabled-switch")).assertIsNotEnabled()
        compose.onNodeWithText("Disabled action").assertIsNotEnabled()
        check(!disabledClicked)
        compose.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performSemanticsAction(SemanticsActions.SetProgress) { it(24f) }
        check(sliderValue == 24f) // twenty visual cells must not quantize real 1-unit steps
    }

    @Test fun cataloguePreview() {
        val fixture = object : PlatformSearchData {
            override fun platform() = Platform.MODRINTH
            override fun platformId() = "horizon-fixture"
            override fun platformTitle() = "Sodium"
            override fun platformDescription() = "Rendering optimization. Deterministic preview fixture; no network request."
            override fun platformAuthor() = "Example author"
            override fun platformIconUrl(): String? = null
            override fun platformDownloadCount() = 12345L
            override fun platformFollows(): Long? = null
            override fun platformModLoaders(): List<PlatformDisplayLabel>? = null
            override fun platformCategories(classes: PlatformClasses): List<PlatformFilterCode>? = null
        }
        var opened: PlatformSearchData? = null
        capture("catalogue-preview") {
            HorizonProjectPreview(fixture, { opened=it }, Modifier.fillMaxSize().padding(36.dp))
        }
        compose.onNodeWithText("Выбрать версию и установить").performClick()
        check(opened === fixture) // passes the same project to the established chooser flow
        opened = null
        compose.onNodeWithText("Sodium").performClick()
        check(opened === fixture)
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

/** Memory-backed Android preferences seam: production Compose/config logic stays unchanged. */
@Implements(value = MMKV::class, isInAndroidSdk = false)
class EmptyScreenshotMmkv {
    @org.robolectric.annotation.RealObject lateinit var real: MMKV
    private var namespace: String = ""
    private val values get() = stores.getOrPut(namespace) { mutableMapOf() }
    companion object {
        private val stores = mutableMapOf<String, MutableMap<String, Any>>()
        fun clear() = stores.clear()
        @JvmStatic @Implementation
        fun mmkvWithID(id: String): MMKV = mmkvWithID(id, 0)
        @JvmStatic @Implementation
        fun mmkvWithID(id: String, mode: Int): MMKV = Shadow.newInstanceOf(MMKV::class.java).also {
            Shadow.extract<EmptyScreenshotMmkv>(it).namespace = id
        }
    }
    @Implementation fun decodeString(key: String, defaultValue: String?): String? = getString(key, defaultValue)
    @Implementation fun getString(key: String, defaultValue: String?): String? = values[key] as? String ?: defaultValue
    @Implementation fun getBoolean(key: String, defaultValue: Boolean): Boolean = values[key] as? Boolean ?: defaultValue
    @Implementation fun containsKey(key: String): Boolean = values.containsKey(key)
    @Implementation fun allKeys(): Array<String> = values.keys.toTypedArray()
    @Implementation fun putString(key: String, value: String?): android.content.SharedPreferences.Editor {
        if (value == null) values.remove(key) else values[key] = value
        return real
    }
    @Implementation fun putBoolean(key: String, value: Boolean): android.content.SharedPreferences.Editor {
        values[key] = value
        return real
    }
    @Implementation fun remove(key: String): android.content.SharedPreferences.Editor { values.remove(key); return real }
    @Implementation fun apply() {}
}
