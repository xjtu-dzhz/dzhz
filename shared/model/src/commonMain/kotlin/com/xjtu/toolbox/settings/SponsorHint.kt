package com.xjtu.toolbox.settings

import com.xjtu.toolbox.platform.keyValueStore

/** 「投喂小岱」在「我的」里只出现一次，之后只在设置里。 */
object SponsorHint {
    private const val KEY_SEEN = "seen"
    private val store by lazy { keyValueStore("sponsor_hint") }

    var seen: Boolean
        get() = store.getBoolean(KEY_SEEN, false)
        set(value) = store.putBoolean(KEY_SEEN, value)

    private var open = false

    /** 从「我的」点过来：进设置后直接打开投喂面板。 */
    fun requestOpen() { open = true }

    /** 有没有要打开的；取一次就清掉。 */
    fun takeOpen(): Boolean = open.also { open = false }
}
