package com.xjtu.toolbox.agent

import com.xjtu.toolbox.profile.StudentInfoDoc
import com.xjtu.toolbox.profile.StudentInfoField
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedStudentInfoAgentToolsTest {
    private val phone = "13800001234"
    private val doc = StudentInfoDoc(
        listOfNotNull(
            StudentInfoField.of("姓名", "XM", "Alice"),
            StudentInfoField.of("导师姓名", "DSZGH", "Bob"),
            StudentInfoField.of("院系", "DWDM", "CS School"),
            StudentInfoField.of("手机号", "SJH", phone),
            StudentInfoField.of("身份证件号", "SFZJH", "610100200001011234"),
        ),
    )

    private suspend fun ask(vararg fields: String, confirm: suspend (List<String>) -> Boolean = { error("unexpected prompt") }) =
        SharedStudentInfoAgentTools({ doc }, confirm)
            .execute(SharedStudentInfoAgentTools.TOOL, fields.joinToString(",", """{"fields":[""", "]}") { "\"$it\"" })

    @Test
    fun publicFieldsReturnWithoutConfirmationAndPreferExactMatch() = runTest {
        assertEquals("姓名：Alice\n学院：CS School", ask("姓名", "学院"))
        assertEquals("导师姓名：Bob", ask("导师"))
        assertEquals("学院：CS School", ask("院系"))
    }

    @Test
    fun personalFieldRequiresPerRequestConfirmationAndDeclineDoesNotLeak() = runTest {
        var prompted = emptyList<String>()
        val declined = ask("手机") { prompted = it; false }
        assertEquals(listOf("手机号"), prompted)
        assertContains(declined, "user_declined: true")
        assertFalse(phone in declined)

        assertContains(ask("手机号") { true }, phone)
        assertFalse(phone in StudentInfoMasking.mask("phone=$phone"))
    }

    @Test
    fun uncollectedFieldsAreReportedMissingInsteadOfAnsweredWithTheStudentsOwnData() = runTest {
        val out = ask("身份证件号", "父亲姓名", "紧急联系人手机号")
        assertTrue(out.startsWith("missing: 身份证件号、父亲姓名、紧急联系人手机号"), out)
        for (secret in listOf("610100200001011234", "Alice", phone)) assertFalse(secret in out)
    }

    @Test
    fun handlesInvalidArgsAndUnavailableDoc() = runTest {
        val unavailable = SharedStudentInfoAgentTools(fetch = { null }, confirm = { true })
        assertContains(unavailable.execute("other_tool", """{"fields":["学院"]}"""), "not_found")
        assertContains(unavailable.execute(SharedStudentInfoAgentTools.TOOL, """{"fields":[]}"""), "missing")
        assertContains(unavailable.execute(SharedStudentInfoAgentTools.TOOL, """{"fields":["学院"]}"""), "profile_unavailable")
        assertEquals("ss_profile", unavailable.rateLimitKeyOf(SharedStudentInfoAgentTools.TOOL))
        assertEquals(null, unavailable.rateLimitKeyOf("other_tool"))
    }
}
