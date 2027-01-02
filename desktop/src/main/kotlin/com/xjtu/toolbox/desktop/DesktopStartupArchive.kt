package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.platform.Log
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Windows 安装版的启动加速：把启动要用的类提前整理成一份 JVM 归档（CDS），下次启动直接映射，不再逐个从 jar 里加载。
 *
 * 归档里记着 jar 的绝对路径和修改时间，打包机上生成的到了用户电脑上用不了，只能在本机生成。安装包只带要归档的类清单
 * （`startup.classlist`，由 `:desktop:prepareStartupImage` 试运行得到），第一次打开后在后台生成，之后的启动都用得上。
 * 启动参数里写死了归档的位置（见 desktop/build.gradle.kts）：文件不在、过期或损坏时，JVM 按没有归档照常启动。
 */
internal class DesktopStartupArchive(
    private val appDir: File,
    /** 起一个只生成归档、不进界面的进程，返回退出码；超时返回 null。 */
    private val dump: (appDir: File, classList: String, output: String) -> Int?,
) {
    private val classList = File(appDir, "startup.classlist")
    private val archive = File(appDir, "startup.jsa")
    private val stamp = File(appDir, "startup.jsa.stamp")
    private val temp = File(appDir, "startup.jsa.tmp")

    /** 归档对不上现在装的这一版就重新生成一份。生成失败的也记下来，换版本之前不再试。返回这次有没有生成。 */
    fun refresh(): Boolean {
        if (!classList.isFile) return false
        val current = fingerprint()
        val known = if (stamp.isFile) stamp.readText() else ""
        if (known == current && archive.isFile || known == FAILED + current) return false
        // 先撤掉旧标记：中途退出时下次会重来
        Files.deleteIfExists(stamp.toPath())
        val ok = dump(appDir, classList.name, temp.name) == 0 && temp.length() > 0
        if (ok) Files.move(temp.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING)
        else Files.deleteIfExists(temp.toPath())
        stamp.writeText(if (ok) current else FAILED + current)
        return ok
    }

    /** JVM 按 jar 的位置、大小和修改时间核对归档，这里也照着记。 */
    private fun fingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(text: String) = digest.update((text + "\n").encodeToByteArray())
        add(appDir.canonicalPath)
        appDir.listFiles { file -> file.extension == "jar" || file.extension == "cfg" || file == classList }.orEmpty()
            .sortedBy { it.name }.forEach { add("${it.name}|${it.length()}|${it.lastModified()}") }
        File(appDir.parentFile, "runtime/release").takeIf { it.isFile }?.let { add(it.readText()) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "StartupArchive"
        private const val FAILED = "failed:"

        /** 让启动时的取数和画面先跑完。 */
        private const val START_DELAY_MS = 30_000L
        private const val DUMP_TIMEOUT_MINUTES = 5L

        /** 只在 Windows 的安装版上做；开发运行没有启动器，macOS 改动应用包会破坏签名，Linux 的安装目录写不进去。 */
        fun startIn(scope: CoroutineScope) {
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return
            val launcher = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile } ?: return
            scope.launch(Dispatchers.IO) {
                delay(START_DELAY_MS)
                try {
                    val started = System.currentTimeMillis()
                    val made = DesktopStartupArchive(File(launcher.parentFile, "app")) { dir, list, out -> runDump(launcher, dir, list, out) }.refresh()
                    if (made) Log.i(TAG, "启动归档已生成，用时 ${System.currentTimeMillis() - started} ms") // l10n-ignore
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "启动归档没有生成", e) // l10n-ignore
                }
            }
        }

        /**
         * `_JAVA_OPTIONS` 排在启动器自带的参数之后，能盖掉里面的归档位置。工作目录设在 [dir]，参数只写文件名，
         * 安装路径里的空格和中文就不会经过环境变量。`-Xshare:dump` 只整理类，不运行应用。
         */
        private fun runDump(launcher: File, dir: File, classList: String, output: String): Int? {
            val process = ProcessBuilder(launcher.path).directory(dir)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                .apply {
                    environment()["_JAVA_OPTIONS"] = "-Xshare:dump -XX:SharedClassListFile=$classList -XX:SharedArchiveFile=$output"
                }.start()
            // 启动器会再起一个子进程；应用先退出时一起结束，不留在后台
            val stop = Thread { (process.descendants().toList() + process.toHandle()).forEach { it.destroyForcibly() } }
            Runtime.getRuntime().addShutdownHook(stop)
            try {
                if (process.waitFor(DUMP_TIMEOUT_MINUTES, TimeUnit.MINUTES)) return process.exitValue()
                stop.run()
                return null
            } finally {
                runCatching { Runtime.getRuntime().removeShutdownHook(stop) }
            }
        }
    }
}
