package com.xjtu.toolbox.l10n

import com.xjtu.toolbox.harmony.Host

private var system = ResolvedLanguage.ZH_CN
private var lastSyncedTag: String? = null

internal fun updateSystemLanguage(tag: String) {
    val resolved = ResolvedLanguage.fromLanguageTag(tag)
    if (resolved == system) return
    system = resolved
    AppLocale.notifySystemLocaleChanged()
}

internal fun resetSyncedPlatformLanguage() {
    lastSyncedTag = null
}

internal fun appPreferredLanguageTag(language: AppLanguage): String = when (language) {
    AppLanguage.SYSTEM -> "default"
    AppLanguage.ZH_CN -> "zh-Hans"
    AppLanguage.EN -> "en"
}

actual fun systemLanguage(): ResolvedLanguage = system

actual fun syncPlatformLanguage(language: AppLanguage) {
    val tag = appPreferredLanguageTag(language)
    if (tag == lastSyncedTag) return
    lastSyncedTag = tag
    Host.post("deviceAppLanguage", tag)
}
