/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content.home
import org.junit.Assert.*
import org.junit.Test
class HorizonOrderTest {
    @Test fun migrationIsRowThenColumnAndRetainsNewRecords() {
        val grid = HomeGridSnapshot(cards=listOf(
            HomeCardSnapshot(id="b",x=2,y=0), HomeCardSnapshot(id="c",x=0,y=1),
            HomeCardSnapshot(id="a",x=0,y=0), HomeCardSnapshot(id="deleted",x=0,y=0),
            HomeCardSnapshot(id="a",x=0,y=0)))
        assertEquals(listOf("a","b","c","new"), migrateHorizonOrder(grid,listOf("c","b","a","new")))
        assertEquals(5,grid.cards.size) // old persisted snapshot is never mutated
    }
    @Test fun absentGridUsesStableExistingOrder() {
        assertEquals(listOf("b","a"),migrateHorizonOrder(null,listOf("b","a","b")))
        assertEquals(emptyList<String>(),migrateHorizonOrder(null,emptyList()))
    }
    @Test fun keyboardReorderIsBoundedAndUnknownIdIsNoOp() {
        val order=listOf("a","b","c")
        assertEquals(listOf("b","a","c"),moveHorizonItem(order,"a",1))
        assertEquals(order,moveHorizonItem(order,"a",-1))
        assertEquals(order,moveHorizonItem(order,"c",1))
        assertEquals(order,moveHorizonItem(order,"missing",1))
        assertEquals(emptyList<String>(),moveHorizonItem(emptyList(),"missing",1))
    }
}
