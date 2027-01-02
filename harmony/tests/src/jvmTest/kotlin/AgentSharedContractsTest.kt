package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.auth.casSha256
import com.xjtu.toolbox.inbox.SelfTodoStore
import com.xjtu.toolbox.platform.CollectionRows
import com.xjtu.toolbox.platform.keyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentSharedContractsTest {
    @Test fun hashedAgentMemoryStorePersistsAcrossRestartsWithoutRowRouting() {
        val account = "20260001"
        val name = "agent_memory_" + casSha256(account.encodeToByteArray()).toHexString()
        assertFalse(isPhoneSessionStore(name))
        assertNull(CollectionRows.layout(name))
        assertTrue(isPhoneSessionStore("agent_memory_session_0"))

        val store = keyValueStore(name)
        try {
            store.putString("k", "v")
            assertEquals("v", keyValueStore(name).getString("k"))
            store.clear()
            assertNull(keyValueStore(name).getString("k"))
        } finally {
            store.clear()
        }
    }

    @Test fun selfTodoPartitionsKeepSyncedItemsSeparateFromLocalAndAgentTodos() {
        val id = System.nanoTime().toString()
        val a = "agent_todo_a_$id"
        val b = "agent_todo_b_$id"
        try {
            val added = assertNotNull(SelfTodoStore.create("交实验报告", source = "agent", account = a))
            val synced = assertNotNull(SelfTodoStore.create("滴答同步", source = "dida", account = a))
            assertTrue(SelfTodoStore.open(b).isEmpty())
            val localA = SelfTodoStore.open(a).filter { it.source == "local" || it.source == "agent" }
            assertEquals(listOf(added.id), localA.map { it.id })
            SelfTodoStore.complete(added.id, account = a)
            assertTrue(SelfTodoStore.open(a).none { it.id == added.id })
            assertTrue(SelfTodoStore.open(a).any { it.id == synced.id })
        } finally {
            keyValueStore("self_todos${com.xjtu.toolbox.platform.collectionSuffix(a)}").clear()
            keyValueStore("self_todos${com.xjtu.toolbox.platform.collectionSuffix(b)}").clear()
        }
    }

}
