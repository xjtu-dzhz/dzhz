package com.xjtu.toolbox.community

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DiscussionsViewModelTest {
    @Test
    fun categoryRenameRestartsAuthorSearchWithoutReusingItsCursor() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = RenamingCategoryRepository()
        try {
            val viewModel = DiscussionsViewModel("fixture", "community", repository)
            try {
                runCurrent()
                viewModel.selectFilter("category")
                runCurrent()

                repository.categoryName = "新分类名"
                repository.requests.clear()
                viewModel.loadCategories()
                runCurrent()
                assertTrue(repository.requests.isEmpty(), "按 ID 查帖时，改名无需重拉列表")

                viewModel.selectAuthor("fixture")
                runCurrent()
                assertEquals("新分类名-cursor", viewModel.state.value.nextCursor)

                repository.pauseSearch = true
                viewModel.load()
                runCurrent()
                repository.categoryName = "再次改名"
                repository.pauseSearch = false
                repository.requests.clear()
                viewModel.loadCategories()
                runCurrent()
                assertTrue(repository.cancelledSearch)
                assertEquals(listOf<Pair<String?, String?>>("再次改名" to null), repository.requests)
                assertEquals("再次改名-cursor", viewModel.state.value.nextCursor)

                viewModel.load(more = true)
                runCurrent()
                assertEquals<Pair<String?, String?>>("再次改名" to "再次改名-cursor", repository.requests.last())
            } finally {
                viewModel.viewModelScope.cancel()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun multipleSectionsPreserveOrderAndResumeAtTheNextCursor() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = SectionPagingRepository()
        val viewModel = DiscussionsViewModel("fixture", "community", repository)
        try {
            runCurrent()
            viewModel.selectSections(setOf(DiscussionSection.CHAT, DiscussionSection.PLUGINS))
            runCurrent()
            assertTrue(viewModel.state.value.pagingPaused)
            assertTrue(viewModel.state.value.items.isEmpty())
            assertEquals("3", viewModel.state.value.nextCursor)

            viewModel.load(more = true)
            runCurrent()
            assertEquals(listOf("plugin-post", "chat-post"), viewModel.state.value.items.map { it.id })
            assertEquals("4", viewModel.state.value.nextCursor)
            assertEquals(listOf(null, null, "1", "2", "3"), repository.requests.map { it.first })

            viewModel.selectFilter("chat")
            runCurrent()
            assertEquals(2, viewModel.state.value.selectedSections.size)
            assertEquals(null to "chat", repository.requests.last())
            assertEquals(listOf("chat-post"), viewModel.state.value.items.map { it.id })

            viewModel.selectFilter(null)
            runCurrent()
            assertTrue(viewModel.state.value.pagingPaused)
            assertEquals(2, viewModel.state.value.selectedSections.size)

            viewModel.selectSections(emptySet())
            runCurrent()
            assertEquals(listOf("off-topic"), viewModel.state.value.items.map { it.id })
            assertEquals(false, viewModel.state.value.pagingPaused)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class SectionPagingRepository : GithubDiscussionsRepository by GraphQlGithubDiscussionsRepository(
        token = { null },
        transport = GithubHttpTransport { _, _, _ -> error("Unexpected network request") },
    ) {
        private val chat = GithubDiscussionCategory("chat", "校园闲聊", false)
        private val plugin = GithubDiscussionCategory("plugin", "插件请求", false)
        private val development = GithubDiscussionCategory("dev", "开发讨论", false)
        val requests = mutableListOf<Pair<String?, String?>>()

        override suspend fun categories(owner: String, name: String) =
            Result.success(listOf(chat, plugin, development))

        override suspend fun list(owner: String, name: String, cursor: String?, query: DiscussionQuery): Result<GithubDiscussionPage> {
            requests += cursor to query.categoryId
            val chatPost = post("chat-post", chat)
            if (query.categoryId == chat.id) return Result.success(GithubDiscussionPage("repo", listOf(chatPost), null))
            val index = cursor?.toInt() ?: 0
            val unrelated = post("off-topic", development)
            val posts = if (index == 3) listOf(post("plugin-post", plugin), unrelated, chatPost) else listOf(unrelated)
            return Result.success(GithubDiscussionPage("repo", posts, (index + 1).toString()))
        }

        private fun post(id: String, category: GithubDiscussionCategory) = GithubDiscussion(
            id = id, number = 1, title = id, body = "", url = "", author = "fixture",
            category = category, comments = 0, answered = false,
        )
    }

    private class RenamingCategoryRepository : GithubDiscussionsRepository by GraphQlGithubDiscussionsRepository(
        token = { null },
        transport = GithubHttpTransport { _, _, _ -> error("Unexpected network request") },
    ) {
        var categoryName = "原分类名"
        var pauseSearch = false
        var cancelledSearch = false
        val requests = mutableListOf<Pair<String?, String?>>()

        override suspend fun categories(owner: String, name: String) =
            Result.success(listOf(GithubDiscussionCategory("category", categoryName, false)))

        override suspend fun list(owner: String, name: String, cursor: String?, query: DiscussionQuery): Result<GithubDiscussionPage> {
            requests += query.categoryName to cursor
            if (pauseSearch) {
                try {
                    awaitCancellation()
                } finally {
                    cancelledSearch = true
                }
            }
            val next = query.categoryName?.takeIf { cursor == null }?.let { "$it-cursor" }
            return Result.success(GithubDiscussionPage("repo", emptyList(), next))
        }
    }
}
