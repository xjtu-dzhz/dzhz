package com.xjtu.toolbox.sharedview

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.ReusableComposeNode
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.xjtu.toolbox.testing.ComposeTestApplication
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #1567：循环里画了内容再提前返回，后面的容器子项个数又变了，Compose Runtime 1.13 会数错子节点，
 * 插入时越界，或者排出错的结果。没有构建期补丁（build-logic 的 ComposeNodeCountPatch）时这里会失败。
 *
 * 直接在 Runtime 上搭一棵小树：三项各有三种状态，两两切换，结果要和从头组合的一样。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class)
class NodeCountPatchTest {
    @Test
    fun earlyReturnAfterContainerKeepsNodeCount() = assertSwitchesCleanly { states ->
        Group("list") {
            states.forEach { state ->
                if (state == 0) {
                    Group("narrow") {}
                    return@forEach
                }
                Group("row") {
                    Leaf("a")
                    Leaf("b")
                    if (state == 2) Leaf("c")
                }
            }
        }
    }

    @Test
    fun earlyReturnAfterLeafKeepsNodeCount() = assertSwitchesCleanly { states ->
        Group("list") {
            states.forEach { state ->
                if (state == 0) {
                    Leaf("space")
                    return@forEach
                }
                Group("row") {
                    if (state == 2) {
                        Leaf("a")
                        Leaf("b")
                    } else {
                        Leaf("ab")
                    }
                }
            }
        }
    }

    private fun assertSwitchesCleanly(content: @Composable (List<Int>) -> Unit) {
        val all = (0..2).flatMap { a -> (0..2).flatMap { b -> (0..2).map { c -> listOf(a, b, c) } } }
        val expected = all.associateWith { compose(content, it, it) }
        for (from in all) for (to in all) {
            assertEquals("$from -> $to", expected[to], compose(content, from, to))
        }
    }

    /** 先按 [from] 组合，再换成 [to] 重组，返回最后的树。 */
    private fun compose(content: @Composable (List<Int>) -> Unit, from: List<Int>, to: List<Int>): String = runBlocking {
        val clock = BroadcastFrameClock()
        var failure: Throwable? = null
        val scope = CoroutineScope(
            Dispatchers.Unconfined + clock + SupervisorJob() + CoroutineExceptionHandler { _, e -> failure = e },
        )
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val root = Node("root")
        val states = mutableStateOf(from)
        try {
            Composition(NodeApplier(root), recomposer).setContent { content(states.value) }
            states.value = to
            Snapshot.sendApplyNotifications()
            var frame = 0L
            while (recomposer.hasPendingWork && failure == null) {
                check(frame < 20) { "$from -> $to 重组停不下来" }
                clock.sendFrame(++frame * 16_000_000)
                yield()
            }
            failure?.let { throw AssertionError("$from -> $to 重组时崩溃（#1567）", it) }
            root.toString()
        } finally {
            recomposer.cancel()
            scope.cancel()
        }
    }
}

private class Node(val name: String) {
    val children = mutableListOf<Node>()
    override fun toString(): String = name + children
}

private class NodeApplier(root: Node) : AbstractApplier<Node>(root) {
    override fun insertTopDown(index: Int, instance: Node) = Unit
    override fun insertBottomUp(index: Int, instance: Node) = current.children.add(index, instance)
    override fun remove(index: Int, count: Int) = current.children.remove(index, count)
    override fun move(from: Int, to: Int, count: Int) = current.children.move(from, to, count)
    override fun onClear() = root.children.clear()
}

/** 和 Box、Column 一样是内联的：问题只出在内联容器上。 */
@Composable
private inline fun Group(name: String, content: @Composable () -> Unit) =
    ReusableComposeNode<Node, NodeApplier>({ Node(name) }, {}) { content() }

@Composable
private fun Leaf(name: String) = ReusableComposeNode<Node, NodeApplier>({ Node(name) }, {})
