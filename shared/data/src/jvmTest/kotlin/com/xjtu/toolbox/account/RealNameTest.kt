package com.xjtu.toolbox.account

import com.xjtu.toolbox.platform.dataRootOverride
import com.xjtu.toolbox.platform.wipeSecureStore
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class RealNameTest {
    private lateinit var root: File
    private var previousRoot: File? = null

    @BeforeTest
    fun setUp() {
        previousRoot = dataRootOverride
        root = Files.createTempDirectory("xjtu-real-name-test").toFile()
        dataRootOverride = root
    }

    @AfterTest
    fun tearDown() {
        wipeSecureStore("xjtu_accounts")
        dataRootOverride = previousRoot
        root.deleteRecursively()
    }

    @Test
    fun `记下姓名，空的不抹掉已有的`() {
        val store = AccountStore()
        store.upsert(Account("alice"))
        assertTrue(store.rememberRealName("alice", " 张三 "))
        assertEquals("张三", store.get("alice")?.nickname)
        for (same in listOf("张三", " ", null)) assertFalse(store.rememberRealName("alice", same))
        assertEquals("张三", store.get("alice")?.nickname)
        assertFalse(store.rememberRealName("bob", "李四"))
    }

    @Test
    fun `前一个来源失败或没填就问下一个`() = runBlocking {
        assertEquals("张三", firstRealName({ error("登不上") }, { "" }, { "张三" }, { error("不该问到") }))
        assertNull(firstRealName({ error("登不上") }, { null }))
        assertFailsWith<CancellationException> { firstRealName({ throw CancellationException() }, { "张三" }) }
        Unit
    }
}
