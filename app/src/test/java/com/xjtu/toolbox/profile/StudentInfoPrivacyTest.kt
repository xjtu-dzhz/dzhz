package com.xjtu.toolbox.profile

import com.xjtu.toolbox.agent.StudentInfoMasking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #721：字段分级从严、遮挡形状、会话存档的遮挡登记。 */
class StudentInfoPrivacyTest {

    // ── 分级 ──

    @Test
    fun `公开字段按例子分级`() {
        for (caption in listOf("学院", "专业", "班级", "年级", "书院", "校区", "辅导员", "班主任", "姓名", "学号")) {
            assertEquals(caption, StudentFieldLevel.PUBLIC, StudentInfoPrivacy.levelOf(caption))
        }
    }

    @Test
    fun `个人字段按例子分级`() {
        for (caption in listOf("手机号码", "电子邮箱", "宿舍号", "生源地", "紧急联系电话")) {
            assertEquals(caption, StudentFieldLevel.PERSONAL, StudentInfoPrivacy.levelOf(caption))
        }
    }

    @Test
    fun `敏感字段按例子分级`() {
        for (caption in listOf("身份证号", "家庭住址", "血型", "政治面貌", "民族", "宗教信仰", "籍贯", "出生日期")) {
            assertEquals(caption, StudentFieldLevel.SENSITIVE, StudentInfoPrivacy.levelOf(caption))
        }
    }

    @Test
    fun `认不出的字段一律按敏感`() {
        for (caption in listOf("未知的字段", "随机栏目XYZ", "新加的信息")) {
            assertEquals(caption, StudentFieldLevel.SENSITIVE, StudentInfoPrivacy.levelOf(caption))
        }
        assertEquals(StudentFieldLevel.SENSITIVE, StudentInfoPrivacy.levelOf(""))
    }

    @Test
    fun `家庭成员和教育经历整栏从严`() {
        assertEquals(StudentFieldLevel.SENSITIVE, StudentInfoPrivacy.levelOf("姓名", StudentInfoPartScope.RESTRICTED))
        assertEquals(StudentFieldLevel.SENSITIVE, StudentInfoPrivacy.levelOf("联系电话", StudentInfoPartScope.RESTRICTED))
    }

    // ── 遮挡 ──

    @Test
    fun `手机号保前3后2`() {
        val masked = StudentInfoPrivacy.maskValue("13812345678")
        assertTrue(masked, masked.startsWith("138") && masked.endsWith("78"))
        assertFalse(masked.contains("1234"))
        assertNotEquals("13812345678", masked)
    }

    @Test
    fun `邮箱保前两位和域名`() {
        val masked = StudentInfoPrivacy.maskValue("zhangsan@stu.xjtu.edu.cn")
        assertTrue(masked, masked.startsWith("zh") && masked.endsWith("@stu.xjtu.edu.cn"))
        assertFalse(masked.contains("zhangsan@"))
    }

    @Test
    fun `其他值只留前两位`() {
        val masked = StudentInfoPrivacy.maskValue("陕西省西安市雁塔区某街道")
        assertTrue(masked, masked.startsWith("陕西"))
        assertFalse(masked.contains("西安"))
        assertEquals("**", StudentInfoPrivacy.maskValue("王五"))
    }

    // ── 会话存档遮挡 ──

    @Test
    fun `登记后明文在存档文本里被换掉`() {
        val raw = "13812345678"
        val masked = StudentInfoPrivacy.maskValue(raw)
        StudentInfoMasking.record(raw, masked)
        val text = """{"role":"assistant","content":"你的手机号是 13812345678，已填入表单。"}"""
        val saved = StudentInfoMasking.mask(text)
        assertFalse(saved.contains(raw))
        assertTrue(saved.contains(masked))
    }

    @Test
    fun `没登记的文本原样返回`() {
        val text = "普通文本不改动"
        assertEquals(text, StudentInfoMasking.mask(text))
    }
}
