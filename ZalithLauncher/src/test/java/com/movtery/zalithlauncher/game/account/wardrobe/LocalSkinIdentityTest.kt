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

package com.movtery.zalithlauncher.game.account.wardrobe

import com.movtery.zalithlauncher.game.account.Account
import com.movtery.zalithlauncher.game.account.offline.LoadedSkin
import com.movtery.zalithlauncher.game.account.offline.OfflineYggdrasilServer
import kotlinx.serialization.json.*
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class LocalSkinIdentityTest {
    @Test fun skinModelTravelsInTextureMetadataNotUuid() {
        val account = Account(username = "Player", profileId = "1234567890abcdef1234567890abcdef")
        val id = account.profileId
        for (model in listOf(SkinModelType.STEVE, SkinModelType.ALEX, SkinModelType.NONE)) {
            account.updateLocalSkinModel(model)
            val character = OfflineYggdrasilServer.Character(
                uuid = account.profileId, name = account.username,
                skin = LoadedSkin(skinHash = "fixture", model = account.skinModelType)
            )
            val response = Json.parseToJsonElement(
                character.toCompleteResponse("http://localhost") { "fixture-signature" }
            ).jsonObject
            assertEquals(id, response.getValue("id").jsonPrimitive.content)
            val encoded = response.getValue("properties").jsonArray[0].jsonObject
                .getValue("value").jsonPrimitive.content
            val payload = Json.parseToJsonElement(
                String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
            ).jsonObject
            assertEquals(id, payload.getValue("profileId").jsonPrimitive.content)
            val texture = payload.getValue("textures").jsonObject.getValue("SKIN").jsonObject
            if (model == SkinModelType.ALEX) {
                assertEquals("slim", texture.getValue("metadata").jsonObject
                    .getValue("model").jsonPrimitive.content)
            } else {
                assertFalse(texture.containsKey("metadata"))
            }
        }
    }
    @Test fun classicSlimResetPreservesExistingIdentity() {
        // Existing/custom UUIDs must not be replaced with a newly generated one.
        val existing = "1234567890abcdef1234567890abcdef"
        val account = Account(username = "Player", profileId = existing)
        for (model in listOf(SkinModelType.STEVE, SkinModelType.ALEX, SkinModelType.NONE)) {
            account.updateLocalSkinModel(model)
            assertEquals(existing, account.profileId)
            assertEquals(model, account.skinModelType)
        }
    }
    @Test fun generatedIdentityIsUnchangedFromOldNoSkinAlgorithm() {
        val account = Account(username = "Steve")
        assertEquals("000000000000300590000000004c7e3b", account.profileId)
        val id = account.profileId
        account.updateLocalSkinModel(SkinModelType.ALEX)
        assertEquals(id, account.profileId)
        assertEquals("slim", account.skinModelType.modelType)
        account.updateLocalSkinModel(SkinModelType.STEVE)
        assertEquals(id, account.profileId)
        assertEquals("classic", account.skinModelType.modelType)
    }
}
