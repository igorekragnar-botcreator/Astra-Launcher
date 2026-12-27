package com.movtery.zalithlauncher.ui.activities

import android.content.Context
import android.content.Intent
import com.movtery.zalithlauncher.game.launch.LaunchConfig

internal const val EXTRA_CRASH_RECOVERY = "com.movtery.zalithlauncher.CRASH_RECOVERY"

/**
 * ProcessPhoenix restarts the launcher, not VMActivity. MainActivity consumes this
 * internal request and enters the normal preflight/account/mod/integrity/backup pipeline.
 */
internal fun recoveryLaunchIntent(context: Context, config: LaunchConfig): Intent =
    Intent(context, MainActivity::class.java).putExtra(EXTRA_CRASH_RECOVERY, config)
