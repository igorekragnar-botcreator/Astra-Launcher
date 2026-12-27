/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.game

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Check the actual manifest declarations without Android's default-value stubs. */
class ModpackIntentManifestTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private fun filters(): List<Element> {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val aliases = document.getElementsByTagName("activity-alias")
        val alias = (0 until aliases.length).map { aliases.item(it) as Element }.single {
            it.getAttributeNS(android, "name") == "com.movtery.activity.ImportModpackActivity"
        }
        val nodes = alias.getElementsByTagName("intent-filter")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
    private fun Element.values(tag: String, attribute: String): Set<String> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .map { it.getAttributeNS(android, attribute) }.filter { it.isNotEmpty() }.toSet()
    }
    @Test fun unrelatedMimeTypesAreNotAccepted() {
        for (filter in filters()) {
            val types = filter.values("data", "mimeType")
            assertFalse(types.contains("application/*"))
            assertFalse(types.contains("*/*"))
            assertFalse(types.contains("application/pdf"))
            assertFalse(types.contains("application/json"))
            if ("application/octet-stream" in types) {
                assertEquals(setOf("android.intent.action.VIEW"), filter.values("action", "name"))
                assertEquals(setOf(""".*\\.mrpack""", """.*\\.zip"""), filter.values("data", "pathPattern"))
                assertEquals(setOf("*"), filter.values("data", "host"))
            }
        }
    }
    @Test fun zipAndMrpackMimeTypesWorkForViewAndSend() {
        for (action in listOf("VIEW", "SEND")) {
            val matching = filters().filter { "android.intent.action.$action" in it.values("action", "name") }
            for (type in listOf("application/zip", "application/x-zip-compressed",
                "application/x-modrinth-modpack+zip", "application/x-modrinth-modpack")) {
                assertTrue("$action must support $type",
                    matching.any { type in it.values("data", "mimeType") })
            }
        }
    }
}
