package com.xjtu.toolbox.agent

import com.xjtu.toolbox.FakeCampusProxy
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.yellowpage.YellowPageSource
import com.xjtu.toolbox.zyxf.ZyxfSaver
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** 用户画像每段对话都发给模型服务商：只带称呼，不带真实姓名。 */
class AgentProfileNameTest {
    init { FakeCampusProxy.installFakeUpstreams() }

    private val demo = DemoScheduleHost()

    private val tools = AgentToolRegistry(
        env = object : AgentToolEnv {
            override val sessionManager = null
            override val activeUsername = demo.student.studentId
            override val accountType = AccountType.UNDERGRADUATE
            override val cache = demo.cache(demo.login.accountId)
            override val customCourses = demo.customCourses
            override val cardStore = null
            override val emptyRoomStore = null
            override fun yellowPage(): YellowPageSource = error("unused")
            override fun nickname() = "张建国"
            override fun cardInfo() = demo.student.cardInfo
            override suspend fun ywtbIdentity(site: SiteSession): Pair<String, String>? = null
            override fun profileLines(collegeKnown: Boolean) = emptyList<String>()
            override fun profileOrgs() = null to null
            override val docBackend: AgentDocBackend get() = error("unused")
            override val zyxfSaver = object : ZyxfSaver {
                override fun save(fileName: String, mimeType: String, write: (OutputStream) -> Long): String? = null
            }
            override fun saveDownload(name: String, bytes: ByteArray): String? = null
        },
        host = AgentHost.None,
    )

    @Test
    fun theRealNameStaysOnTheDevice() = runTest {
        val context = tools.userContext(allowNetwork = false)
        assertTrue("- 称呼：建国" in context, context)
        assertFalse("张建国" in context, context)
    }
}
