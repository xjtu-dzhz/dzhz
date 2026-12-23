package com.xjtu.toolbox.agent

import android.content.Context
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.testing.ComposeTestApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 小岱的形象和站位原来直接存 SharedPreferences，搬到公共层后还要读得出来。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class)
class PidaiArchiveTest {
    private val context = RuntimeEnvironment.getApplication().also { initAndroidPlatform(it) }

    @Test
    fun `旧版存下的形象照样读出来`() {
        context.getSharedPreferences("pidai_appearance", Context.MODE_PRIVATE).edit()
            .putString("character", "clawd").putBoolean("plain", true).putString("persona_clawd", "少说两句").commit()
        PidaiAppearanceHost.load()
        assertEquals("clawd", PidaiAppearanceHost.cast?.id)
        assertTrue(PidaiAppearanceHost.plain)
        assertEquals("少说两句", PidaiAppearanceHost.persona("clawd"))
        PidaiAppearanceHost.set(character = CLASSIC_ID)
        PidaiAppearanceHost.setPlain(false)
    }

    @Test
    fun `旧版按浮点数存的停靠高度读出来是同一个值`() {
        context.getSharedPreferences("pidai_orb", Context.MODE_PRIVATE).edit()
            .putInt("side", -1).putFloat("y", 0.42f).putStringSet("hinted", setOf("校园卡")).commit()
        val prefs = keyValueStore("pidai_orb")
        assertEquals(0.42f, prefs.getString("y")?.toFloatOrNull())
        assertEquals(-1, prefs.getInt("side", 1))
        assertEquals(setOf("校园卡"), prefs.getStringSet("hinted"))
    }
}
