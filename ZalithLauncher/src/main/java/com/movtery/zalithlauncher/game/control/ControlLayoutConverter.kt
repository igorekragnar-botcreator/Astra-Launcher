/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.game.control

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.movtery.inputmap.keycodes.Lwjgl2Keycode
import com.movtery.layer_controller.data.*
import com.movtery.layer_controller.data.lang.createTranslatable
import com.movtery.layer_controller.event.ClickEvent
import com.movtery.layer_controller.layout.*
import kotlinx.serialization.SerializationException
import java.util.UUID

/**
 * FCL controllerVersion 21 <-> ZL2 button-layout bridge.
 *
 * Coordinates/sizes use 0..1000 in FCL and 0..10000 in ZL2. Key codes in FCL
 * are LWJGL2, not GLFW. Unsupported gestures, directions and styles are rejected
 * rather than silently replacing a user's bindings. Native ZL2 imports remain unchanged.
 * The schema follows FCL-Team/FoldCraftLauncher's Controller/BaseInfoData serializers.
 */
internal object ControlLayoutConverter {
    fun importLayout(json: String): ControlLayout {
        val root = JsonParser.parseString(json).asJsonObject
        if (root.has("editorVersion")) return loadLayoutFromString(json)
        check(root.has("viewGroups"), "Not an FCL or ZL2 control layout")
        check(root.number("controllerVersion", 21) == 21, "Unsupported FCL controller version")
        val layers = root.array("viewGroups").map { element ->
            val group = element.asJsonObject
            val data = group.getAsJsonObject("viewData") ?: JsonObject()
            check(data.array("directionList").isEmpty, "FCL direction pads are not yet convertible")
            ControlLayer(
                name = group.text("name", "FCL"),
                uuid = group.text("id", UUID.randomUUID().toString()),
                hide = group.text("visibility", "VISIBLE") == "INVISIBLE",
                hideWhenMouse = false, hideWhenGamepad = false,
                visibilityType = VisibilityType.ALWAYS,
                normalButtons = data.array("buttonList").map { importButton(it.asJsonObject) }
            )
        }
        return ControlLayout(
            info = ControlLayout.Info(
                createTranslatable(root.text("name", "FCL")),
                createTranslatable(root.text("author")),
                createTranslatable(root.text("description")),
                root.number("versionCode", 1), root.text("version", "1.0")
            ),
            layers = layers, editorVersion = EmptyControlLayout.editorVersion
        )
    }

    private fun importButton(button: JsonObject): NormalData {
        check(button.text("style", "Default") == "Default", "Custom FCL button styles are not yet convertible")
        val base = button.getAsJsonObject("baseInfo") ?: JsonObject()
        val event = button.getAsJsonObject("event") ?: JsonObject()
        check(!event.flag("Movable") && !event.flag("pointerFollow"), "Movable/pointer-follow FCL buttons are not convertible")
        listOf("longPressEvent", "clickEvent", "doubleClickEvent").forEach {
            check(!active(event.getAsJsonObject(it)), "FCL $it cannot be converted to a press binding")
        }
        val press = event.getAsJsonObject("pressEvent") ?: JsonObject()
        check(!press.flag("autoClick"), "FCL auto-click is not supported")
        check(press.array("bindViewGroup").isEmpty, "FCL group bindings are not yet convertible")
        listOf("openMenu", "switchTouchMode", "switchMouseMode", "input", "quickInput").forEach {
            check(!press.flag(it), "FCL $it action is not yet convertible")
        }
        val keys = press.array("outputKeycodes").map {
            val key = Lwjgl2Keycode.lwjgl2ToControlEvent(it.asInt)
            check(!key.isNullOrEmpty() && key != "GLFW_KEY_UNKNOWN", "Unsupported FCL key code ${it.asInt}")
            ClickEvent(ClickEvent.Type.Key, key)
        }
        check(press.text("outputText").isEmpty(), "FCL outputText is not a press binding")
        val width = base.getAsJsonObject("percentageWidth") ?: JsonObject()
        val height = base.getAsJsonObject("percentageHeight") ?: JsonObject()
        return NormalData(
            text = createTranslatable(button.text("text")),
            uuid = button.text("id", UUID.randomUUID().toString()),
            position = ButtonPosition(scale(base.number("xPosition")), scale(base.number("yPosition"))),
            buttonSize = ButtonSize(
                if (base.text("sizeType", "PERCENTAGE") == "ABSOLUTE") ButtonSize.Type.Dp else ButtonSize.Type.Percentage,
                base.number("absoluteWidth", 50).toFloat(), base.number("absoluteHeight", 50).toFloat(),
                scale(width.number("size", 140)), scale(height.number("size", 140)),
                reference(width), reference(height)
            ),
            visibilityType = visibility(base.text("visibilityType", "ALWAYS")),
            _clickEvents = keys, isSwipple = event.flag("swipable"),
            isPenetrable = false, isToggleable = press.flag("autoKeep")
        )
    }

    fun exportFcl(layout: ControlLayout): String {
        check(layout.styles.isEmpty() && layout.joystickStyles.isEmpty(), "Custom ZL2 styles are not yet convertible")
        val root = JsonObject()
        root.addProperty("id", UUID.randomUUID().toString())
        root.addProperty("name", layout.info.name.default)
        root.addProperty("author", layout.info.author.default)
        root.addProperty("description", layout.info.description.default)
        root.addProperty("version", layout.info.versionName)
        root.addProperty("versionCode", layout.info.versionCode)
        root.addProperty("controllerVersion", 21)
        val groups = JsonArray()
        layout.layers.forEach { layer ->
            check(layer.joystickButtons.isEmpty() && layer.textBoxes.isEmpty(), "Only button layers can be exported to FCL")
            check(layer.visibilityType == VisibilityType.ALWAYS && !layer.hideWhenMouse && !layer.hideWhenGamepad,
                "Conditional ZL2 layers cannot be exported to FCL")
            val group = JsonObject()
            group.addProperty("id", layer.uuid)
            group.addProperty("name", layer.name)
            group.addProperty("visibility", if (layer.hide) "INVISIBLE" else "VISIBLE")
            val buttons = JsonArray()
            layer.normalButtons.forEach { buttons.add(exportButton(it)) }
            val data = JsonObject()
            data.add("buttonList", buttons)
            data.add("directionList", JsonArray())
            group.add("viewData", data)
            groups.add(group)
        }
        root.add("viewGroups", groups)
        return root.toString()
    }

    private fun exportButton(button: NormalData): JsonObject {
        check(button.buttonStyle == null && !button.isPenetrable, "Styled/penetrable ZL2 buttons cannot be exported")
        check(!button.textBold && !button.textItalic && !button.textUnderline,
            "Decorated ZL2 text cannot be exported")
        check(button.buttonSize.type != ButtonSize.Type.WrapContent, "Wrap-content buttons cannot be exported")
        val outputKeys = JsonArray()
        button.clickEvents.forEach { event ->
            check(event.type == ClickEvent.Type.Key, "Only key bindings can be exported to FCL")
            val key = (1..255).firstOrNull { Lwjgl2Keycode.lwjgl2ToControlEvent(it) == event.key }
            check(key != null, "Unsupported ZL2 key ${event.key}")
            outputKeys.add(key)
        }
        val base = JsonObject()
        base.addProperty("xPosition", unscale(button.position.x))
        base.addProperty("yPosition", unscale(button.position.y))
        base.addProperty("sizeType", if (button.buttonSize.type == ButtonSize.Type.Dp) "ABSOLUTE" else "PERCENTAGE")
        base.addProperty("absoluteWidth", button.buttonSize.widthDp.toInt())
        base.addProperty("absoluteHeight", button.buttonSize.heightDp.toInt())
        base.addProperty("visibilityType", when (button.visibilityType) {
            VisibilityType.ALWAYS -> "ALWAYS"
            VisibilityType.IN_GAME -> "IN_GAME"
            VisibilityType.IN_MENU -> "MENU"
        })
        fun percentage(value: Int, reference: ButtonSize.Reference) = JsonObject().apply {
            addProperty("size", unscale(value))
            addProperty("reference", if (reference == ButtonSize.Reference.ScreenWidth) "SCREEN_WIDTH" else "SCREEN_HEIGHT")
        }
        base.add("percentageWidth", percentage(button.buttonSize.widthPercentage, button.buttonSize.widthReference))
        base.add("percentageHeight", percentage(button.buttonSize.heightPercentage, button.buttonSize.heightReference))
        val press = JsonObject().apply {
            addProperty("autoKeep", button.isToggleable)
            add("outputKeycodes", outputKeys)
        }
        val event = JsonObject().apply {
            addProperty("swipable", button.isSwipple)
            add("pressEvent", press)
        }
        return JsonObject().apply {
            addProperty("id", button.uuid)
            addProperty("text", button.text.default)
            addProperty("style", "Default")
            add("baseInfo", base)
            add("event", event)
        }
    }

    private fun active(event: JsonObject?): Boolean = event?.entrySet()?.any { (_, value) ->
        when {
            value.isJsonNull -> false
            value.isJsonArray -> !value.asJsonArray.isEmpty
            value.isJsonPrimitive && value.asJsonPrimitive.isBoolean -> value.asBoolean
            value.isJsonPrimitive && value.asJsonPrimitive.isString -> value.asString.isNotEmpty()
            else -> true
        }
    } ?: false
    private fun check(value: Boolean, message: String) {
        if (!value) throw SerializationException(message)
    }
    private fun scale(value: Int): Int {
        check(value in 0..1000, "FCL position/size is out of range")
        return value * 10
    }
    private fun unscale(value: Int): Int = (value + 5) / 10
    private fun reference(value: JsonObject) = when (value.text("reference", "SCREEN_WIDTH")) {
        "SCREEN_WIDTH" -> ButtonSize.Reference.ScreenWidth
        "SCREEN_HEIGHT" -> ButtonSize.Reference.ScreenHeight
        else -> throw SerializationException("Unknown FCL size reference")
    }
    private fun visibility(value: String) = when (value) {
        "ALWAYS" -> VisibilityType.ALWAYS
        "IN_GAME" -> VisibilityType.IN_GAME
        "MENU" -> VisibilityType.IN_MENU
        else -> throw SerializationException("Unknown FCL visibility")
    }
    private fun JsonObject.text(key: String, default: String = "") = get(key)?.takeUnless { it.isJsonNull }?.asString ?: default
    private fun JsonObject.number(key: String, default: Int = 0) = get(key)?.asInt ?: default
    private fun JsonObject.flag(key: String) = get(key)?.asBoolean ?: false
    private fun JsonObject.array(key: String) = getAsJsonArray(key) ?: JsonArray()
}
