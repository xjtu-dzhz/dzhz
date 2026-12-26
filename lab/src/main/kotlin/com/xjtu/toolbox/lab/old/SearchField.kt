package com.xjtu.toolbox.lab.old

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.glass.coui.SearchBar
import com.xjtu.toolbox.ui.glass.coui.couiBackdrop
import com.xjtu.toolbox.ui.glass.coui.rememberCouiBackdrop
import com.xjtu.toolbox.ui.glass.coui.rememberCouiSearchBarState
import com.xjtu.toolbox.ui.glass.couiSource
import com.xjtu.toolbox.ui.components.LocalWallpaperBackdrop
import com.xjtu.toolbox.ui.skin.AppSkins
import com.xjtu.toolbox.ui.skin.LocalSkinTone
import com.xjtu.toolbox.ui.skin.drawSkinArt
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 页面里的搜索框，和学辅那条是同一个：COUI 的搜索胶囊，一直是能输入的样子，输了字右边出清空叉。
 * 用着主题时，点进去描边亮起、小装饰从上沿冒出来。
 */
@Composable
internal fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "搜索",
    onSearch: (String) -> Unit = {},
) {
    val tone = LocalSkinTone.current
    val perch = AppSkins.current?.perch
    var focused by remember { mutableStateOf(false) }
    val rise by animateFloatAsState(if (focused && tone != null) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 520f), label = "searchPerch")
    val backdrop = rememberCouiBackdrop(parent = LocalWallpaperBackdrop.current.couiSource(), sampleOnly = true)
    val state = rememberCouiSearchBarState(expanded = true)
    Box(modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }) {
        // 玻璃要采到一块不透明的底：这层只给它采，不画上屏
        Box(Modifier.matchParentSize().couiBackdrop(backdrop).background(MiuixTheme.colorScheme.surface))
        SearchBar(
            // 上下留一圈给投影
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).then(
                if (tone == null) Modifier else Modifier.drawWithContent {
                    if (perch != null && rise > 0f) {
                        val w = 38.dp.toPx()
                        val h = w / perch.aspect
                        clipRect(left = 0f, top = -h * 1.4f, right = size.width, bottom = 1.dp.toPx()) {
                            this@drawWithContent.drawSkinArt(perch, Offset(34.dp.toPx(), h * (1f - rise) - h + 1.dp.toPx()), w)
                        }
                    }
                    drawContent()
                    if (rise > 0f) {
                        val stroke = 1.6.dp.toPx()
                        drawRoundRect(
                            tone.accent, Offset(stroke / 2f, stroke / 2f), Size(size.width - stroke, size.height - stroke),
                            CornerRadius((size.height - stroke) / 2f), alpha = rise.coerceIn(0f, 1f), style = Stroke(stroke),
                        )
                    }
                },
            ),
            state = state,
            query = query,
            onQueryChange = onQueryChange,
            onExpandedChange = {},
            showCancel = false,
            // 进页面不弹键盘，点了才弹
            requestFocusOnExpand = false,
            placeholder = label,
            cancelText = "取消",
            clearDescription = "清空搜索",
            dark = LocalIsDarkTheme.current,
            backdrop = backdrop,
            onSearch = { onSearch(query) },
        )
    }
}
