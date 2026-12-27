/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.theme.scene

import org.junit.Assert.*
import org.junit.Test

class PixelLandscapeTest {
    @Test fun emptyHomeUsesSnow() {
        assertEquals(ScenePalette.SNOW, sceneFor(null).palette)
    }

    @Test fun folderIdentityIsStableIncludingUnicode() {
        val path = "/games/versions/Лесная застава"
        assertEquals(sceneFor(path), sceneFor(path))
        assertArrayEquals(renderLandscape(sceneFor(path)), renderLandscape(sceneFor(path)))
    }

    @Test fun folderChangeChangesArt() {
        val first = renderLandscape(sceneFor("/games/versions/first"))
        val second = renderLandscape(sceneFor("/games/versions/second"))
        assertFalse(first.contentEquals(second))
    }

    @Test fun allPalettesProduceSmallOpaqueRasters() {
        ScenePalette.entries.forEach { palette ->
            val pixels = renderLandscape(SceneSpec(Int.MIN_VALUE, palette))
            assertEquals(240 * 120, pixels.size)
            assertTrue(pixels.all { (it ushr 24) == 255 })
        }
    }

    @Test fun cacheHitReusesTheImage() {
        val cache = SceneCache<String, Any>(2)
        val image = cache.getOrPut("first") { Any() }
        assertSame(image, cache.getOrPut("first") { error("Must use cached value") })
    }

    @Test fun cacheEvictsLeastRecentlyUsed() {
        val cache = SceneCache<String, Any>(2)
        val first = cache.getOrPut("first") { Any() }
        val second = cache.getOrPut("second") { Any() }
        assertSame(first, cache.getOrPut("first") { Any() })
        cache.getOrPut("third") { Any() }
        assertEquals(2, cache.size())
        assertNotSame(second, cache.getOrPut("second") { Any() })
    }

    @Test fun thirtyFastChangesKeepCacheBounded() {
        val cache = SceneCache<SceneSpec, IntArray>(6)
        repeat(30) { index ->
            val spec = sceneFor("/games/versions/$index")
            cache.getOrPut(spec) { renderLandscape(spec) }
            assertTrue(cache.size() <= 6)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun cacheRejectsZeroCapacity() {
        SceneCache<String, Any>(0)
    }
}
