package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.hello.HelloProfile
import com.xjtu.toolbox.ywtb.UserInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginUserProfileTest {
    @Test
    fun `hello profile wins and ywtb fills its missing fields`() {
        val hello = HelloProfile(
            name = "档案姓名",
            sno = "2026123456",
            grade = 2026,
            campusName = "兴庆校区",
            academyName = "彭康书院",
            departmentName = "计算机学院",
            professionName = "计算机科学与技术",
            className = "计试61",
        )
        val ywtb = UserInfo("一网通办姓名", "uid", "本科生", "电信学部")

        val profile = pluginUserProfile(hello, ywtb)

        assertEquals("档案姓名", profile.name)
        assertEquals("2026123456", profile.studentId)
        assertEquals("本科生", profile.identityType)
        assertEquals("电信学部", profile.organization)
        assertEquals("计算机学院", profile.department)
    }

    @Test
    fun `ywtb is a safe fallback when hello cache is absent`() {
        val profile = pluginUserProfile(null, UserInfo("张三", "private-uid", "研究生", "软件学院"))

        assertEquals("张三", profile.name)
        assertEquals("", profile.studentId)
        assertEquals("研究生", profile.identityType)
        assertEquals("软件学院", profile.organization)
    }

    @Test
    fun `json exposes only the documented public fields`() {
        val json = Json.parseToJsonElement(
            pluginUserProfileJson(
                HelloProfile(
                    name = "张三", sno = "2026123456", birthdate = "2008-01-01",
                    cardId = "secret-card", pictureUrl = "https://secret/avatar",
                    classTeacherPhone = "10000", counselorPhone = "10086",
                ),
                UserInfo("张三", "secret-uid", "本科生", "计算机学院"),
            ),
        ).jsonObject
        val profile = json.getValue("profile").jsonObject

        assertTrue(json.getValue("ok").jsonPrimitive.content.toBoolean())
        assertEquals(
            setOf(
                "name", "studentId", "identityType", "organization", "grade", "campus",
                "academy", "department", "major", "className",
            ),
            profile.keys,
        )
        val encoded = json.toString()
        for (secret in listOf("2008-01-01", "secret-card", "secret-uid", "secret/avatar", "10000", "10086")) {
            assertFalse(encoded.contains(secret))
        }
    }

    @Test
    fun `empty caches return a stable unavailable error`() {
        assertEquals(
            "profile_unavailable",
            Json.parseToJsonElement(pluginUserProfileJson(null, null))
                .jsonObject.getValue("error").jsonPrimitive.content,
        )
    }

    @Test
    fun `account must stay unchanged throughout the read`() {
        assertTrue(isStablePluginAccount("a", "a", "a", "a"))
        assertFalse(isStablePluginAccount("a", "b", "a", "a"))
        assertFalse(isStablePluginAccount("a", "a", "b", "b"))
        assertFalse(isStablePluginAccount("a", "a", "a", "b"))
    }

    @Test
    fun `install notices describe the actual isolation model`() {
        val dex = pluginInstallSecurityNotice(isWeb = false)
        val web = pluginInstallSecurityNotice(isWeb = true)

        assertTrue(dex.contains("同权限"))
        assertTrue(dex.contains("无法构成安全隔离"))
        assertFalse(web.contains("同权限"))
        assertTrue(web.contains("内置浏览器"))
    }
}
