package com.xjtu.toolbox.guard

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 官方签名只在维护者本机和 CI Secrets 里。`.gitignore` 放开了它们，维护者下次提交就可能把密钥带上去，
 * 而改 `.gitignore` 的 PR 合并时看不出任何异常。
 *
 * 是否忽略以 git 的判断为准，不比对 `.gitignore` 的文字：后面再写一行 `!release.jks` 也能放开。
 */
class SigningFilesGuardTest {
    private val mustIgnore = listOf("release.jks", "release.jks.b64", "keystore.properties")

    /** 改这里时同步 `pr_gate_changes.py` 的 `SIGNING_FILE`，它保证只加签名文件的 PR 也会跑到这项检查。 */
    private val signingFile = Regex("""(.*/)?([^/]+\.(jks|jks\.b64|keystore|p12|p7b|pfx)|keystore\.properties)""", RegexOption.IGNORE_CASE)

    /** 特意公开的测试签名，只签 PR 测试包。 */
    private val published = setOf("app/pr-test.keystore")

    @Test
    fun `签名文件被 gitignore 忽略`() = assertNoViolations(
        "这些文件是官方签名，必须由 .gitignore 忽略：", notIgnored(Repo.root),
    )

    @Test
    fun `仓库里没有提交签名文件`() {
        val found = signingFiles(committed(Repo.root))
        assertNoViolations("签名文件不能提交。已经推送的要视为泄露，立即更换：", found - published)
        assertNoStaleExceptions(published - found.toSet())
    }

    @Test
    fun `检查本身认得出放开的和提交的签名文件`() {
        val repo = createTempDirectory("guard").toFile()
        try {
            git(repo, "init", "-q")
            val ignore = File(repo, ".gitignore")
            ignore.writeText(mustIgnore.joinToString("\n"))
            assertEquals(emptyList(), notIgnored(repo))
            ignore.appendText("\n!release.jks\n")
            assertEquals(listOf("release.jks"), notIgnored(repo))
            ignore.writeText("release.jks\n")
            assertEquals(listOf("release.jks.b64", "keystore.properties"), notIgnored(repo))
            // git 默认给中文路径加引号并转义，不能按它显示的样子匹配
            File(repo, "签名").mkdir()
            File(repo, "签名/发布.p12").writeText("")
            git(repo, "add", "-f", "签名/发布.p12", ".gitignore")
            assertEquals(listOf("签名/发布.p12"), signingFiles(committed(repo)))
        } finally {
            repo.deleteRecursively()
        }
        assertEquals(
            listOf("release.jks", "app/Release.JKS.b64", "harmony/a.p12", "keystore.properties"),
            signingFiles(listOf("release.jks", "app/Release.JKS.b64", "harmony/a.p12", "keystore.properties", "docs/keystore.md")),
        )
    }

    private fun notIgnored(root: File) =
        mustIgnore - git(root, "check-ignore", "--no-index", *mustIgnore.toTypedArray()).toSet()

    private fun committed(root: File) = git(root, "ls-files", "-z").flatMap { it.split('\u0000') }.filter(String::isNotEmpty)

    private fun signingFiles(paths: List<String>) = paths.filter(signingFile::matches)

    private fun git(directory: File, vararg args: String): List<String> {
        val process = ProcessBuilder("git", *args).directory(directory)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val output = process.inputStream.bufferedReader().readLines()
        // check-ignore 一个都没忽略时返回 1，再大就是 git 自己出错
        check(process.waitFor() <= 1) { "git ${args.joinToString(" ")} 执行失败" }
        return output
    }
}
