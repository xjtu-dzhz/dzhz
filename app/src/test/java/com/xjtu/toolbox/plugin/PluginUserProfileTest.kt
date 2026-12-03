package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.hello.HelloProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginUserProfileTest {
    @Test
    fun `hello profile wins and committed account fills stable identity fields`() {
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

        val profile = pluginUserProfile(hello, "落库姓名", "本科生")

        assertEquals("档案姓名", profile.name)
        assertEquals("2026123456", profile.studentId)
        assertEquals("本科生", profile.identityType)
        assertEquals("计算机学院", profile.organization)
        assertEquals("计算机学院", profile.department)
    }

    @Test
    fun `committed account is a safe fallback when hello cache is absent`() {
        val profile = pluginUserProfile(null, "张三", "研究生")

        assertEquals("张三", profile.name)
        assertEquals("", profile.studentId)
        assertEquals("研究生", profile.identityType)
        assertEquals("", profile.organization)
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
                "张三",
                "本科生",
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
        for (secret in listOf("2008-01-01", "secret-card", "secret/avatar", "10000", "10086")) {
            assertFalse(encoded.contains(secret))
        }
    }

    @Test
    fun `empty caches return a stable unavailable error`() {
        assertEquals(
            "profile_unavailable",
            Json.parseToJsonElement(pluginUserProfileJson(null, null, ""))
                .jsonObject.getValue("error").jsonPrimitive.content,
        )
    }

    @Test
    fun `account and activation epoch must stay unchanged throughout the read`() {
        assertTrue(isStablePluginAccount("a", "a", 1, "a", "a", 1))
        assertFalse(isStablePluginAccount("a", "b", 1, "a", "a", 1))
        assertFalse(isStablePluginAccount("a", "a", 1, "b", "b", 2))
        assertFalse(isStablePluginAccount("a", "a", 1, "a", "b", 1))
        // A → B → A：账号 ID 回来了，但切换代数已经变化，仍必须拒绝。
        assertFalse(isStablePluginAccount("a", "a", 1, "a", "a", 3))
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
