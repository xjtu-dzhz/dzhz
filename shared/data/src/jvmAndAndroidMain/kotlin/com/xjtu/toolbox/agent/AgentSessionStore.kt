package com.xjtu.toolbox.agent

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.dataFilesDir
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * 安卓、桌面和网页服务端的多会话存储：索引、恢复孤立会话、标题锁定这些规则在 [AgentFileSessions]，这里只管文件。
 *
 * 存放于 `filesDir/agent_sessions<账号后缀>/`（非 cache，避免被系统清理）：
 *   - `index.json`        —— 全部会话元数据（抽屉列表用，快速加载）
 *   - `convo_{id}.json`   —— 单个会话的消息与 LLM 历史
 *
 * Android 宿主可接管索引；正文和孤立会话恢复仍使用原文件。
 *
 * 根目录走 [dataFilesDir] 缝（可由宿主另传）；目录名、文件名、JSON 字段不能改，否则老会话读不回来。
 */
class AgentSessionStore(
    /** 数据根目录（**每次调用重新解析**，默认取本端的 `dataFilesDir()`）。 */
    private val rootDirOf: () -> File = { dataFilesDir() },
    /** 额外的附件图片目录（桌面端附件图落在缓存目录，可在此追加，删除会话时仅允许删除这些图片目录内的文件）。 */
    private val extraImageDirsOf: () -> List<File> = { emptyList() },
    private val suffixOf: () -> String = AccountContext::safeSuffix,
) : AgentSessionPersistence by AgentFileSessions(
    JvmAgentSessionFiles(rootDirOf, extraImageDirsOf, suffixOf), newId = { UUID.randomUUID().toString() },
) {
    override fun pinned(): AgentSessionPersistence {
        val suffix = suffixOf()
        val images = extraImageDirsOf()
        return AgentSessionStore(rootDirOf, { images }, { suffix })
    }

    interface IndexBackend {
        fun handles(file: File): Boolean
        fun read(file: File): String?
        fun write(file: File, value: String)
    }

    companion object {
        @Volatile var indexBackend: IndexBackend? = null

        const val DEFAULT_TITLE = AGENT_SESSION_DEFAULT_TITLE
    }
}

private class JvmAgentSessionFiles(
    private val rootDirOf: () -> File,
    private val extraImageDirsOf: () -> List<File>,
    private val suffixOf: () -> String,
) : AgentSessionFiles {
    /** 当前账号命名空间下的会话目录，每次调用动态解析以响应账号切换。 */
    private val dir: File
        get() = File(rootDirOf(), "agent_sessions" + suffixOf()).apply { mkdirs() }

    private val imageDirs: List<File>
        get() = listOf(File(rootDirOf(), "agent_images" + suffixOf())) + extraImageDirsOf()

    /** 接管了这个文件的索引存储；只有索引会被接管。 */
    private fun backendOf(file: File) = AgentSessionStore.indexBackend?.takeIf { file.name == INDEX_FILE && it.handles(file) }

    override fun names(): List<String> = dir.list().orEmpty().toList()

    override fun modifiedAt(name: String): Long? = File(dir, name).lastModified().takeIf { it > 0 }

    override fun read(name: String): String? {
        val file = File(dir, name)
        backendOf(file)?.let { return it.read(file) }
        // 索引文件读不了就当没有，由正文重建；被数据库接管的那份读失败要抛，不然会拿空表盖掉它
        if (name == INDEX_FILE) return runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
        return file.takeIf { it.exists() }?.readText()
    }

    /** 先写临时文件再原子替换，写到一半被打断也不会留下半截 JSON；写不进去就抛（空间不足、权限），原文件不动。 */
    override fun replace(name: String, contents: String) {
        val file = File(dir, name)
        backendOf(file)?.let { return it.write(file, contents) }
        val tmp = File(file.parentFile, "$name.tmp")
        tmp.writeText(contents)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    override fun remove(name: String) {
        File(dir, name).delete()
    }

    override fun removeImage(path: String) {
        val file = File(path)
        if (!file.isFile) return
        val target = file.canonicalFile.toPath()
        val owned = imageDirs.any { allowed ->
            val root = allowed.canonicalFile.toPath()
            target != root && target.startsWith(root)
        }
        if (owned) file.delete()
    }

    private companion object {
        const val INDEX_FILE = "index.json"
    }
}
