package com.xjtu.toolbox.profile

import com.xjtu.toolbox.agent.StudentInfoMasking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 收哪些栏目、遮挡形状、会话存档的遮挡登记（#721）。 */
class StudentInfoPrivacyTest {

    // ── 收哪些栏目 ──

    private fun names(vararg captions: String) =
        captions.mapNotNull { StudentInfoField.of(it, it, "值") }.map { it.caption to it.level }

    @Test
    fun `学籍信息公开，本人联系方式和住宿归个人级`() {
        assertEquals(
            listOf("学院", "班级", "年级", "学籍状态", "导师姓名").map { it to StudentFieldLevel.PUBLIC },
            names("院系", "专业班级", "现在年级", "学籍状态", "导师姓名"),
        )
        assertEquals(
            listOf("手机号", "联系电话", "电子信箱", "住宿地址").map { it to StudentFieldLevel.PERSONAL },
            names("手机号", "联系电话", "电子信箱", "住宿地址"),
        )
    }

    /** 学工表单里真实存在的栏目名，和收进来的那些只差几个字。 */
    @Test
    fun `其余栏目和认不出的都不收`() {
        assertEquals(
            emptyList<Any>(),
            names(
                "身份证件号", "性别", "出生日期", "民族", "政治面貌", "生源地(高考时户籍所在地)", "户口所在地", "入学前户口性质",
                "银行账户", "开户名", "健康状况", "病史", "高考总分", "QQ号", "微信号", "在校邮政编码",
                "家庭电话", "家庭地址", "紧急联系人电话", "姓名拼音", "入学前单位", "父亲姓名", "新加的栏目", "",
            ),
        )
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
    fun `带分隔符的号码也逐位遮挡`() {
        val masked = StudentInfoPrivacy.maskValue("138-1234-5678")
        // 格式保留、数字按位置打星：不能因为去掉了分隔符就 replace 不到而原样返回
        assertFalse(masked, masked.contains("1234"))
        assertFalse(masked, masked.contains("5678"))
        assertTrue(masked, masked.startsWith("138-"))
        assertTrue(masked, masked.endsWith("**78"))
        assertNotEquals("138-1234-5678", masked)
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

    @Test
    fun `长值也登记且长的先替换`() {
        val short = "西安"
        val long = "西安市雁塔区某某路 100 号"
        val shortMasked = StudentInfoPrivacy.maskValue(short)
        val longMasked = StudentInfoPrivacy.maskValue(long)
        StudentInfoMasking.record(short, shortMasked)
        StudentInfoMasking.record(long, longMasked)
        val saved = StudentInfoMasking.mask("家在 $long 附近")
        assertFalse(saved, saved.contains(long))
        assertFalse("短值替换不能把长值截断出残段", saved.contains("雁塔区"))
    }
}
