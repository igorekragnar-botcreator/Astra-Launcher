/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.movtery.zalithlauncher.ui.theme.StepShape
import com.movtery.zalithlauncher.viewmodel.ScreenBackStackViewModel
import com.movtery.zalithlauncher.viewmodel.LocalBackgroundViewModel
import kotlin.math.sin

/** Static original pixel landscape for the first Horizon slice; no remote art. */
@Composable
private fun HorizonScene(modifier: Modifier) {
    Canvas(modifier) {
        val cell = 4.dp.toPx()
        val sky = listOf(0xFF294A5B,0xFF52717B,0xFF9C8782,0xFFE2A56D)
        sky.forEachIndexed { i,c ->
            drawRect(Color(c), Offset(0f, size.height*i/4), Size(size.width,size.height/4+1))
        }
        drawCircle(Color(0xFFFFEFC0), size.height*.16f, Offset(size.width*.72f,size.height*.36f))
        listOf(0xFF7D7779,0xFF416169,0xFF24454D,0xFF0F1A1E).forEachIndexed { layer, color ->
            for (x in 0..(size.width/cell).toInt()) {
                val y=(size.height*(.59f+layer*.09f)+
                    sin(x*.13f+layer*2)*size.height*.07f+
                    sin(x*.41f+layer)*size.height*.035f).toInt()/cell.toInt().coerceAtLeast(1)*cell
                drawRect(Color(color),Offset(x*cell,y),Size(cell+1,size.height-y))
            }
        }
        for(x in 5..(size.width/cell).toInt() step 13) {
            val h=(7+x%11)*cell
            for(row in 0..7) {
                val half=(row/2+1)*cell
                drawRect(Color(0xFF10262B),Offset(x*cell-half,size.height-h+row*cell),Size(half*2,cell))
            }
        }
    }
}

@Composable
fun LauncherScreen(
    backStackViewModel: ScreenBackStackViewModel,
    navigateToVersions: (Version) -> Unit,
    onLaunchGame: (Version?) -> Unit,
    onQuickPlayServer: (Version?, String) -> Unit,
    onOpenLink: (String) -> Unit,
    startGuideOnce: (GuideKeys.Keys) -> Unit,
) {
    var cards by remember { mutableStateOf(false) }
    if (cards) {
        Column {
            TextButton(onClick={cards=false}) { Text(stringResource(R.string.horizon_back)) }
            Box(Modifier.weight(1f)) {
                LegacyLauncherScreen(backStackViewModel,navigateToVersions,onLaunchGame,
                    onQuickPlayServer,onOpenLink,startGuideOnce)
            }
        }
        return
    }
    val versions by VersionsManager.versions.collectAsStateWithLifecycle()
    val current by VersionsManager.currentVersion.collectAsStateWithLifecycle()
    val account by AccountsManager.currentAccountFlow.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Version?>(null) }
    val version = selected?.takeIf { it in versions } ?: current ?: versions.firstOrNull()
    fun allVersions() { backStackViewModel.mainScreen.navigateTo(NormalNavKey.VersionsManager) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val inset=36.dp
        val sliceCount=if(maxWidth<720.dp) 2 else 3
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (LocalBackgroundViewModel.current?.isValid != true) {
                        HorizonScene(Modifier.fillMaxSize())
                    }
                    Surface(Modifier.padding(start=inset,top=12.dp), shape=StepShape(),
                        color=MaterialTheme.colorScheme.surface.copy(alpha=.9f)) {
                        TextButton(onClick={backStackViewModel.mainScreen.navigateTo(NormalNavKey.AccountManager())}) {
                            Text("▣  "+(account?.username ?: stringResource(R.string.horizon_add_account)))
                        }
                    }
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha=.8f)).padding(horizontal=inset,vertical=10.dp)) {
                        Text(version?.getVersionName() ?: stringResource(R.string.horizon_no_versions),
                            style=MaterialTheme.typography.displayLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(version?.getVersionInfo()?.getInfoString() ?: stringResource(R.string.horizon_empty_description),
                            style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if(versions.isNotEmpty()) {
                    versions.filter { it != version }.take(sliceCount).forEach { other ->
                        Surface(Modifier.width(56.dp).fillMaxHeight().clickable {
                            selected=other
                            VersionsManager.saveVersion(other)
                        },color=MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Box(contentAlignment=Alignment.Center) {
                                Text(other.getVersionName(),Modifier.requiredWidth(220.dp).rotate(-90f),
                                    style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }
                    }
                    TextButton(onClick={allVersions()},modifier=Modifier.width(96.dp).fillMaxHeight()) {
                        Text("+\n" + stringResource(R.string.horizon_all_versions),style=MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=inset,vertical=4.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(version==null) {
                    Button(onClick={backStackViewModel.navigateToDownload()},shape=StepShape()) { Text(stringResource(R.string.horizon_download_version)) }
                } else {
                    TextButton(onClick={navigateToVersions(version)}) { Text(stringResource(R.string.horizon_configure)) }
                    TextButton(onClick={
                        val key=NestedNavKey.VersionSettings(version)
                        key.clearWith(NormalNavKey.Versions.SavesManager)
                        backStackViewModel.mainScreen.navigateTo(key)
                    }) { Text(stringResource(R.string.horizon_worlds)) }
                    TextButton(onClick={
                        val key=NestedNavKey.VersionSettings(version)
                        key.clearWith(NormalNavKey.Versions.ModsManager)
                        backStackViewModel.mainScreen.navigateTo(key)
                    }) { Text(stringResource(R.string.horizon_mods)) }
                }
                TextButton(onClick={allVersions()}) { Text(stringResource(R.string.horizon_all_versions)) }
                TextButton(onClick={cards=true}) { Text(stringResource(R.string.horizon_cards_servers)) }
            }
        }
    }
}

/** Shared by the app shell and the JVM capture: all callbacks remain real routes. */
@Composable
fun HorizonBottomBar(
    selected: Int,
    onHome: () -> Unit, onCatalog: () -> Unit, onNetwork: () -> Unit,
    onSettings: () -> Unit, onFiles: () -> Unit, onTasks: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier=Modifier,
) {
    val palette=MaterialTheme.colorScheme
    val installed by VersionsManager.versions.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth().background(palette.surface).navigationBarsPadding()
        .heightIn(min=64.dp).padding(horizontal=36.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf(
            R.string.horizon_nav_home, R.string.horizon_nav_catalog,
            R.string.horizon_nav_network, R.string.horizon_nav_settings
        ).forEachIndexed { i,label ->
            Column(Modifier.weight(1f)) {
                TextButton(onClick=listOf(onHome,onCatalog,onNetwork,onSettings)[i]) {
                    Text(stringResource(label),maxLines=1,overflow=TextOverflow.Ellipsis,
                        color=if(selected==i) palette.onSurface else palette.onSurfaceVariant)
                }
                Box(Modifier.fillMaxWidth().height(4.dp).background(if(selected==i) palette.primary else Color.Transparent))
            }
        }
        TextButton(onClick=onFiles) { Text(stringResource(R.string.horizon_files)) }
        TextButton(onClick=onTasks) { Text(stringResource(R.string.horizon_tasks)) }
        Button(onClick=onPlay,enabled=installed.isNotEmpty(),shape=StepShape(),modifier=Modifier.widthIn(min=144.dp).height(60.dp),
            colors=ButtonDefaults.buttonColors(containerColor=palette.primaryContainer,contentColor=palette.onPrimaryContainer)) {
            Text(stringResource(R.string.horizon_play),style=MaterialTheme.typography.titleLarge)
        }
    }
}
