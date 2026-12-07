package com.xjtu.toolbox.agent

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.demo.DemoBusSource
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.yellowpage.YellowPageSource
import com.xjtu.toolbox.zyxf.ZyxfSaver
import java.io.OutputStream

val demoAgentSuffix: String get() = AccountContext.suffixFor(DEMO_ACCOUNT_ID)

fun demoAgentMemory(store: (String) -> KeyValueStore = { keyValueStore(it) }): AgentMemory =
    AgentMemory(storeOf = { store(AgentMemory.STORE + demoAgentSuffix) }, legacyStoreOf = null)

fun demoAgentTools(demo: DemoScheduleHost, memory: AgentMemory, documents: AgentDocBackend, yellowPage: () -> YellowPageSource): AgentTools =
    CompositeAgentTools(
        primary = AgentToolRegistry(
            env = object : AgentToolEnv {
                override val sessionManager = null
                override val activeUsername = demo.student.studentId
                override val accountType = AccountType.UNDERGRADUATE
                override val cache = demo.cache(demo.login.accountId)
                override val customCourses = demo.customCourses
                override val cardStore = null
                override val emptyRoomStore = null
                override fun yellowPage() = yellowPage.invoke()
                override fun nickname() = demo.student.name
                override fun cardInfo() = demo.student.cardInfo
                override suspend fun ywtbIdentity(site: SiteSession): Pair<String, String>? = null
                override fun profileLines(collegeKnown: Boolean) = demo.student.profileLines()
                override fun profileOrgs() = demo.student.department to demo.student.academy
                override val docBackend = documents
                override val zyxfSaver = object : ZyxfSaver {
                    override fun save(fileName: String, mimeType: String, write: (OutputStream) -> Long): String? = null
                }
                override fun saveDownload(name: String, bytes: ByteArray): String? = null
            },
            memory = memory,
            host = AgentHost.None,
            demo = demo,
        ),
        extras = listOf(com.xjtu.toolbox.bus.BusAgentTools(DemoBusSource), com.xjtu.toolbox.degree.DegreeAgentTools(demo.degree)),
    )
