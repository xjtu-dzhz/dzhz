package com.xjtu.toolbox.attendance

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FaceCheckInPolicyTest {
    @Test
    fun onlyTheStudentPageMayRequestTheCamera() {
        val home = "https://bk-kq.xjtu.edu.cn/studenth5/student/home"
        assertTrue(FaceCheckInPolicy.isNavigationAllowed(home))
        assertTrue(FaceCheckInPolicy.isStudentPage(home))
        val explicit = home.replace(".cn/", ".cn:443/")
        assertTrue(FaceCheckInPolicy.isStudentPage(explicit))
        assertTrue(FaceCheckInPolicy.isNavigationAllowed(explicit))
        assertFalse(FaceCheckInPolicy.isStudentPage("https://user@bk-kq.xjtu.edu.cn:443/studenth5/student/home"))
        assertFalse(FaceCheckInPolicy.isStudentPage("https://bk-kq.xjtu.edu.cn:443/student-h5"))
        assertTrue(FaceCheckInPolicy.isNavigationAllowed("https://login.xjtu.edu.cn:443/cas/login"))
        for (url in listOf("https://bk-kq.xjtu.edu.cn/student-h5?ticket=test", "https://login.xjtu.edu.cn/cas/login?service=abc", "https://bk-kq.xjtu.edu.cn/sa/auth/cas/login")) {
            assertTrue(FaceCheckInPolicy.isNavigationAllowed(url))
            assertFalse(FaceCheckInPolicy.isStudentPage(url))
        }
        for (url in listOf(null, home.replace("https:", "http:"), home.replace(".cn/", ".cn@evil.example/"),
            home.replace(".cn/", ".cn.evil.example/"), home.replace(".cn/", ".cn:444/"), "$home/../a", "$home/%2e%2e/a")) {
            assertFalse(FaceCheckInPolicy.isNavigationAllowed(url))
            assertFalse(FaceCheckInPolicy.isStudentPage(url))
        }
    }
}
