/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.control

import com.movtery.layer_controller.data.VisibilityType
import com.movtery.layer_controller.layout.ControlLayout
import kotlinx.serialization.json.Json
import kotlinx.serialization.SerializationException
import org.junit.Assert.*
import org.junit.Test

class ControlLayoutConverterTest {
    private val fcl = """{"name":"My layout","author":"Player","controllerVersion":21,
        "viewGroups":[{"id":"layer","name":"Controls","visibility":"INVISIBLE","viewData":{
        "buttonList":[{"id":"forward","text":"W","baseInfo":{"xPosition":125,"yPosition":900,
        "visibilityType":"IN_GAME","percentageWidth":{"size":140,"reference":"SCREEN_HEIGHT"}},
        "event":{"swipable":true,"pressEvent":{"outputKeycodes":[17],"autoKeep":true}}}],
        "directionList":[]}}]}"""

    @Test fun importsRealFclSchemaAndLwjgl2Keys() {
        val layout = ControlLayoutConverter.importLayout(fcl)
        assertEquals("My layout", layout.info.name.default)
        val layer = layout.layers.single()
        assertTrue(layer.hide)
        val button = layer.normalButtons.single()
        assertEquals(1250, button.position.x)
        assertEquals(9000, button.position.y)
        assertEquals(1400, button.buttonSize.widthPercentage)
        assertEquals("GLFW_KEY_W", button.clickEvents.single().key)
        assertEquals(VisibilityType.IN_GAME, button.visibilityType)
        assertTrue(button.isToggleable)
        assertTrue(button.isSwipple)
    }
    @Test fun bothDirectionsPreserveSupportedLayout() {
        val first = ControlLayoutConverter.importLayout(fcl)
        assertEquals(first, ControlLayoutConverter.importLayout(ControlLayoutConverter.exportFcl(first)))
        val native = Json.encodeToString(ControlLayout.serializer(), first)
        assertEquals(first, ControlLayoutConverter.importLayout(native))
    }
    @Test(expected = SerializationException::class)
    fun rejectsUnknownKeyInsteadOfLosingBinding() {
        ControlLayoutConverter.importLayout(fcl.replace("[17]", "[99999]"))
    }
    @Test(expected = SerializationException::class)
    fun rejectsUnsupportedGestureInsteadOfLosingBinding() {
        ControlLayoutConverter.importLayout(fcl.replace("\"swipable\":true", "\"clickEvent\":{\"outputKeycodes\":[17]}"))
    }
    @Test(expected = SerializationException::class)
    fun rejectsFutureFclVersion() {
        ControlLayoutConverter.importLayout(fcl.replace(":21", ":999"))
    }
    @Test(expected = SerializationException::class)
    fun rejectsUnrecognizedLayout() {
        ControlLayoutConverter.importLayout("{}")
    }
}
