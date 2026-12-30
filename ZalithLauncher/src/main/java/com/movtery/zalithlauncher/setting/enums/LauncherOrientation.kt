/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.setting.enums

import android.content.pm.ActivityInfo
import com.movtery.zalithlauncher.R

/** Launcher menu only. Minecraft's VMActivity always remains landscape. */
enum class LauncherOrientation(val textRes: Int, val activityOrientation: Int) {
    LANDSCAPE(R.string.launcher_orientation_landscape, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    PORTRAIT(R.string.launcher_orientation_portrait, ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT)
}
