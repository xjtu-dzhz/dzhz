package com.xjtu.toolbox.ios

import com.xjtu.toolbox.agent.agentUserProfile
import com.xjtu.toolbox.profile.UsualCampus
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.profile.CallNames
import com.xjtu.toolbox.agent.AgentAppSettings
import com.xjtu.toolbox.agent.AgentCapability
import com.xjtu.toolbox.agent.AgentDocumentCache
import com.xjtu.toolbox.agent.AgentMemory
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.agent.LmsRef
import com.xjtu.toolbox.agent.DEMO_AGENT_TOOLS
import com.xjtu.toolbox.agent.CampusAgentTools
import com.xjtu.toolbox.agent.AgentFiles
import com.xjtu.toolbox.agent.AgentEventTarget
import com.xjtu.toolbox.agent.LmsAgentQueries
import com.xjtu.toolbox.agent.LmsAttachmentHit
import com.xjtu.toolbox.agent.demoAgentQueries
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.campus.IosAgentCampus
import com.xjtu.toolbox.campus.IosCampusSession
import com.xjtu.toolbox.campus.IosPublicHttp
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.isAvailableInDemo
import com.xjtu.toolbox.ios.l10n.IosStrings
import com.xjtu.toolbox.lms.LmsDueStore
import com.xjtu.toolbox.lms.LmsUpload
import com.xjtu.toolbox.media.DownloadedFile
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.util.todayOnCampus
import com.xjtu.toolbox.zyxf.ZyxfTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

internal val IOS_AGENT_CAPABILITIES = setOf(
    AgentCapability.IMAGE_INPUT,
    AgentCapability.VOICE_INPUT,
    AgentCapability.APP_SETTINGS,
    AgentCapability.SCHEDULE_EVENT_WRITE,
    AgentCapability.FILE_SAVE,
    AgentCapability.SS_ACTIVITY,
    AgentCapability.OPEN_PAGE,
    AgentCapability.PAGE_CONTEXT,
)

/** 演示账号只看内置数据，不写本机日程、不下载、不改设置。 */
internal val IOS_DEMO_AGENT_CAPABILITIES =
    setOf(AgentCapability.IMAGE_INPUT, AgentCapability.VOICE_INPUT, AgentCapability.OPEN_PAGE)

/** 演示账号的工具：查询之外只有偏好和打开页面。 */
internal class IosDemoAgentTools(
    private val demo: DemoScheduleHost,
    memory: AgentMemory,
    interactive: Boolean,
) : CampusAgentTools(memory, interactive, Dispatchers.IO) {
    override val queries = demoAgentQueries(demo)
    override val honored get() = IOS_DEMO_AGENT_CAPABILITIES
    override val offered get() = DEMO_AGENT_TOOLS
    override val roomLocation get() = false
    override val switchLibraryCampus get() = false

    override fun canOpen(route: AppRoute) = route.id in IOS_OPENABLE_ROUTE_IDS && route.isAvailableInDemo()

    override suspend fun userContext(allowNetwork: Boolean): String =
        demo.student.profileLines(CallNames.of(DEMO_ACCOUNT_ID, demo.student.name)).joinToString("\n")
}

/** 真实账号的工具层。每次取用新建一份，跟着当前这份会话走。 */
internal class IosAgentTools(
    private val workspace: IosWorkspace,
    private val session: IosCampusSession,
    private val campus: IosAgentCampus,
    memory: AgentMemory,
    private val settings: AgentAppSettings,
    interactive: Boolean,
) : CampusAgentTools(memory, interactive, Dispatchers.IO) {
    private val schedule = IosAgentSchedule(workspace, session, campus)
    override val queries = iosAgentQueries(workspace, session, campus, schedule, memory)
    private val lmsQueries = LmsAgentQueries(campus.lms, workspace.cache, { LmsDueStore.load(session.accountId) })

    override val appSettings: AgentAppSettings? get() = settings.takeIf { interactive }
    override val honored get() = IOS_AGENT_CAPABILITIES
    override val roomLocation get() = false
    override val switchLibraryCampus get() = false
    override val events = AgentEventTarget(
        session.accountId, workspace.cache, workspace.customCourses, { schedule.load(null) }, IosSignals::scheduleChanged,
    )

    override fun isCurrent(): Boolean = workspace.isCurrent()
    override fun canOpen(route: AppRoute) = route.id in IOS_OPENABLE_ROUTE_IDS

    override suspend fun changeActivity(action: String, id: String?, confirmed: Boolean): String =
        campus.loginProblem(LoginType.SS) ?: campus.changeActivity(action, id, confirmed) { show(it) }

    /** 首条系统提示里的用户画像：只用本机已有的资料，不为它联网。 */
    override suspend fun userContext(allowNetwork: Boolean): String {
        val id = session.accountId
        return agentUserProfile(
            callName = CallNames.forAgent(id, workspace.fullName),
            campus = UsualCampus.of(id).campus,
            accountType = session.accountType,
            studentId = id,
            term = ScheduleCache.readCurrentTerm(workspace.cache),
            profile = session.cachedProfile(),
            college = null,
            thisYear = todayOnCampus().year,
        )
    }

    // ── 文件 ──

    override val files: AgentFiles = object : AgentFiles {
        override val backend get() = IosAgentDocs

        override suspend fun material(fileId: Int) = downloadMaterial(fileId)

        override suspend fun findAttachment(ref: LmsRef, file: String?): LmsAttachmentHit =
            campus.loginProblem(LoginType.LMS)?.let { LmsAttachmentHit(reply = it) } ?: lmsQueries.findAttachment(ref, file)

        override suspend fun attachment(upload: LmsUpload): ByteArray {
            require(upload.size <= MAX_FILE_BYTES) { IosStrings.current.agentFileExceedsLmsLimit }
            return requireNotNull(campus.lms.uploadBytes(upload)) { IosStrings.current.agentAttachmentNoUrl }
        }

        override suspend fun saveMaterial(fileId: Int) = saveIosMaterial(workspace, fileId).name

        override suspend fun saveAttachment(upload: LmsUpload, bytes: ByteArray) =
            IosFiles(workspace).save(upload.name, upload.type.ifBlank { "application/octet-stream" }, bytes, DownloadedFile.CATEGORY_LMS).name
    }

    private suspend fun downloadMaterial(id: Int): AgentDocumentCache.Document {
        val chunks = mutableListOf<ByteArray>()
        var total = 0L
        val meta = ZyxfTransfer(IosPublicHttp.client).download(id) { chunk ->
            total += chunk.size
            require(total <= MAX_FILE_BYTES) { IosStrings.current.agentFileExceedsZyxfLimit }
            chunks += chunk.copyOf()
        }
        val bytes = ByteArray(total.toInt())
        var offset = 0
        chunks.forEach {
            it.copyInto(bytes, offset)
            offset += it.size
        }
        return AgentDocumentCache.Document(meta.name, bytes)
    }

    private companion object {
        const val MAX_FILE_BYTES = 24L * 1024 * 1024
    }
}

/** 学辅资料下载到「下载管理」，边下边写。 */
internal suspend fun saveIosMaterial(workspace: IosWorkspace, fileId: Int): DownloadedFile {
    val files = IosFiles(workspace)
    val stored = files.receive(IosFiles.folderOf(DownloadedFile.CATEGORY_ZYXF)) { write ->
        ZyxfTransfer(IosPublicHttp.client).download(fileId, write).let { IosReceived(it.name, it.mime, it.size) }
    }
    return files.register(stored, DownloadedFile.CATEGORY_ZYXF, zyxfFileId = fileId)
}
