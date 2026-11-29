package com.xjtu.toolbox.archive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 存档路径解析与安全段校验单测（Issue #594）。 */
class ArchivePathsTest {

    @Test
    fun `合法的 store 与 file 路径正常解析`() {
        assertEquals("app_settings" to "", ArchivePaths.parseStorePath("global/stores/app_settings.json"))
        assertEquals("course_colors" to "_2210000001", ArchivePaths.parseStorePath("accounts/_2210000001/stores/course_colors.json"))
        assertEquals("agent_sessions/index.json" to "", ArchivePaths.parseFilePath("global/files/agent_sessions/index.json"))
        assertEquals(
            "schedule/2025-2026-1.json" to "_2210000001",
            ArchivePaths.parseFilePath("accounts/_2210000001/files/schedule/2025-2026-1.json"),
        )
    }

    @Test
    fun `parseFilePath 拒绝路径穿越、点段、反斜杠、绝对路径、空字节与非法 suffix`() {
        val maliciousPaths = listOf(
            "global/files/agent_sessions/../../evil.json",
            "global/files/../evil.json",
            "global/files/./evil.json",
            "global/files/agent_sessions/./index.json",
            "global/files/agent_sessions\\evil.json",
            "global/files/agent_sessions/..\\..\\evil.json",
            "/global/files/agent_sessions/index.json",
            "C:/global/files/agent_sessions/index.json",
            "global/files/agent_sessions/index.json\u0000.txt",
            "global/files//agent_sessions/index.json",
            "accounts/../files/agent_sessions/index.json",
            "accounts/./files/agent_sessions/index.json",
            "accounts/bad\\suffix/files/agent_sessions/index.json",
            "accounts/bad\u0000suffix/files/agent_sessions/index.json",
            "accounts/_123/files/agent_sessions/../../outside.txt",
        )
        maliciousPaths.forEach { path ->
            assertNull(ArchivePaths.parseFilePath(path), "应拒绝非法文件路径：$path")
        }
    }

    @Test
    fun `parseStorePath 拒绝路径穿越、点段、反斜杠、绝对路径、空字节与非法 suffix 和 store 名`() {
        val maliciousPaths = listOf(
            "global/stores/..json",
            "global/stores/...json",
            "global/stores/.json",
            "global/stores/../evil.json",
            "global/stores/./evil.json",
            "global/stores/a\\b.json",
            "/global/stores/app_settings.json",
            "global/stores/app_settings\u0000.json",
            "accounts/../stores/app_settings.json",
            "accounts/./stores/app_settings.json",
            "accounts/bad\\suffix/stores/app_settings.json",
            "accounts/bad\u0000suffix/stores/app_settings.json",
            "global/stores//app_settings.json",
        )
        maliciousPaths.forEach { path ->
            assertNull(ArchivePaths.parseStorePath(path), "应拒绝非法 store 路径：$path")
        }
    }

    @Test
    fun `isSafeRelativePath 拒绝绝对路径、Windows 盘符、空段、反斜杠与空字节`() {
        assertTrue(ArchivePaths.isSafeRelativePath("manifest.json"))
        assertTrue(ArchivePaths.isSafeRelativePath("global/files/agent_sessions/index.json"))

        listOf(
            "",
            "/",
            "/etc/passwd",
            "C:/Windows/System32",
            "c:foo.txt",
            "a//b.json",
            "a/b/",
            "../a.json",
            "a/../b.json",
            "./a.json",
            "a/./b.json",
            "a\\b.json",
            "a\u0000b.json",
        ).forEach { path ->
            assertFalse(ArchivePaths.isSafeRelativePath(path), "应判定为非法路径：$path")
        }
    }

    @Test
    fun `ArchiveCodec decodeStore 拒绝 JSON 内含非法 store 名或 suffix`() {
        assertFailsWith<IllegalStateException> {
            ArchiveCodec.decodeStore("""{"store":"../evil","suffix":"","keys":{}}""")
        }
        assertFailsWith<IllegalStateException> {
            ArchiveCodec.decodeStore("""{"store":"ok","suffix":"../evil","keys":{}}""")
        }
        assertFailsWith<IllegalStateException> {
            ArchiveCodec.decodeStore("""{"store":"a\\b","suffix":"","keys":{}}""")
        }
        assertFailsWith<IllegalStateException> {
            ArchiveCodec.decodeStore("""{"store":"ok","suffix":"bad\u0000","keys":{}}""")
        }
    }
}
