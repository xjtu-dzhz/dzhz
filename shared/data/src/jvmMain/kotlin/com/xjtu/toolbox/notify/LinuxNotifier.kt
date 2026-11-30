package com.xjtu.toolbox.notify

import com.xjtu.toolbox.platform.Log
import java.util.concurrent.TimeUnit

/**
 * Linux 桌面通知：`org.freedesktop.Notifications.Notify`，经 `gdbus call`，没有就换 `notify-send`。
 * 命令一律走参数数组（不经 shell）；正文来自不可信数据，GVariant 里统一加引号转义，
 * `notify-send` 在 `--` 之后才放标题正文，所以以 `-` 开头的文本不会被当成选项。
 * 每条命令最多等 [TIMEOUT_SECONDS] 秒，超时杀掉并算失败。
 */
class LinuxNotifier(
    private val run: (List<String>) -> Boolean = ::execute,
    private val iconName: String = ICON,
) : DesktopNotifier {

    @Volatile
    private var broken = false

    override val available: Boolean
        get() = !broken && System.getProperty("os.name").orEmpty().lowercase().contains("linux")

    override fun notify(notice: DesktopNotice): Boolean {
        if (!available) return false
        val ok = commands(notice).any { run(it) }
        if (!ok) broken = true
        return ok
    }

    /** 依次尝试的命令（纯函数，便于单测）。 */
    fun commands(notice: DesktopNotice): List<List<String>> {
        val n = notice.sanitized()
        return listOf(
            listOf(
                "gdbus", "call", "--session",
                "--dest", "org.freedesktop.Notifications",
                "--object-path", "/org/freedesktop/Notifications",
                "--method", "org.freedesktop.Notifications.Notify",
                gvariantString(APP_NAME), "0", gvariantString(iconName), gvariantString(n.title), gvariantString(n.text),
                "[]", "{'desktop-entry': <${gvariantString(DESKTOP_ENTRY)}>}", "5000",
            ),
            listOf(
                "notify-send", "--app-name=$APP_NAME", "--icon=$iconName", "--hint=string:desktop-entry:$DESKTOP_ENTRY",
                "--expire-time=5000", "--", n.title, n.text,
            ),
        )
    }

    companion object {
        private const val TAG = "LinuxNotifier"
        const val APP_NAME = "岱宗盒子"
        const val ICON = "xjtu-dzhz"
        const val DESKTOP_ENTRY = "xjtu-dzhz"
        const val TIMEOUT_SECONDS = 5L

        /** GVariant 文本格式的字符串字面量。 */
        fun gvariantString(s: String): String = buildString {
            append('\'')
            for (c in s) when (c) {
                '\\' -> append("\\\\")
                '\'' -> append("\\'")
                '\n' -> append("\\n")
                else -> append(c)
            }
            append('\'')
        }

        private fun execute(command: List<String>): Boolean = try {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            process.outputStream.close()
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                Log.w(TAG, "${command.first()} 超时")
                false
            } else {
                process.inputStream.readBytes()
                process.exitValue() == 0
            }
        } catch (e: Exception) {
            // 命令不存在（IOException）等：换下一个
            false
        }
    }
}
