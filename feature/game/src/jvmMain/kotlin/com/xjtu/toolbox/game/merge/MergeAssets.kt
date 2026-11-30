package com.xjtu.toolbox.game.merge

/** 「合成西交大」的页面资源（构建时从 `:app` 的 assets/games/merge 带进包里）：只认这份名单。 */
object MergeAssets {

    private val BADGES = listOf("fudan", "hit", "nju", "pku", "sjtu", "thu", "ustc", "xjtu", "zju")

    /** 允许对外提供的相对路径。 */
    val names: List<String> =
        listOf("index.html", "index.js", "matter.min.js") + BADGES.map { "img/game_c9_$it.webp" }

    fun read(name: String): ByteArray? =
        if (name !in names) null
        else MergeAssets::class.java.getResourceAsStream("/games/merge/$name")?.use { it.readBytes() }
}
