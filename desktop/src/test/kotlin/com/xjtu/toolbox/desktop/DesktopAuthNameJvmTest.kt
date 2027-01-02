package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.library.LibraryFakeUpstream
import com.xjtu.toolbox.ywtb.YwtbFakeUpstream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopAuthNameJvmTest {
    @Test
    fun `登录后取到姓名并记到账号上，重新打开直接有`() = withDesktopFakeCampus("name") {
        // 假上游没有学工档案，取不到就该改问一网通办
        val auth = newDesktopAuth()
        assertTrue(loginDesktop(auth), "用假上游的账号密码应当登得上：${auth.loginState}")
        assertEquals(YwtbFakeUpstream.PROFILE_NAME, auth.fullName)
        assertEquals(YwtbFakeUpstream.PROFILE_NAME, AccountStore().get(LibraryFakeUpstream.USERNAME)?.nickname)

        val reopened = newDesktopAuth().apply { restore() }
        assertEquals(YwtbFakeUpstream.PROFILE_NAME, reopened.fullName)
        kotlinx.coroutines.runBlocking { reopened.awaitPrewarm() }
    }
}
