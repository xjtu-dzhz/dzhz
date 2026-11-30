package com.xjtu.toolbox.desktop.web

import com.xjtu.toolbox.desktop.media.openWithSystemProgram
import java.io.File

/** 一个已打开的独立窗口；[close] 把那个浏览器进程（含子进程）收掉。 */
internal class AppWindow(private val process: Process?) {

    /** false = 没找到 Edge / Chrome，退到系统默认浏览器打开的（关不掉它）。 */
    val dedicated: Boolean get() = process != null

    fun close() {
        val p = process ?: return
        runCatching { p.toHandle().descendants().forEach { it.destroy() } }
        runCatching { p.destroy() }
    }

    companion object {

        /**
         * 用 Edge / Chrome 的 `--app=` 模式开一个没有地址栏的独立窗口，资料目录放在 [profileDir]
         * （独立的 `--user-data-dir`，不碰用户自己的浏览器资料）；两者都没有就交给系统默认浏览器。
         */
        fun open(url: String, profileDir: File, width: Int = 480, height: Int = 860): AppWindow {
            val browser = findBrowser()
            if (browser != null) {
                val started = runCatching {
                    profileDir.mkdirs()
                    // 参数数组交给 ProcessBuilder，不经 shell 拼接
                    ProcessBuilder(
                        browser.path,
                        "--app=$url",
                        "--user-data-dir=${profileDir.absolutePath}",
                        "--window-size=$width,$height",
                        "--no-first-run",
                        "--no-default-browser-check",
                    ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                }.getOrNull()
                if (started != null) return AppWindow(started)
            }
            openWithSystemProgram(url)
            return AppWindow(null)
        }

        /** 本机找得到的 Edge / Chrome / Chromium 可执行文件（按这个顺序），没有返回 null。 */
        fun findBrowser(
            os: String = System.getProperty("os.name").orEmpty().lowercase(),
            env: (String) -> String? = System::getenv,
            exists: (File) -> Boolean = { it.isFile },
            registryValue: (String) -> String? = ::queryRegistryDefault,
        ): File? {
            val candidates: List<File> = when {
                os.contains("win") -> windowsCandidates(env, registryValue)
                os.contains("mac") || os.contains("darwin") -> listOf(
                    "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
                    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                    "/Applications/Chromium.app/Contents/MacOS/Chromium",
                ).map(::File)
                else -> {
                    val dirs = env("PATH").orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() }
                    listOf("microsoft-edge", "microsoft-edge-stable", "google-chrome", "google-chrome-stable", "chromium", "chromium-browser")
                        .flatMap { name -> dirs.map { File(it, name) } }
                }
            }
            return candidates.firstOrNull(exists)
        }

        private fun windowsCandidates(env: (String) -> String?, registryValue: (String) -> String?): List<File> {
            val roots = listOfNotNull(env("ProgramFiles(x86)"), env("ProgramFiles"), env("LocalAppData"))
            val edge = roots.map { File(it, "Microsoft\\Edge\\Application\\msedge.exe") }
            val chrome = roots.map { File(it, "Google\\Chrome\\Application\\chrome.exe") }
            fun appPaths(exe: String) = listOf("HKLM", "HKCU").mapNotNull {
                registryValue("$it\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\$exe")?.let(::File)
            }
            return edge + appPaths("msedge.exe") + chrome + appPaths("chrome.exe")
        }

        /** `reg query <键> /ve` 的默认值（App Paths 里放着程序的完整路径）；查不到返回 null。 */
        private fun queryRegistryDefault(key: String): String? = runCatching {
            val p = ProcessBuilder("reg", "query", key, "/ve").redirectErrorStream(true).start()
            val text = p.inputStream.readBytes().toString(Charsets.UTF_8)
            p.waitFor()
            Regex("""REG_SZ\s+(.+)""").find(text)?.groupValues?.get(1)?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }
}
