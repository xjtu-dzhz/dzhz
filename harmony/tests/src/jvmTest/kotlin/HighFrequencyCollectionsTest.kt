package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxData
import com.xjtu.toolbox.inbox.InboxRules
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.SelfTodoStore
import com.xjtu.toolbox.lms.LmsDueStore
import com.xjtu.toolbox.lms.LmsDue
import kotlin.test.*

class HighFrequencyCollectionsTest {
    @Test fun legacyStoresKeepAccountsAndUndoStateSeparate() {
        val a = "rowsContractA"
        val b = "rowsContractB"
        try {
            InboxStore.clearAccount(a)
            InboxStore.markRead(listOf("old"), a)
            InboxStore.setImportance("old", 3, a)
            assertEquals(3, InboxRules.importanceOf(InboxStore.load(a), "old"))
            assertEquals(InboxData(), InboxStore.load(b))
            val todo = assertNotNull(SelfTodoStore.create("synthetic", account = a))
            val id = com.xjtu.toolbox.inbox.SelfTodoRules.inboxId(todo.id)
            InboxStore.setImportance(id, 5, a)
            val importance = SelfTodoStore.delete(todo.id, a)
            assertEquals(5, importance)
            SelfTodoStore.restore(todo, importance, a)
            assertEquals(listOf(todo), SelfTodoStore.all(a))
            assertEquals(id, InboxStore.load(a).todos.getValue(InboxCategories.SELF).single().id)
            assertTrue(SelfTodoStore.all(b).isEmpty())
            val due = LmsDue(courseId = 1, activityId = 2, fetchedAt = 3)
            assertEquals(listOf(due, due.copy(exam = true)), LmsDueStore.save(listOf(due, due.copy(exam = true)), a))
            assertTrue(LmsDueStore.load(b).isEmpty())
        } finally {
            SelfTodoStore.all(a).forEach { SelfTodoStore.delete(it.id, a) }
            InboxStore.clearAccount(a)
            LmsDueStore.clear(a)
        }
    }
}
