package com.xjtu.toolbox.l10n

import com.xjtu.toolbox.harmony.Host
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private var system = ResolvedLanguage.ZH_CN
private val languageSyncScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
private var lastSyncedTag: String? = null
private var inFlightTag: String? = null
private var inFlightJob: Job? = null
private var syncGeneration: Long = 0L

internal fun updateSystemLanguage(tag: String) {
    val resolved = ResolvedLanguage.fromLanguageTag(tag)
    if (resolved == system) return
    system = resolved
    AppLocale.notifySystemLocaleChanged()
}

internal fun resetSyncedPlatformLanguage() {
    syncGeneration++
    lastSyncedTag = null
    inFlightTag = null
    inFlightJob?.cancel()
    inFlightJob = null
}

internal fun appPreferredLanguageTag(language: AppLanguage): String = when (language) {
    AppLanguage.SYSTEM -> "default"
    AppLanguage.ZH_CN -> "zh-Hans"
    AppLanguage.EN -> "en"
}

actual fun systemLanguage(): ResolvedLanguage = system

actual fun syncPlatformLanguage(language: AppLanguage) {
    val tag = appPreferredLanguageTag(language)
    if (tag == inFlightTag || (inFlightTag == null && tag == lastSyncedTag)) return
    if (inFlightJob != null) {
        // The cancelled request may already have reached ArkTS; require a fresh confirmation.
        inFlightJob?.cancel()
        lastSyncedTag = null
    }
    val generation = ++syncGeneration
    inFlightTag = tag
    inFlightJob = languageSyncScope.launch {
        val ok = try {
            Host.call("deviceAppLanguage", tag) == "ok"
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            false
        }
        if (generation != syncGeneration) return@launch
        inFlightTag = null
        inFlightJob = null
        if (ok) {
            lastSyncedTag = tag
        }
    }
}
