package com.xjtu.toolbox.hello

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.profile.PERSONAL_STORE

/**
 * 入学年份和学制年数。几年都不变，和称呼、常用校区存在一起，不随档案缓存清空。
 *
 * 取到个人档案的地方 [keep]，要用的地方一律从 [held] 拿，不要各自再从档案里抠。
 */
data class StudentEnrollment(val year: Int, val schoolingYears: Int) {
    companion object {
        private const val KEY = "enrollment"

        private fun store(accountId: String?) = keyValueStore(PERSONAL_STORE + AccountContext.suffixFor(accountId))

        private fun valid(year: Int, schoolingYears: Int): StudentEnrollment? =
            if (year in 1990..2100 && schoolingYears in 1..10) StudentEnrollment(year, schoolingYears) else null

        fun held(accountId: String?): StudentEnrollment? {
            if (accountId.isNullOrEmpty()) return null
            val saved = store(accountId).getString(KEY)?.split('|')?.mapNotNull { it.toIntOrNull() } ?: return null
            return if (saved.size == 2) valid(saved[0], saved[1]) else null
        }

        /** 档案里没填全的不存，也不抹掉已有的。 */
        fun keep(accountId: String?, profile: HelloProfile) {
            if (accountId.isNullOrEmpty()) return
            val fresh = valid(profile.grade, profile.schoolingLen) ?: return
            if (fresh != held(accountId)) store(accountId).putString(KEY, "${fresh.year}|${fresh.schoolingYears}")
        }
    }
}
