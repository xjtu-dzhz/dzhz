package com.xjtu.toolbox.agent

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.nowOnCampus

/** 没接本机课表、考试这些数据的端：戳小岱只说闲话池里按时令挑的句子。 */
open class PidaiChatterEnv : PidaiStageEnv {
    private val prefs = keyValueStore("pidai_proactive")
    private var recent = emptyList<String>()

    override fun pokeLine(): String? {
        // 头一回戳它，先透露连戳有彩蛋，之后不再说
        if (!prefs.getBoolean(COMBO_HINT, false)) {
            prefs.putBoolean(COMBO_HINT, true)
            return "悄悄告诉你：连戳我三下有彩蛋"
        }
        repeat(6) {
            val line = ChatterPool.pick(nowOnCampus(), recent, null, null) ?: return null
            // 介绍手机 App 功能的句子不在这里说
            if (line.id.startsWith("app_")) return@repeat
            recent = (listOf(line.id) + recent).distinct().take(12)
            ChatterPool.reportShown(line)
            return line.text
        }
        return null
    }

    private companion object {
        const val COMBO_HINT = "combo_hint_shown"
    }
}
