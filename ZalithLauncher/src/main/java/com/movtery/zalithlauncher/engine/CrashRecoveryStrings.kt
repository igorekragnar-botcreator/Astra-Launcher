package com.movtery.zalithlauncher.engine

import androidx.annotation.StringRes
import com.movtery.zalithlauncher.R

/** Never display engine-provided English headlines in a localized crash screen. */
@StringRes
internal fun CrashRecovery.causeString(kind: String?): Int = when (kind) {
    "heap_exhausted" -> R.string.crash_help_memory
    "renderer_init" -> R.string.crash_help_renderer
    "dependency_resolution" -> R.string.crash_help_mods
    "mixin_failure" -> R.string.crash_help_mixin
    "unsupported_java" -> R.string.crash_help_java
    "corrupt_asset" -> R.string.crash_help_corrupt
    "jvm_start_failure" -> R.string.crash_help_jvm
    else -> R.string.crash_help_unknown
}

@StringRes
internal fun CrashRecovery.adviceString(kind: String?): Int = when (kind) {
    "heap_exhausted" -> R.string.crash_help_memory_advice
    "renderer_init" -> R.string.crash_help_renderer_advice
    "dependency_resolution", "mixin_failure" -> R.string.crash_help_mods_advice
    "unsupported_java" -> R.string.crash_help_java_advice
    "corrupt_asset" -> R.string.crash_help_corrupt_advice
    "jvm_start_failure" -> R.string.crash_help_jvm_advice
    else -> R.string.crash_help_unknown_advice
}
