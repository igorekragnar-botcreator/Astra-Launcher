/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content

import com.movtery.guide.guideNode
import androidx.compose.runtime.LaunchedEffect

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.movtery.zalithlauncher.ui.screens.content.home.*
import com.movtery.zalithlauncher.ui.screens.content.home.version.VersionCardManager
import com.movtery.zalithlauncher.ui.screens.content.home.version.VersionCardStatus

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.utils.animation.getAdjustedDelayMillis
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.game.account.AccountsManager
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import com.movtery.zalithlauncher.ui.guide.GuideKeys
import com.movtery.zalithlauncher.ui.screens.*
import com.movtery.zalithlauncher.ui.theme.scene.PixelScene
import com.movtery.zalithlauncher.ui.theme.StepShape
import com.movtery.zalithlauncher.viewmodel.ScreenBackStackViewModel
import com.movtery.zalithlauncher.viewmodel.LocalBackgroundViewModel

@Composable
fun LauncherScreen(
    backStackViewModel: ScreenBackStackViewModel,
    navigateToVersions: (Version) -> Unit,
    onLaunchGame: (Version?) -> Unit,
    onQuickPlayServer: (Version?, String) -> Unit,
    onOpenLink: (String) -> Unit,
    startGuideOnce: (GuideKeys.Keys) -> Unit,
    onOpenVersionFiles: (Version) -> Unit = {},
) {
    var cards by rememberSaveable { mutableStateOf(false) }
    BackHandler(cards) { cards = false }
    if (cards) {
        Column {
            TextButton(modifier=Modifier.heightIn(min=48.dp),onClick={cards=false}) { Text(stringResource(R.string.horizon_back)) }
            Box(Modifier.weight(1f)) {
                LegacyLauncherScreen(backStackViewModel,navigateToVersions,onLaunchGame,
                    onQuickPlayServer,onOpenLink,startGuideOnce)
            }
        }
        return
    }
    LaunchedEffect(Unit) { startGuideOnce(GuideKeys.Main) }
    val versions by VersionsManager.versions.collectAsStateWithLifecycle()
    val current by VersionsManager.currentVersion.collectAsStateWithLifecycle()
    val account by AccountsManager.currentAccountFlow.collectAsStateWithLifecycle()
    val pinned by VersionCardManager.cards.collectAsStateWithLifecycle()
    val cardPaths = remember(pinned) { pinned.mapNotNull { card ->
        (card.status as? VersionCardStatus.Available)?.version?.let {
            card.record.cardId to it.getVersionPath().absolutePath
        }
    }.toMap() }
    var order by remember(versions, cardPaths) {
        val paths = versions.map { it.getVersionPath().absolutePath }
        val ids = cardPaths.keys.toList() + paths.filter { it !in cardPaths.values }
        mutableStateOf(HorizonOrderStore.load(ids).map { cardPaths[it] ?: it }.distinct())
    }
    val ordered = versions.sortedBy { order.indexOf(it.getVersionPath().absolutePath).let { n ->
        if (n < 0) Int.MAX_VALUE else n
    } }
    var menuVersion by remember { mutableStateOf<Version?>(null) }
    menuVersion?.let { item ->
        AlertDialog(onDismissRequest = { menuVersion = null },
            title = { Text(item.getVersionName()) },
            text = { Column {
                listOf(-1 to R.string.horizon_move_left, 1 to R.string.horizon_move_right).forEach { (delta, label) ->
                    TextButton(onClick = {
                        val updated = moveHorizonItem(order, item.getVersionPath().absolutePath, delta)
                        // Keep in-memory and saved order consistent if storage rejects the write.
                        val ids = updated.map { path -> cardPaths.entries.firstOrNull { it.value == path }?.key ?: path }
                        if (HorizonOrderStore.save(ids)) order = updated
                        menuVersion = null
                    }) { Text(stringResource(label)) }
                }
                TextButton(onClick = { menuVersion = null; navigateToVersions(item) }) {
                    Text(stringResource(R.string.horizon_configure))
                }
            } },
            confirmButton = { TextButton(onClick = { menuVersion = null }) {
                Text(stringResource(R.string.generic_cancel))
            } })
    }
    var selected by remember { mutableStateOf<Version?>(null) }
    val version = selected?.takeIf { it in versions } ?: current ?: versions.firstOrNull()
    fun allVersions() { backStackViewModel.mainScreen.navigateTo(NormalNavKey.VersionsManager) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 480.dp
        val inset=if (narrow) 20.dp else 36.dp
        val sliceCount=when { narrow -> 0; maxWidth >= 1000.dp -> 5; maxWidth < 720.dp -> 2; else -> 3 }
        val compact = maxWidth < 720.dp || LocalDensity.current.fontScale > 1.15f
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth().pointerInput(ordered, version) {
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onHorizontalDrag = { _, amount -> distance += amount },
                    onDragEnd = {
                        if (kotlin.math.abs(distance) > size.width * .35f && ordered.isNotEmpty()) {
                            val index = ordered.indexOf(version).coerceAtLeast(0)
                            val next = ordered[(index + if (distance < 0) 1 else -1).coerceIn(ordered.indices)]
                            selected = next; VersionsManager.saveVersion(next)
                        }
                    })
            }, horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().guideNode(key = GuideKeys.Main.Step.CardTip)) {
                    if (LocalBackgroundViewModel.current?.isValid != true) {
                        Crossfade(targetState = version?.getVersionPath()?.absolutePath,
                            animationSpec = tween(if (AllSettings.launcherAnimateExtent.state == 0) 0 else getAdjustedDelayMillis(140))) { path ->
                            PixelScene(path, Modifier.fillMaxSize())
                        }
                    }
                    Surface(Modifier.guideNode(key = GuideKeys.Main.Step.Account).padding(start=inset,top=12.dp), shape=StepShape(),
                        color=MaterialTheme.colorScheme.surface.copy(alpha=.9f)) {
                        TextButton(modifier=Modifier.heightIn(min=48.dp),onClick={backStackViewModel.mainScreen.navigateTo(NormalNavKey.AccountManager())}) {
                            Text("▣  "+(account?.username ?: stringResource(R.string.horizon_add_account)))
                        }
                    }
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha=.8f)).padding(horizontal=inset,vertical=10.dp)) {
                        Text(version?.getVersionName() ?: stringResource(R.string.horizon_no_versions),
                            style=if (compact || (version?.getVersionName()?.length ?: 0) > 22) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(version?.getVersionInfo()?.getInfoString() ?: stringResource(R.string.horizon_empty_description),
                            style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if(versions.isNotEmpty()) {
                    ordered.filter { it != version }.take(sliceCount).forEach { other ->
                        Surface(Modifier.width(56.dp).fillMaxHeight()
                            .semantics { contentDescription = other.getVersionName() }
                            .combinedClickable(
                                onLongClick = { menuVersion = other },
                                onClick = { selected=other; VersionsManager.saveVersion(other) }
                            ),color=MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Box(contentAlignment=Alignment.Center) {
                                PixelScene(other.getVersionPath().absolutePath, Modifier.fillMaxSize())
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha=.55f)))
                                Text(other.getVersionName(),Modifier.requiredWidth(220.dp).rotate(-90f).clearAndSetSemantics { },
                                    style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (!narrow) TextButton(onClick={allVersions()},modifier=Modifier.guideNode(key = GuideKeys.Main.Step.VersionList).width(if (LocalDensity.current.fontScale > 1.15f) 120.dp else 96.dp).fillMaxHeight()) {
                        Text("+\n" + stringResource(R.string.horizon_all_versions),style=MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=inset,vertical=4.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(version==null) {
                    Button(onClick={backStackViewModel.navigateToDownload()},shape=StepShape()) { Text(stringResource(R.string.horizon_download_version)) }
                } else {
                    TextButton(modifier = Modifier.heightIn(min=48.dp), onClick={navigateToVersions(version)}) { Text(stringResource(R.string.horizon_configure)) }
                    TextButton(modifier=Modifier.heightIn(min=48.dp),onClick={
                        val key=NestedNavKey.VersionSettings(version)
                        key.clearWith(NormalNavKey.Versions.SavesManager)
                        backStackViewModel.mainScreen.navigateTo(key)
                    }) { Text(stringResource(R.string.horizon_worlds)) }
                    TextButton(modifier=Modifier.heightIn(min=48.dp),onClick={
                        val key=NestedNavKey.VersionSettings(version)
                        key.clearWith(NormalNavKey.Versions.ModsManager)
                        backStackViewModel.mainScreen.navigateTo(key)
                    }) { Text(stringResource(R.string.horizon_mods)) }
                    TextButton(onClick = { onOpenVersionFiles(version) }, modifier=Modifier.heightIn(min=48.dp)) {
                        Text(stringResource(R.string.horizon_files))
                    }
                }
                if (version != null) TextButton(onClick = { menuVersion = version }, modifier=Modifier.heightIn(min=48.dp)) {
                    Text(stringResource(R.string.generic_more))
                }
                TextButton(modifier=Modifier.heightIn(min=48.dp),onClick={allVersions()}) { Text(stringResource(R.string.horizon_all_versions)) }
                TextButton(modifier=Modifier.heightIn(min=48.dp),onClick={cards=true}) { Text(stringResource(R.string.horizon_cards_servers)) }
            }
        }
    }
}

/** Shared by the production shell and real Compose captures. */
@Composable
fun HorizonBottomBar(
    selected: Int,
    onHome: () -> Unit, onCatalog: () -> Unit, onNetwork: () -> Unit,
    onSettings: () -> Unit, onFiles: () -> Unit, onTasks: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier=Modifier,
    isLaunching: Boolean = false
) {
    val palette=MaterialTheme.colorScheme
    val installed by VersionsManager.versions.collectAsStateWithLifecycle()
    BoxWithConstraints(modifier.fillMaxWidth().background(palette.surface).navigationBarsPadding()) {
        val compact = maxWidth < 720.dp || LocalDensity.current.fontScale > 1.15f
        var menu by remember { mutableStateOf(false) }
        val playWidth = if (LocalDensity.current.fontScale > 1.15f) 216.dp else if (compact) 168.dp else if (selected==0) 216.dp else 176.dp
        val showUtilityMenu = maxWidth < 1000.dp
        val moreLabel = stringResource(R.string.generic_more)
        val narrow = maxWidth < 480.dp
        val playButton: @Composable (Modifier) -> Unit = { playModifier ->
            Button(onClick=onPlay,enabled=installed.isNotEmpty() && !isLaunching,shape=StepShape(),
                modifier=playModifier
                    .heightIn(min=60.dp),
                colors=ButtonDefaults.buttonColors(containerColor=palette.primaryContainer,
                    contentColor=palette.onPrimaryContainer)) {
                if(isLaunching) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
                Text(stringResource(if(isLaunching) R.string.horizon_launch_busy else R.string.horizon_play),
                    style=MaterialTheme.typography.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
        Column {
        if (narrow) playButton(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp))
        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(horizontal=if (narrow) 12.dp else 36.dp),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            listOf(R.string.horizon_nav_home, R.string.horizon_nav_catalog,
                R.string.horizon_nav_network, R.string.horizon_nav_settings).forEachIndexed { i, res ->
                val label=stringResource(res)
                val interaction=remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Column(Modifier.weight(if (compact && selected==i) 1.8f else 1f).widthIn(min=48.dp)
                    .semantics { contentDescription=label }
                    .selectable(selected=selected==i, role=Role.Tab,
                        interactionSource=interaction, indication=null,
                        onClick=listOf(onHome,onCatalog,onNetwork,onSettings)[i])
                    .then(if(focused) Modifier.border(2.dp,palette.onSurface,StepShape()) else Modifier),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.heightIn(min=48.dp).padding(horizontal=4.dp,vertical=8.dp),
                        contentAlignment=Alignment.Center) {
                        Text(if(compact && selected!=i) label.substringBefore("  ") else label,
                            maxLines=1,overflow=TextOverflow.Ellipsis,
                            color=if(selected==i) palette.onSurface else palette.onSurfaceVariant)
                    }
                    Box(Modifier.fillMaxWidth().height(4.dp)
                        .background(if(selected==i) palette.primary else Color.Transparent))
                }
            }
            if(showUtilityMenu) {
                Box {
                    TextButton(onClick={menu=true},modifier=Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp)) {
                        Text("…",Modifier.semantics { contentDescription = moreLabel })
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        DropdownMenuItem(text={Text(stringResource(R.string.horizon_files))},
                            onClick={menu=false;onFiles()})
                        DropdownMenuItem(text={Text(stringResource(R.string.horizon_tasks))},
                            onClick={menu=false;onTasks()})
                    }
                }
            } else {
                TextButton(onClick=onFiles) { Text(stringResource(R.string.horizon_files)) }
                TextButton(onClick=onTasks) { Text(stringResource(R.string.horizon_tasks)) }
            }
            if (!narrow) playButton(Modifier.width(playWidth))
        }
        }
    }
}
