package com.xjtu.toolbox.media

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import java.io.File
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class DownloadManagementLayoutTest {
    @Test
    fun collapsedGroupCanBeSelectedAndSwipeRequiresConfirmation() {
        SwingUtilities.invokeAndWait {
            val first = DownloadedFile("讲义 A", "application/pdf", "fixture:a", 0)
            val second = first.copy(name = "讲义 B", uri = "fixture:b")
            val transcript = first.copy(name = "学期成绩", uri = "fixture:c", category = DownloadedFile.CATEGORY_TRANSCRIPT)
            val files = FixtureFiles(listOf(first, second, transcript))
            val scene = ImageComposeScene(390, 820, Density(1f)) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    DownloadManagerScreen(
                        host = EmptyTasks,
                        onBack = {},
                        dirInfo = DownloadDirInfo("fixture", emptyList()),
                        files = files,
                    )
                }
            }
            try {
                var time = 0L
                fun render() {
                    repeat(25) {
                        time += 16_000_000L
                        scene.render(time)
                    }
                }
                fun nodes() = scene.semanticsOwners.flatMap { descendants(it.rootSemanticsNode) }
                fun find(label: String) = nodes().firstOrNull { label in it.labels() }
                fun click(label: String) {
                    val action = nodes().firstNotNullOfOrNull { node ->
                        node.config.getOrNull(SemanticsActions.OnClick)?.action?.takeIf { label in node.labels() }
                    }
                    assertTrue(assertNotNull(action, "找不到可点击的「$label」").invoke())
                    render()
                }
                fun swipeFile() {
                    val y = assertNotNull(find(first.name)).boundsInRoot.center.y
                    val start = time / 1_000_000L
                    scene.sendPointerEvent(PointerEventType.Press, Offset(343f, y), timeMillis = start, type = PointerType.Touch)
                    for (step in 1..8) {
                        scene.sendPointerEvent(PointerEventType.Move, Offset(343f - 33f * step, y),
                            timeMillis = start + step * 24, type = PointerType.Touch)
                    }
                    scene.sendPointerEvent(PointerEventType.Release, Offset(79f, y),
                        timeMillis = start + 210, type = PointerType.Touch)
                    time += 210_000_000L
                    render()
                }

                render()
                assertNotNull(find(first.name))
                click("思源文件")
                assertFalse(first.name in nodes().flatMap { it.labels() })
                click("批量管理")
                click("全选思源文件")
                assertNotNull(find("已选 2 项"))
                click("思源文件")
                assertNotNull(find(first.name))
                assertNotNull(find("已选 2 项"))
                val screenshot = File("build/reports/layout/download-group-selection.png")
                screenshot.parentFile.mkdirs()
                screenshot.writeBytes(assertNotNull(scene.render(time).encodeToData()).bytes)
                click("取消全选思源文件")
                assertFalse("已选 2 项" in nodes().flatMap { it.labels() })
                click("取消清理")

                swipeFile()
                assertEquals(emptyList(), files.deleted)
                click("取消")
                assertNotNull(find(first.name))
                swipeFile()
                click("删除")
                assertEquals(listOf(first.uri), files.deleted)
                assertFalse(first.name in nodes().flatMap { it.labels() })
                assertNotNull(find(second.name))
                assertNotNull(find(transcript.name))
            } finally {
                scene.close()
            }
        }
    }

    private fun descendants(node: SemanticsNode): List<SemanticsNode> =
        listOf(node) + node.children.flatMap(::descendants)

    private fun SemanticsNode.labels() =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private class FixtureFiles(private var records: List<DownloadedFile>) : DownloadedFilesHost {
        val deleted = mutableListOf<String>()
        override suspend fun list() = records
        override fun open(record: DownloadedFile) = Unit
        override suspend fun delete(record: DownloadedFile) {
            deleted += record.uri
            records = records.filterNot { it.uri == record.uri }
        }
    }

    private object EmptyTasks : DownloadsHost {
        override val videoDirPath = "fixture"
        override val changes = emptyFlow<Unit>()
        override suspend fun snapshot() = DownloadsSnapshot(emptyList(), DownloadStats(0, 0, 0))
        override suspend fun pauseDownload(taskId: Long) = Unit
        override suspend fun resumeDownload(taskId: Long) = Unit
        override suspend fun cancelDownload(taskId: Long) = Unit
        override suspend fun deleteTask(taskId: Long, deleteFile: Boolean) = Unit
        override suspend fun pauseAll() = Unit
        override suspend fun resumeAll() = Unit
        override suspend fun cancelAll() = Unit
    }
}
