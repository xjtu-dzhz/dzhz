package com.xjtu.toolbox.telemetry

import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.util.campusDateTimeOf
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val telemetryJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

private const val KEY_CONSENT = "consent"
private const val KEY_INSTALL_ID = "install_id"
private const val KEY_EVENTS = "events"
private const val KEY_LAST_QUEUED_DAY = "last_queued_day"
private const val KEY_PENDING_FORGETS = "pending_forgets"
private const val KEY_PREVIOUS_VERSION = "previous_version"
private const val MAX_VERSION_LENGTH = 64
private const val MAX_PENDING_EVENTS = 500
private val INSTALL_ID_RE = Regex("^[0-9a-f]{32}$")
private val EVENT_ID_RE = Regex("^[0-9a-f]{32}$")

/** 独立随机 128 位标识（十六进制 32 位）；不是 ANDROID_ID、不是反馈用的 anonId。 */
@OptIn(ExperimentalUuidApi::class)
internal fun randomTelemetryId(): String = Uuid.random().toHexString()

/** 事件发生时刻对应的北京时间自然日，与服务端统计口径一致。 */
internal fun beijingTelemetryDay(epochMs: Long): String = campusDateTimeOf(epochMs).date.toString()

/**
 * 遥测在本机的全部状态：是否允许正常统计、匿名安装 ID、未发送事件队列、旧版遗留的删除请求。 // l10n-ignore
 *
 * 存在单独的 `telemetry` 存储中（[NAME]），云备份和设备迁移规则必须排除它。
 * 安装 ID 在允许和暂不开启之间保持不变：
 * - 允许：只排入每自然日一条 app_active；
 * - 暂不开启/关闭：丢弃未发的活跃事件，改为排队一条 opt_out，停止活跃与版本统计；
 * - 之后重新开启：沿用同一 ID 排入 app_active，由服务端把状态从 declined 转回 active。
 */
class TelemetryStore(
    private val prefs: KeyValueStore,
    private val newId: () -> String = { randomTelemetryId() },
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    fun consent(): TelemetryConsent? = TelemetryConsent.parse(prefs.getString(KEY_CONSENT))

    fun isEnabled(): Boolean = consent() == TelemetryConsent.ENABLED

    /** 鸿蒙旧版存的带连字符，去掉后仍是同一个。 */
    fun installId(): String? = prefs.getString(KEY_INSTALL_ID)?.replace("-", "")?.takeIf { INSTALL_ID_RE.matches(it) }

    /** 还没报上去的「更新前的版本」，见 [notePreviousVersion]。 */
    fun previousVersion(): String? = prefs.getString(KEY_PREVIOUS_VERSION)

    /**
     * 更新后第一次启动时记下从哪个版本来的，随下一条活跃上报。[previous] 是上次运行的版本，全新安装为 null。
     * 没报上去又更新了的，留最早那个；又装回那个版本的就不算更新过。选了暂不开启就不留。
     */
    fun notePreviousVersion(previous: String?, current: String) {
        if (previousVersion() == current) return clearPreviousVersion()
        val name = previous?.trim().orEmpty()
        if (name.isEmpty() || name == current || name.length > MAX_VERSION_LENGTH) return
        if (consent() == TelemetryConsent.DISABLED || previousVersion() != null) return
        prefs.putString(KEY_PREVIOUS_VERSION, name)
    }

    fun clearPreviousVersion() = prefs.remove(KEY_PREVIOUS_VERSION)

    fun pendingForgets(): Set<String> =
        prefs.getStringSet(KEY_PENDING_FORGETS).orEmpty().filter { INSTALL_ID_RE.matches(it) }.toSet()

    fun pendingEvents(): List<TelemetryEvent> {
        val raw = prefs.getString(KEY_EVENTS) ?: return emptyList()
        return runCatching {
            telemetryJson.decodeFromString<List<TelemetryEvent>>(raw).filter { EVENT_ID_RE.matches(it.id) }
        }.getOrElse {
            // 损坏的队列不应反复阻断当天的新事件。
            prefs.remove(KEY_EVENTS)
            prefs.remove(KEY_LAST_QUEUED_DAY)
            emptyList()
        }
    }

    /**
     * 允许统计或重新开启：已有安装 ID 必须沿用，不能把同一人重新算成一个新安装。
     * 首次允许才生成随机 ID；未发送的 opt_out 和旧活跃事件一并作废，从当前这次允许重新开始。
     */
    fun enable() {
        if (isEnabled() && installId() != null) return
        val id = installId() ?: newId().also {
            require(INSTALL_ID_RE.matches(it)) { "遥测安装 ID 格式不合法" } // l10n-ignore
        }
        prefs.putStringDurably(KEY_EVENTS, null)
        prefs.putStringDurably(KEY_LAST_QUEUED_DAY, null)
        prefs.putStringDurably(KEY_INSTALL_ID, id)
        // 选择最后写：前面哪一步没写成，都当作还没选过
        prefs.putStringDurably(KEY_CONSENT, TelemetryConsent.ENABLED.wireValue)
    }

    /**
     * 首次暂不开启或从开启切到暂不开启。
     *
     * - 生成/沿用独立随机安装 ID 并保留在本机，后续重新开启必须复用；
     * - 丢弃所有未发送的 app_active，绝不在拒绝后补发活跃；
     * - 只排队一条 opt_out，带当前版本/渠道的随机事件 ID，服务端据此计当前暂不开启人数；
     * - 已处于暂不开启（旧版未上报或本次请求尚未成功）时保持原队列，不重复重建/刷新事件。
     *
     * 说明：这里不再调用彻底删除接口；用户主动暂不开启需要保留匿名 ID 来区分并计数这个人。
     */
    fun recordDeclined(
        occurredAtMs: Long = now(),
        eventId: String = randomTelemetryId(),
    ): Boolean {
        if (consent() == TelemetryConsent.DISABLED && installId() != null) return false
        require(EVENT_ID_RE.matches(eventId)) { "遥测事件 ID 格式不合法" } // l10n-ignore
        val id = installId() ?: newId().also {
            require(INSTALL_ID_RE.matches(it)) { "遥测安装 ID 格式不合法" } // l10n-ignore
        }
        val event = TelemetryEvent(
            id = eventId,
            name = TELEMETRY_EVENT_OPT_OUT,
            occurredAt = Instant.fromEpochMilliseconds(occurredAtMs).toString(),
        )
        prefs.putStringDurably(KEY_INSTALL_ID, id)
        prefs.putStringDurably(KEY_EVENTS, telemetryJson.encodeToString(listOf(event)))
        prefs.putStringDurably(KEY_CONSENT, TelemetryConsent.DISABLED.wireValue)
        prefs.putStringDurably(KEY_LAST_QUEUED_DAY, null)
        clearPreviousVersion()
        return true
    }

    /**
     * 每个北京时间自然日只排入一条 app_active；应用切到后台再回来不会重复排队。
     * 返回 true 表示本次确实排入了一条新事件。
     */
    fun enqueueDailyActive(
        occurredAtMs: Long = now(),
        eventId: String = randomTelemetryId(),
    ): Boolean {
        if (!isEnabled() || installId() == null) return false
        require(EVENT_ID_RE.matches(eventId)) { "遥测事件 ID 格式不合法" } // l10n-ignore
        val day = beijingTelemetryDay(occurredAtMs)
        if (prefs.getString(KEY_LAST_QUEUED_DAY) == day) return false
        val event = TelemetryEvent(
            id = eventId,
            name = TELEMETRY_EVENT_APP_ACTIVE,
            occurredAt = Instant.fromEpochMilliseconds(occurredAtMs).toString(),
        )
        val next = (pendingEvents() + event).takeLast(MAX_PENDING_EVENTS)
        prefs.putStringDurably(KEY_EVENTS, telemetryJson.encodeToString(next))
        prefs.putStringDurably(KEY_LAST_QUEUED_DAY, day)
        return true
    }

    /** 只有服务端确认接收后才移除对应事件；保留发送期间新排入的事件。 */
    fun removeEvents(ids: Set<String>) {
        if (ids.isEmpty()) return
        val remaining = pendingEvents().filterNot { it.id in ids }
        prefs.putStringDurably(KEY_EVENTS, remaining.takeIf { it.isNotEmpty() }?.let { telemetryJson.encodeToString(it) })
    }

    fun clearPendingForget(id: String) {
        val remaining = pendingForgets() - id
        if (remaining.isEmpty()) prefs.remove(KEY_PENDING_FORGETS) else prefs.putStringSet(KEY_PENDING_FORGETS, remaining)
    }

    companion object {
        const val NAME = "telemetry"
    }
}
