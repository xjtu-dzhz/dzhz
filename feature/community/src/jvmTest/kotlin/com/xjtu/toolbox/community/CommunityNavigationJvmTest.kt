package com.xjtu.toolbox.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalComposeUiApi::class)
class CommunityNavigationJvmTest {
    private val chat = category("campus", "校园闲聊")
    private val notice = category("notice", "插件公告")
    private val publish = category("publish", "插件开发与发布")
    private val request = category("request", "插件请求")
    private val help = category("help", "求助与反馈")

    @Test
    fun sectionsFollowGitHubOrderAndRetainUnknownCategories() {
        val renamedNotice = notice.copy(name = "插件通知")
        val unknown = category("new", "新分类")
        val sections = discussionSections(listOf(request, unknown, renamedNotice, chat, publish))
        assertEquals(listOf(DiscussionSection.CHAT, DiscussionSection.PLUGINS, DiscussionSection.OTHER), sections.keys.toList())
        assertEquals(listOf(renamedNotice, publish, request), sections[DiscussionSection.PLUGINS])
        assertEquals(listOf(unknown), sections[DiscussionSection.OTHER])
    }

    @Test
    fun knownSlugTakesPriorityOverNameInAnEarlierSection() {
        val conflictingName = request.copy(name = chat.name)
        val nameFallback = chat.copy(slug = "unknown-slug")
        val sections = discussionSections(listOf(conflictingName, nameFallback, publish))

        assertEquals(listOf(nameFallback), sections[DiscussionSection.CHAT])
        assertEquals(listOf(publish, conflictingName), sections[DiscussionSection.PLUGINS])
    }

    @Test
    fun wideSidebarSwitchesSectionsAndOnlyShowsTheirTabs() = verifyNavigation(width = 900)

    @Test
    fun narrowToolbarOpensDrawerAndSelectionClosesIt() = verifyNavigation(width = 390)

    private fun verifyNavigation(width: Int) {
        SwingUtilities.invokeAndWait {
            val filter = mutableStateOf<String?>(null)
            val categories = listOf(
                chat, category("user-feedback", "用户反馈"), category("announcement", "通知公告"),
                category("ideas", "功能建议"), help, category("join", "加入我们"),
                category("development", "开发讨论"), notice, publish, request,
            )
            val posts = listOf(
                post(help, "怎么查看新版社区"),
                post(notice, "插件发布与反馈说明"),
                post(notice, "近期插件更新汇总"),
                post(publish, "课表工具插件"),
                post(request, "希望加一个图书馆查询插件"),
            )
            val scene = ImageComposeScene(width, 780, Density(1f)) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                        DiscussionsScreen(
                            state = DiscussionsUiState(
                                categories = categories,
                                items = posts.filter { it.category.id == (filter.value ?: help.id) },
                                filter = filter.value,
                            ),
                            onBack = {}, onRefresh = {}, onLoadMore = {}, onCreate = {}, onOpen = {},
                            onFilter = { filter.value = it }, onRetryCategories = {},
                            onState = {}, onSort = {}, onAuthor = {}, me = "fixture", onAccount = {},
                        )
                    }
                }
            }
            try {
                var time = 0L
                fun render(screenshot: String? = null) {
                    repeat(5) {
                        scene.render(time)
                        time += 40_000_000L
                    }
                    if (screenshot != null) {
                        val image = scene.render(time)
                        val file = File("build/reports/layout/$screenshot")
                        file.parentFile.mkdirs()
                        file.writeBytes(assertNotNull(image.encodeToData()).bytes)
                    }
                }
                fun nodes() = scene.semanticsOwners.flatMap { allNodes(it.rootSemanticsNode) }
                fun contains(text: String) = nodes().any { text in it.labels() }
                fun click(text: String) {
                    val action = nodes().firstNotNullOfOrNull { node ->
                        node.config.getOrNull(SemanticsActions.OnClick)?.action?.takeIf { text in node.labels() }
                    }
                    assertTrue(assertNotNull(action, "找不到可点击的「$text」").invoke())
                }

                val wide = width >= 600
                render()
                assertEquals(wide, contains("全部讨论"))
                assertEquals(false, contains("插件公告"))
                if (!wide) {
                    click("打开社区分区")
                    render("community-drawer.png")
                    assertTrue(contains("全部讨论"))
                }

                click("插件分享")
                render(if (wide) "community-wide.png" else "community-mobile.png")
                assertEquals(notice.id, filter.value)
                assertEquals(wide, contains("全部讨论"))
                assertTrue(contains("插件公告") && contains("插件开发与发布") && contains("插件请求"))
                assertEquals(false, contains("求助与反馈"))
                assertTrue(contains("社区"))
                assertEquals(wide, contains("插件分享"))
                click("插件请求")
                render()
                assertEquals(request.id, filter.value)

                if (!wide) {
                    click("打开社区分区")
                    render()
                }
                click("闲聊")
                render()
                assertEquals(chat.id, filter.value)
                assertEquals(wide, contains("闲聊"))
                assertEquals(false, contains("校园闲聊"))
                assertEquals(false, contains("插件请求"))
                if (!wide) {
                    click("打开社区分区")
                    render()
                }
                click("全部讨论")
                render()
                assertEquals(null, filter.value)
            } finally {
                scene.close()
            }
        }
    }

    private fun category(id: String, name: String) = GithubDiscussionCategory(id, name, false, slug = name)

    private fun post(category: GithubDiscussionCategory, title: String) = GithubDiscussion(
        id = title, number = 1, title = title, body = "欢迎在讨论里补充使用体验和建议。", url = "",
        author = "示例用户", category = category, comments = 2, answered = false,
    )

    private fun allNodes(root: SemanticsNode): List<SemanticsNode> =
        listOf(root) + root.children.flatMap(::allNodes)

    private fun SemanticsNode.labels() =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
}
