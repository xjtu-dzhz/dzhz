package com.xjtu.toolbox.jiaocai1

import com.xjtu.toolbox.jiaocai.l10n.JiaocaiStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 放原件的那个目录，各端自己实现。[move] 没成要抛出，不能悄悄返回。 */
interface LocalPdfFiles {
    fun exists(name: String): Boolean
    fun move(from: String, to: String)
    fun delete(name: String)
}

/**
 * 导入的 PDF 原件和书架那一行要同进同退，各端都走这里。
 * 同一个目录共用一把 [mutex]：导入、删除、打开串行做，不会一个在删、另一个以为还在。
 */
class LocalPdfOriginals(private val files: LocalPdfFiles, private val mutex: Mutex = Mutex()) {
    /** 上次删到一半应用被关掉：书架上还有这本就把原件放回来，没有就删干净。 */
    suspend fun recover(id: String, shelf: Jiaocai1ShelfStore) = mutex.withLock { recoverLocked(id, shelf) }

    private suspend fun recoverLocked(id: String, shelf: Jiaocai1ShelfStore) {
        val removing = removingOf(id)
        if (!files.exists(removing)) return
        if (!files.exists(nameOf(id)) && shelf.get(LOCAL_PDF_PREFIX + id) != null) files.move(removing, nameOf(id))
        else files.delete(removing)
    }

    /** [place] 把选好的文件挪成 [nameOf]；同一份文件再导入不再挪，只更新书架上那一条。 */
    suspend fun add(
        id: String,
        fileName: String?,
        pages: Int,
        now: Long,
        shelf: Jiaocai1ShelfStore,
        place: () -> Unit,
    ): Jiaocai1ShelfRecord = mutex.withLock {
        recoverLocked(id, shelf)
        val ssno = LOCAL_PDF_PREFIX + id
        val created = !files.exists(nameOf(id))
        if (created) place()
        try {
            val title = LocalPdfPolicy.titleOf(fileName, fallback = JiaocaiStrings.current.localPdfAuthor)
            localPdfShelfRecord(ssno, title, pages, now, shelf.get(ssno)).also { shelf.upsert(it) }
        } catch (failure: Throwable) {
            // 确认没上成书架才删原件；查不出来就留着，宁可多一份文件
            if (created && runCatching { shelf.get(ssno) == null }.getOrDefault(false)) files.delete(nameOf(id))
            throw failure
        }
    }

    /** 先把原件挪开再删书架那一行，哪一步没成都能退回来。原件挪不动返回 false，书架不变。 */
    suspend fun remove(id: String, shelf: Jiaocai1ShelfStore, deleteRow: suspend () -> Unit): Boolean = mutex.withLock {
        recoverLocked(id, shelf)
        val exists = files.exists(nameOf(id))
        if (exists) {
            try {
                files.move(nameOf(id), removingOf(id))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                return@withLock false
            }
        }
        try {
            deleteRow()
        } catch (failure: Throwable) {
            if (exists) files.move(removingOf(id), nameOf(id))
            throw failure
        }
        if (exists) files.delete(removingOf(id))
        true
    }

    companion object {
        fun nameOf(id: String) = "$id.pdf"
        private fun removingOf(id: String) = "$id.pdf.removing"
    }
}
