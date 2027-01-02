package com.xjtu.toolbox.account

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.platform.usesCollectionRows
import com.xjtu.toolbox.util.AppSession
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountPreferencesCleanupTest {
    @Test fun lmsDueMatchesTheActiveCollectionAndCleansOldIosData() {
        val previous = usesCollectionRows
        try {
            for (rows in listOf(true, false)) {
                usesCollectionRows = rows
                val id = "student-1"
                val oldIos = "lms_due" + AccountContext.scheduleSuffix(id)
                val current = if (rows) oldIos else "lms_due_student_1"
                assertEquals(listOf(current), AccountPreferences.stores("lms_due", id))
                assertEquals(listOf(current, oldIos).distinct(), AccountPreferences.cleanupStores("lms_due", id, null))
                assertEquals(listOf("lms_duedefault"), AccountPreferences.stores("lms_due", ""))
            }
        } finally {
            usesCollectionRows = previous
        }
    }

    @Test fun inboxCleanupUsesOnlyTheCurrentStorageNamespace() {
        val previous = usesCollectionRows
        try {
            usesCollectionRows = true
            for (account in listOf("student-1", "student_1", "student1")) {
                val current = listOf("inbox" + AccountContext.scheduleSuffix(account))
                assertEquals(current, AccountPreferences.stores("inbox", account))
                assertEquals(current, AccountPreferences.cleanupStores("inbox", account, listOf("student-1", "student_1")))
                assertEquals(current, AccountPreferences.cleanupStores("inbox", account, emptyList()))
            }
            usesCollectionRows = false
            assertEquals(listOf("inbox_student_1"), AccountPreferences.stores("inbox", "student-1"))
        } finally {
            usesCollectionRows = previous
        }
    }

    @Test fun clearingAnAccountDropsItsCurrentSession() {
        val previous = keyValueStoreRootOverride
        keyValueStoreRootOverride = Files.createTempDirectory("account-session-").toFile()
        AccountContext.activeAccountId = "student-1"
        try {
            AppSession.start().record()
            AccountPreferences.clearSavedData("student-1")
            assertNull(AppSession.stop())
        } finally {
            AccountContext.activeAccountId = null
            keyValueStoreRootOverride = previous
        }
    }

    @Test fun clearsOnlyExactAccountKeysAndKeepsAmbiguousLegacyData() {
        val previous = keyValueStoreRootOverride
        keyValueStoreRootOverride = Files.createTempDirectory("account-cleanup-").toFile()
        try {
            val first = "student-1"
            val second = "student_1"
            val suffix = AccountContext.scheduleSuffix(first)
            val other = AccountContext.scheduleSuffix(second)
            val legacy = AccountContext.suffixFor(first)
            val friends = keyValueStore("friend_timetables")
            val stores = listOf("course_colors", "course_colors_seen", "weekly_report", "pidai_brief_runs")
            for (key in listOf(suffix, other, legacy)) {
                friends.putString("list$key", "[]")
                friends.putString("overlay$key", "friend")
                for (store in stores) keyValueStore(store + key).putString("value", "saved")
            }
            keyValueStore("weekly_report").putString("value", "global")
            AccountPreferences.clearSavedData(first, listOf(first, second))
            AccountPreferences.clearSharedKeys(first)
            assertNull(friends.getString("list$suffix"))
            assertNull(friends.getString("overlay$suffix"))
            for (store in stores) assertNull(keyValueStore(store + suffix).getString("value"))
            for (key in listOf(other, legacy)) {
                assertEquals("[]", friends.getString("list$key"))
                assertEquals("friend", friends.getString("overlay$key"))
                for (store in stores) assertEquals("saved", keyValueStore(store + key).getString("value"))
            }
            AccountPreferences.clearSavedData(second, emptyList())
            assertTrue(friends.keys().isEmpty())
            assertEquals("global", keyValueStore("weekly_report").getString("value"))
        } finally {
            keyValueStoreRootOverride = previous
        }
    }

    @Test fun renamedFriendsAndColorsAreAdoptedOnlyByTheirOnlyOwner() {
        val previous = keyValueStoreRootOverride
        keyValueStoreRootOverride = Files.createTempDirectory("account-adopt-").toFile()
        try {
            val id = "li.ming-1"
            val legacy = AccountContext.suffixFor(id)
            val suffix = AccountContext.scheduleSuffix(id)
            val friends = keyValueStore("friend_timetables")
            fun saveOld() {
                friends.putString("list$legacy", "[old]")
                keyValueStore("course_colors$legacy").putInt("高等数学", 0x112233)
                keyValueStore("course_colors_seen$legacy").putString("names", "高等数学")
            }
            saveOld()
            AccountPreferences.adoptRenamed(listOf(id, "li_ming_1"))
            assertNull(friends.getString("list$suffix"), "两个账号共用旧名时分不清是谁的")
            assertEquals("[old]", friends.getString("list$legacy"))

            AccountPreferences.adoptRenamed(listOf(id, "student1"))
            assertEquals("[old]", friends.getString("list$suffix"))
            assertEquals(0x112233, keyValueStore("course_colors$suffix").getInt("高等数学", 0))
            assertEquals("高等数学", keyValueStore("course_colors_seen$suffix").getString("names"))

            // 用户删掉颜色后再次启动，不能把旧颜色带回来
            keyValueStore("course_colors$suffix").remove("高等数学")
            friends.putString("list$suffix", "[new]")
            AccountPreferences.adoptRenamed(listOf(id))
            assertEquals(emptySet(), keyValueStore("course_colors$suffix").keys())

            saveOld()
            AccountPreferences.adoptRenamed(listOf(id))
            assertEquals("[new]", friends.getString("list$suffix"), "新数据不能被旧的盖掉")
            assertEquals("[old]", friends.getString("list$legacy"), "没搬的旧好友不能删")
        } finally {
            keyValueStoreRootOverride = previous
        }
    }
}
