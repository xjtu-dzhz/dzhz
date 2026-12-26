package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 桌面那份自建日程：读不全时不能拿空表把原文盖掉。 */
class KeyValueCustomCourseStoreTest {

    private class MapPrefs : KeyValueStore {
        val map = HashMap<String, Any>()
        override fun getString(key: String) = map[key] as? String
        override fun putString(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
        override fun getBoolean(key: String, default: Boolean) = map[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun getInt(key: String, default: Int) = map[key] as? Int ?: default
        override fun putInt(key: String, value: Int) { map[key] = value }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String) = map[key] as? Set<String>
        override fun putStringSet(key: String, value: Set<String>) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String) = key in map
        override fun clear() = map.clear()
    }

    private fun course(name: String) = CustomCourse(
        accountId = "a", courseName = name, weekBits = "01", dayOfWeek = 1, startSection = 1, endSection = 2, termCode = "t",
    )

    @Test
    fun badRowIsSkippedOthersSurviveAndOriginalIsKept() = runTest {
        val prefs = MapPrefs()
        val store = KeyValueCustomCourseStore(prefs)
        store.insert(course("高数（假）"))
        val good = prefs.getString(KeyValueCustomCourseStore.KEY)!!
        val broken = good.removeSuffix("]") + ",{\"courseName\":42}]"
        prefs.putString(KeyValueCustomCourseStore.KEY, broken)

        assertEquals(listOf("高数（假）"), store.getByTerm("a", "t").map { it.courseName })
        store.insert(course("线代（假）"))

        assertEquals(listOf("高数（假）", "线代（假）"), store.getByTerm("a", "t").map { it.courseName })
        assertEquals(broken, prefs.getString(KeyValueCustomCourseStore.BROKEN_KEY), "读不全的原文要留一份")
    }

    @Test
    fun deletingAnAccountAlsoCleansTheKeptOriginal() = runTest {
        val prefs = MapPrefs()
        val store = KeyValueCustomCourseStore(prefs)
        store.insert(course("高数（假）"))
        store.insert(course("别人的（假）").copy(accountId = "b"))
        prefs.putString(KeyValueCustomCourseStore.KEY, prefs.getString(KeyValueCustomCourseStore.KEY)!!.removeSuffix("]") + ",{\"courseName\":42}]")

        store.deleteByAccount("a")

        val kept = prefs.getString(KeyValueCustomCourseStore.BROKEN_KEY)!!
        assertEquals(false, "高数（假）" in kept)
        assertEquals(true, "别人的（假）" in kept && "42" in kept, "别的账号的和认不出的要留着")
    }

    @Test
    fun wholeFileUnreadableIsBackedUpBeforeFirstWrite() = runTest {
        val prefs = MapPrefs()
        val store = KeyValueCustomCourseStore(prefs)
        prefs.putString(KeyValueCustomCourseStore.KEY, "{not json")

        store.insert(course("物理（假）"))

        assertEquals("{not json", prefs.getString(KeyValueCustomCourseStore.BROKEN_KEY))
        assertEquals(listOf("物理（假）"), store.getByTerm("a", "t").map { it.courseName })
    }

    @Test
    fun claimOnlyConfirmedUnassignedRowsAndKeepOtherFields() = runTest {
        val prefs = MapPrefs()
        val store = KeyValueCustomCourseStore(prefs)
        val id = store.insert(course("旧日程").copy(accountId = ""))
        store.insert(course("他人日程").copy(accountId = "other"))
        val key = KeyValueCustomCourseStore.KEY
        prefs.putString(key, prefs.getString(key)!!.replaceFirst("{", """{"future":42,"""))
        val expected = store.snapshotForAppend("")
        assertTrue(store.getByTerm("current", "t").isEmpty())
        val raw = prefs.getString(key)
        assertFailsWith<IllegalStateException> { store.claimUnassigned("current", expected) { false } }
        assertEquals(raw, prefs.getString(key))
        store.claimUnassigned("current", expected) { true }
        assertEquals(id, store.getByTerm("current", "t").single().id)
        assertEquals("他人日程", store.getByTerm("other", "t").single().courseName)
        assertTrue(store.getAll("").isEmpty())
        assertTrue(""""future":42""" in prefs.getString(key)!!)
        assertFailsWith<IllegalStateException> { store.claimUnassigned("other", expected) { true } }
    }

    @Test
    fun doNotClaimNewlyArrivedRowsOrOverwriteMalformedData() = runTest {
        val prefs = MapPrefs()
        val store = KeyValueCustomCourseStore(prefs)
        store.insert(course("旧一").copy(accountId = ""))
        val expected = store.snapshotForAppend("")
        store.insert(course("旧二").copy(accountId = ""))
        assertFailsWith<IllegalStateException> { store.claimUnassigned("current", expected) { true } }
        assertEquals(2, store.getAll("").size)
        prefs.putString(KeyValueCustomCourseStore.KEY, "[{}]")
        assertFailsWith<IllegalArgumentException> { store.claimUnassigned("current", expected) { true } }
        assertEquals("[{}]", prefs.getString(KeyValueCustomCourseStore.KEY))
    }
}
