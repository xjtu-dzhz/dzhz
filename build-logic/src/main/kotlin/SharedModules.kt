import java.io.File

/** 模块文案表的包名和对象名。 */
data class L10nNames(val packageName: String, val objectName: String) {
    companion object {
        /** 模块没写 `toolboxL10n` 时的默认名字。 */
        fun defaultOf(module: String) = L10nNames(
            packageName = "com.xjtu.toolbox.${module.replace('-', '_').lowercase()}.l10n",
            objectName = module.split('-', '_').filter { it.isNotEmpty() }
                .joinToString("") { it.replaceFirstChar(Char::uppercaseChar) } + "Strings",
        )

        /** 从模块自己的构建脚本里读，和 [L10nConventionPlugin] 用的是同一份配置。 */
        fun of(moduleDir: File): L10nNames {
            val block = Regex("""toolboxL10n\s*\{([^}]*)\}""").find(moduleDir.resolve("build.gradle.kts").readText())
                ?.groupValues?.get(1).orEmpty()
            fun value(key: String) = Regex("""\b$key\.set\("([^"]+)"\)""").find(block)?.groupValues?.get(1)
            val default = defaultOf(moduleDir.name)
            return L10nNames(value("packageName") ?: default.packageName, value("objectName") ?: default.objectName)
        }
    }
}

/**
 * 公共代码所在的模块：`shared`、`feature` 下的每个目录，加上 `core` 和 `data`。
 *
 * 鸿蒙的两个构建（`harmony/client`、`harmony/tests`）不在根工程里，只能直接编译这些模块的源码。
 * 模块按目录找，新增模块、新增文件都不用再登记。
 */
class SharedModules(private val repo: File) {
    val dirs: List<File> = (listOf("shared", "feature").flatMap { group ->
        repo.resolve(group).listFiles().orEmpty().toList()
    } + listOf("core", "data", "thirdparty/pinyin").map(repo::resolve))
        .filter { it.resolve("src/commonMain/kotlin").isDirectory }
        .sortedBy { it.path }

    /** 各模块在 [sourceSet] 里的源码目录，没有的跳过。 */
    fun sources(sourceSet: String): List<File> =
        dirs.map { it.resolve("src/$sourceSet/kotlin") }.filter(File::isDirectory)

    /** 带文案表的模块。 */
    val withStrings: List<File> = dirs.filter { it.resolve("src/commonMain/l10n/zh-CN.json").isFile }
}
