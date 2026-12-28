/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content.home

import com.google.gson.Gson
import com.tencent.mmkv.MMKV

/** Stable row-then-column migration; duplicate/corrupt card IDs never produce duplicate slices. */
fun migrateHorizonOrder(snapshot: HomeGridSnapshot?, existingIds: List<String>): List<String> {
    val valid = existingIds.toSet()
    val old = snapshot?.cards.orEmpty().sortedWith(
        compareBy<HomeCardSnapshot> { it.y }.thenBy { it.x }.thenBy { it.id }
    ).map { it.id }.filter { it in valid }
    return (old + existingIds).distinct()
}

fun moveHorizonItem(order: List<String>, id: String, delta: Int): List<String> {
    val from = order.indexOf(id)
    if (from < 0) return order
    val target = (from + delta).coerceIn(order.indices)
    return order.toMutableList().apply { add(target, removeAt(from)) }
}

/** New order is saved separately; the original grid remains intact even if saving fails. */
object HorizonOrderStore {
    private val mmkv by lazy { MMKV.mmkvWithID("home_grid") }
    private val gson = Gson()
    fun load(ids: List<String>): List<String> {
        val value = mmkv.decodeString("horizonOrderV1", null)
        val saved = value?.let { runCatching {
            gson.fromJson(it, Array<String>::class.java).toList()
        }.getOrNull() }
        if (saved != null) return (saved.filter { it in ids } + ids).distinct()
        val legacy = HomeGridStore.load()
        val migrated = migrateHorizonOrder(legacy, ids)
        // Only a real old grid needs migration. Keep it until and after successful new save.
        if (legacy != null) save(migrated)
        return migrated
    }
    fun save(ids: List<String>): Boolean = mmkv.encode("horizonOrderV1", gson.toJson(ids))
}
