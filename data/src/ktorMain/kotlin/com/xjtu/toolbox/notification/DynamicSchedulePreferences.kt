package com.xjtu.toolbox.notification

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.withFreshSnapshot

const val DYNAMIC_SCHEDULE_NOTIFICATION_ID = 3206

class DynamicSchedulePreferences {
    companion object {
        const val STORE_NAME = "dynamic_schedule_notification"
        const val ENABLED_KEY = "enabled"
        const val WALK_HINT_KEY = "walk_hint"
        const val DEFAULT_ENABLED = false
        const val DEFAULT_WALK_HINT = true
    }

    private val store = keyValueStore(STORE_NAME)

    var enabled: Boolean
        get() = store.getBoolean(ENABLED_KEY, DEFAULT_ENABLED)
        set(value) = store.putBoolean(ENABLED_KEY, value)

    var walkHint: Boolean
        get() = store.getBoolean(WALK_HINT_KEY, DEFAULT_WALK_HINT)
        set(value) = store.putBoolean(WALK_HINT_KEY, value)
}

class BulletinQuietPreferences {
    private val store = keyValueStore("bulletin_quiet")

    var enabled: Boolean
        get() = store.withFreshSnapshot { store.getBoolean("enabled", false) }
        set(value) = store.withFreshSnapshot { store.putBoolean("enabled", value) }
}
