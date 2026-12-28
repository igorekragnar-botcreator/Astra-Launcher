/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.theme.scene

import kotlin.math.sin

/** Original generated art; no remote images or game textures. */
internal enum class ScenePalette(
    val sky: IntArray, val disc: Int, val far: Int, val middle: Int, val near: Int, val trees: Int
) {
    DUSK(intArrayOf(0xFF294A5B.toInt(), 0xFF52717B.toInt(), 0xFF9C8782.toInt(), 0xFFE2A56D.toInt()),
        0xFFFFEFC0.toInt(), 0xFF7D7779.toInt(), 0xFF416169.toInt(), 0xFF24454D.toInt(), 0xFF10262B.toInt()),
    DAY(intArrayOf(0xFF386F8A.toInt(), 0xFF6399AC.toInt(), 0xFF9EBEBD.toInt(), 0xFFD6CFAC.toInt()),
        0xFFFFE8AD.toInt(), 0xFF698D8D.toInt(), 0xFF3B7770.toInt(), 0xFF25534D.toInt(), 0xFF123731.toInt()),
    SNOW(intArrayOf(0xFF3C5B70.toInt(), 0xFF7695A8.toInt(), 0xFFB1C3CB.toInt(), 0xFFDFDDD0.toInt()),
        0xFFF7EDD2.toInt(), 0xFF9BABB4.toInt(), 0xFF6C8C9C.toInt(), 0xFF3E6473.toInt(), 0xFF23434F.toInt()),
    SAND(intArrayOf(0xFF625C78.toInt(), 0xFFA07984.toInt(), 0xFFD5A17D.toInt(), 0xFFEAC187.toInt()),
        0xFFFFE0A3.toInt(), 0xFFAE837A.toInt(), 0xFF8D6F68.toInt(), 0xFF5B5353.toInt(), 0xFF343D40.toInt()),
    NIGHT(intArrayOf(0xFF142531.toInt(), 0xFF233C50.toInt(), 0xFF3C5164.toInt(), 0xFF776C7E.toInt()),
        0xFFE4DFCA.toInt(), 0xFF535A70.toInt(), 0xFF364D5D.toInt(), 0xFF233B49.toInt(), 0xFF132A34.toInt())
}

internal data class SceneSpec(val seed: Int, val palette: ScenePalette)

/** Folder identity, never locale, list index, time, or a random process seed. */
internal fun sceneFor(versionPath: String?): SceneSpec {
    if (versionPath == null) return SceneSpec(0, ScenePalette.SNOW)
    val seed = versionPath.hashCode()
    return SceneSpec(seed, ScenePalette.entries[Math.floorMod(seed, ScenePalette.entries.size)])
}

internal const val SCENE_WIDTH = 240
internal const val SCENE_HEIGHT = 120

/**
 * Small opaque ARGB raster, not a full-resolution canvas on every frame.
 * One source pixel is about 3 dp at a 720x360 dp pane. Cropped slices reuse it.
 */
internal fun renderLandscape(spec: SceneSpec): IntArray {
    val w = SCENE_WIDTH
    val h = SCENE_HEIGHT
    val palette = spec.palette
    val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    val pixels = IntArray(w * h) { index ->
        val x = index % w
        val y = index / w
        val position = y.toFloat() * 3 / h
        val band = position.toInt().coerceAtMost(2)
        val next = if ((position - band) * 16 > bayer[(y % 4) * 4 + x % 4]) 1 else 0
        palette.sky[band + next]
    }
    fun rect(left: Int, top: Int, width: Int, height: Int, color: Int) {
        for (y in top.coerceAtLeast(0) until (top + height).coerceAtMost(h)) {
            for (x in left.coerceAtLeast(0) until (left + width).coerceAtMost(w)) pixels[y * w + x] = color
        }
    }
    val sunX = w * 2 / 3 + (spec.seed ushr 8) % 25
    val sunY = h / 3
    val radius = if (palette == ScenePalette.NIGHT) 10 else 16
    for (y in sunY - radius..sunY + radius) {
        for (x in sunX - radius..sunX + radius) {
            if ((x - sunX) * (x - sunX) + (y - sunY) * (y - sunY) <= radius * radius) {
                rect(x, y, 1, 1, palette.disc)
            }
        }
    }
    // Short cloud bars remain on the integer grid.
    repeat(4) { i ->
        val x = (((spec.seed ushr (i * 5)) and 255) + i * 41) % w
        rect(x, 12 + i * 8, 18 + i * 3, 2, palette.sky[1])
    }
    listOf(palette.far, palette.middle, palette.near).forEachIndexed { layer, color ->
        val phase = ((spec.seed ushr (layer * 7)) and Int.MAX_VALUE) % 97
        for (x in 0 until w) {
            val y = (h * (.5f + layer * .115f) +
                sin((x + phase) * (.065f + layer * .02f)) * h * .09f +
                sin((x + phase) * .23f) * h * .025f).toInt()
            rect(x, y, 1, h - y, color)
        }
    }
    if (palette != ScenePalette.SAND) {
        for (x in 4 until w step 17) {
            val height = 14 + (((spec.seed ushr (x % 24)) and 31) + x) % 18
            rect(x, h - height, 1, height, palette.trees)
            for (row in 0..9) {
                val half = row / 2 + 1
                rect(x - half, h - height + row, half * 2 + 1, 1, palette.trees)
            }
        }
    }
    rect(0, h - 4, w, 4, 0xFF0F1A1E.toInt())
    return pixels
}

/** Bounded access-order cache; eviction releases references, never recycles a live image. */
internal class SceneCache<K, V : Any>(private val capacity: Int) {
    init { require(capacity > 0) }
    private val values = LinkedHashMap<K, V>(capacity, .75f, true)

    @Synchronized
    fun getOrPut(key: K, create: () -> V): V {
        values[key]?.let { return it }
        val value = create()
        values[key] = value
        if (values.size > capacity) values.remove(values.keys.first())
        return value
    }

    @Synchronized
    fun size(): Int = values.size
}
