package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.InstanceLock
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 单实例之间的激活通道：`--quit` 与 `xjtu://` 深链都从命令行进来，交给正在运行的那个实例。 */
class DesktopActivationJvmTest {

    private val root: File = Files.createTempDirectory("xjtu-desktop-activation").toFile()
    private var scope: CoroutineScope? = null
    private var lock: InstanceLock? = null

    @AfterTest
    fun tearDown() {
        scope?.cancel()
        scope = null
        lock?.release()
        lock = null
        root.deleteRecursively()
    }

    /** 模拟「已经有一个实例持有写锁」。 */
    private fun ownedLock(): InstanceLock = InstanceLock.acquire("desktop", root).also { lock = it }

    @Test
    fun `命令行解析：--quit 优先，深链只认白名单`() {
        assertEquals(ActivationCommand.Quit, DesktopActivation.parse(arrayOf("--quit")))
        assertEquals(
            ActivationCommand.Open(AppRoute.JwappScore),
            DesktopActivation.parse(arrayOf("xjtu://score")),
        )
        assertEquals(
            ActivationCommand.Quit,
            DesktopActivation.parse(arrayOf("--quit", "xjtu://score")),
            "--quit 优先：安装器只关心退出",
        )
        assertNull(DesktopActivation.parse(emptyArray()), "没有参数 = 普通启动")
        assertNull(DesktopActivation.parse(arrayOf("xjtu://evil")), "白名单外的主机不认")
        assertNull(DesktopActivation.parse(arrayOf("https://xjtu.edu.cn")), "只认 xjtu://")
        assertNull(DesktopActivation.parse(arrayOf("xjtu://score\u0000")), "控制字符不认")
    }

    @Test
    fun `命令送达运行中的实例：quit 与 open 各执行一次`() {
        val lock = ownedLock()
        val quit = CountDownLatch(1)
        val opened = AtomicReference<AppRoute?>()
        val latch = CountDownLatch(1)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        DesktopActivation.serve(
            scope!!,
            lock,
            onQuit = { quit.countDown() },
            onOpen = {
                opened.set(it)
                latch.countDown()
            },
        )

        assertTrue(DesktopActivation.submit(ActivationCommand.Quit, root = root, timeoutMs = 5_000), "应当被接走")
        assertTrue(quit.await(5, TimeUnit.SECONDS), "quit 要送到")

        assertTrue(DesktopActivation.submit(ActivationCommand.Open(AppRoute.Library), root = root, timeoutMs = 5_000))
        assertTrue(latch.await(5, TimeUnit.SECONDS), "open 要送到")
        assertEquals(AppRoute.Library, opened.get())

        // 执行过的命令文件都删掉了，不会在下次启动补跑
        assertTrue(DesktopActivation.dir(root).listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `没有实例在跑时返回 false，并带走自己写的命令`() {
        assertFalse(
            DesktopActivation.submit(ActivationCommand.Quit, root = root, timeoutMs = 300),
            "没人处理就不算送达",
        )
        assertTrue(DesktopActivation.dir(root).listFiles().orEmpty().isEmpty(), "不能留垃圾文件给下一个实例补跑")
    }

    @Test
    fun `上一个实例留下的命令不会被执行，认不出的命令直接丢掉`() {
        val lock = ownedLock()
        val dir = DesktopActivation.dir(root)
        dir.mkdirs()
        // 写给别的进程（旧实例）的命令：新实例不该执行 quit
        File(dir, "cmd-999999-12345-1-x.txt").writeText("quit")
        // 垃圾内容
        File(dir, "cmd-${lock.ownerPid}-${lock.ownerSinceMs}-0001-bad.txt").writeText("rm -rf /")

        val latch = CountDownLatch(1)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        DesktopActivation.serve(scope!!, lock, onQuit = { latch.countDown() }, onOpen = {})

        assertTrue(DesktopActivation.submit(ActivationCommand.Open(AppRoute.Library), root = root, timeoutMs = 5_000), "自己的命令要能送到")
        // 垃圾命令与别人的命令都要被删掉（drain 可能还在处理排在后面的文件，等一会儿），且 quit 没有被触发
        val deadline = System.currentTimeMillis() + 5_000
        while (dir.listFiles().orEmpty().isNotEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue(dir.listFiles().orEmpty().isEmpty(), "别人的、认不出的命令都要清掉")
        assertEquals(1L, latch.count, "写给旧实例的 quit 不能执行")
    }
}

