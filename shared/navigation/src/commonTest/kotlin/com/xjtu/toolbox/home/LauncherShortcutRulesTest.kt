package com.xjtu.toolbox.home

import kotlin.test.Test
import kotlin.test.assertEquals

class LauncherShortcutRulesTest {
    private val all = setOf("payment_code", "agent", "schedule", "campus_card", "library")

    @Test
    fun onlyAllowedChoicesShowWithoutDuplicates() {
        assertEquals(listOf("payment_code", "agent", "schedule", "campus_card"), LauncherShortcutRules.visible(null, all))
        assertEquals(listOf("library", "schedule"), LauncherShortcutRules.visible(listOf("library", "gone", "library", "schedule"), all))
        assertEquals(listOf("payment_code"), LauncherShortcutRules.visible(null, all, limit = 1))
    }

    @Test
    fun hiddenAgentKeepsItsPlace() {
        val saved = listOf("payment_code", "agent", "schedule")
        assertEquals(listOf("library", "agent", "schedule"), LauncherShortcutRules.toSave(listOf("library", "schedule"), saved, agentEnabled = false))
        assertEquals(listOf("library"), LauncherShortcutRules.toSave(listOf("library"), saved, agentEnabled = true))
        assertEquals(listOf("library"), LauncherShortcutRules.toSave(listOf("library"), listOf("schedule"), agentEnabled = false))
    }
}
