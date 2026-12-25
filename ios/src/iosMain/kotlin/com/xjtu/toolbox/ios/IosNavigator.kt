package com.xjtu.toolbox.ios

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.xjtu.toolbox.nav.AppRoute

/** 打开着的一页。ViewModel 跟着它走，退回上一页时内容还在。 */
@Stable
internal class IosPageEntry(val id: Int, val target: IosTarget) : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/**
 * 页面栈：底栏每一格是一条自己的栈底，打开功能就往上压。换账号时外壳会丢掉整个对象重建。
 * 等公共手机外壳（#1186）进来后换成它的导航。
 */
@Stable
internal class IosNavigator(start: IosTarget, private val isTab: (IosTarget) -> Boolean) {
    private var nextId = 0
    private val roots = mutableStateMapOf<IosTarget, IosPageEntry>()
    private val stack = mutableStateListOf<IosPageEntry>()
    private var root by mutableStateOf(rootOf(start))

    /** 这次换页是返回：转场方向反过来。 */
    var returning by mutableStateOf(false)
        private set

    /** 有一页没经过画面就被丢掉了，外壳借此删掉替它存的滚动位置等。 */
    var onDropped: (IosPageEntry) -> Unit = {}

    val current: IosPageEntry get() = stack.lastOrNull() ?: root
    val rootTarget: IosTarget get() = root.target
    val canGoBack: Boolean get() = stack.isNotEmpty() || root.target != HOME

    private fun entry(target: IosTarget) = IosPageEntry(nextId++, target)
    private fun rootOf(target: IosTarget) = roots.getOrPut(target) { entry(target) }

    fun open(target: IosTarget) {
        if (isTab(target)) {
            select(target)
        } else if (current.target != target) {
            returning = false
            stack += entry(target)
        }
    }

    fun open(route: AppRoute) = open(IosTarget.App(route))

    /** 点底栏：回到那一格的栈底。 */
    fun select(target: IosTarget) {
        returning = false
        // 最上面那页还画着，等它离开画面时由外壳清；压在中间的早就不在画面上了，这里不清就一直占着（比如网页）
        stack.dropLast(1).forEach {
            it.viewModelStore.clear()
            onDropped(it)
        }
        stack.clear()
        root = rootOf(target)
    }

    fun back() {
        returning = true
        when {
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            root.target != HOME -> root = rootOf(HOME)
        }
    }

    /** 转场时上一页还要画一会儿，所以按目标找回它的那一份；找不到就是当前页。 */
    fun entryFor(target: IosTarget): IosPageEntry =
        stack.lastOrNull { it.target == target } ?: root.takeIf { it.target == target } ?: roots[target] ?: current

    fun holds(entry: IosPageEntry): Boolean = entry in stack || roots.values.any { it === entry }

    /** 底栏上的页一直留着；登录失效要重来时先丢掉旧的，不然重新打开的还是那份失效的内容。 */
    fun forget(route: AppRoute) {
        val target = IosTarget.App(route)
        if (root.target == target) return
        roots.remove(target)?.let {
            it.viewModelStore.clear()
            onDropped(it)
        }
    }

    /** 底栏改过之后，不在栏上的那几格不用再留着。 */
    fun dropMissingTabs() {
        if (!isTab(root.target)) select(HOME)
        roots.keys.filterNot { isTab(it) || it == root.target }.forEach { roots.remove(it)?.viewModelStore?.clear() }
    }

    fun clear() {
        (stack + roots.values).forEach { it.viewModelStore.clear() }
    }

    private companion object {
        val HOME = IosTarget.App(AppRoute.Main)
    }
}
