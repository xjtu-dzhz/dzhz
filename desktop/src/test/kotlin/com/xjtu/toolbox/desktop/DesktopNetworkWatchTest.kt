package com.xjtu.toolbox.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopNetworkWatchTest {
    private var now = setOf("wlan0/10.0.0.2")
    private var changes = 0
    private var undecided = false
    private val watch = DesktopNetworkWatch({ now }, { undecided }) { changes++ }

    @Test
    fun `新地址稳定下来才算换了网络，只报一次`() {
        watch.check()
        now = setOf("wlan0/192.168.1.5")
        watch.check()
        assertEquals(0, changes)
        watch.check()
        watch.check()
        assertEquals(1, changes)
    }

    @Test
    fun `连着网却没判出来时隔一会儿再判，判出来就停`() {
        watch.check()
        undecided = true
        repeat(2) { watch.check() }
        assertEquals(0, changes)
        watch.check()
        assertEquals(1, changes)
        undecided = false
        repeat(5) { watch.check() }
        assertEquals(1, changes)
    }

    @Test
    fun `断网再连回原来的网络不重判`() {
        watch.check()
        val before = now
        now = emptySet()
        repeat(3) { watch.check() }
        now = before
        repeat(3) { watch.check() }
        assertEquals(0, changes)
    }
}
