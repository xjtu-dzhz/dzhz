package com.xjtu.toolbox.ui.overlay

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.LocalPageVisible
import com.xjtu.toolbox.ui.components.PageSignal
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.basic.Text

class AboveOverlaysTest {
    private var bar = 0
    private var sheet = 0
    private var page = 0
    private var visible by mutableStateOf(true)

    /** 面板开着时：提示条、面板里的按钮都点得到，都不会落到页面上。 */
    @Test
    fun noticeAndSheetBothTakeTouches() = InputScene.run(InputProfile.Touch, {
        OverlayHost {
            Box(Modifier.fillMaxSize().clickable { page++ })
            AboveOverlays { Text("提示", Modifier.align(Alignment.TopCenter).clickable { bar++ }) }
            RoundSheet(true, {}, title = "标题") {
                Text("第一段", Modifier.fillMaxWidth().height(60.dp).clickable { sheet++ })
                Text("第二段", Modifier.fillMaxWidth().height(60.dp))
            }
        }
    }) {
        advance(900)
        tap(assertNotNull(find("提示")))
        assertEquals(Triple(1, 0, 0), Triple(bar, sheet, page))
        tap(assertNotNull(find("第一段")))
        assertEquals(Triple(1, 1, 0), Triple(bar, sheet, page))
        // 几段内容竖着排，不叠在一起
        assertTrue(assertNotNull(find("第二段")).y - assertNotNull(find("第一段")).y >= 55f)
    }

    /** 底部面板不让提醒等着，对话框要让它等。 */
    @Test
    fun onlyDialogsHoldNotices() {
        var host: OverlayHostState? = null
        var dialog by mutableStateOf(false)
        InputScene.run(InputProfile.Touch, {
            OverlayHost {
                host = rememberOverlayHost()
                RoundSheet(true, {}) { Text("内容") }
                RoundDialog(dialog, {}, title = "对话框") {}
            }
        }) {
            advance(600)
            assertTrue(host!!.blocking)
            assertFalse(host!!.coversNotices)
            dialog = true
            advance(600)
            assertTrue(host!!.coversNotices)
        }
    }

    /** 所在页面被切走：面板跟着不见，切回来还在。 */
    @Test
    fun sheetFollowsItsPage() = InputScene.run(InputProfile.Touch, {
        OverlayHost {
            CompositionLocalProvider(LocalPageVisible provides PageSignal { visible }) { RoundSheet(true, {}) { Text("内容") } }
        }
    }) {
        advance(900)
        assertNotNull(find("内容"))
        visible = false
        advance(200)
        assertNull(find("内容"))
        visible = true
        advance(200)
        assertNotNull(find("内容"))
    }

    private fun InputScene.tap(at: Offset) {
        touchDown(at)
        touchUp(at)
        advance(300)
    }
}
