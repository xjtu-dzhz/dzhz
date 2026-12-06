package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.account.AccountActivation
import com.xjtu.toolbox.growth.GrowthApplication
import com.xjtu.toolbox.growth.GrowthBusinessType
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.plugin.api.PluginSchoolServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.util.UUID

internal class PluginSchoolFailure(val reason: String) : Exception(reason)

/** Testable boundary for account activation, endpoint validation and late-response rejection. */
internal class PluginSchoolGateway(
    private val capture: () -> AccountActivation?,
    private val current: (AccountActivation) -> Boolean,
    private val active: () -> Boolean,
    private val mainThread: () -> Boolean,
    private val request: suspend (AccountActivation, String, JsonObject) -> String,
    private val open: suspend (AccountActivation, String) -> Boolean,
    private val accounts: () -> Boolean,
) : PluginSchoolServices {
    private data class Session(val activation: AccountActivation, val token: String)
    @Volatile private var held: Session? = null

    override fun schoolSession(): String = answer {
        background()
        checkActive()
        val activation = capture() ?: throw PluginSchoolFailure("not_logged_in")
        val session = synchronized(this) {
            held?.takeIf { it.activation == activation }
                ?: Session(activation, UUID.randomUUID().toString()).also { held = it }
        }
        checkSession(session.token)
        buildJsonObject { put("token", session.token) }
    }

    override fun isSchoolSessionCurrent(token: String): Boolean =
        held?.let { token.isNotBlank() && it.token == token && active() && current(it.activation) } == true

    override fun requestSchoolPortal(token: String, path: String, dataJson: String): String = answer {
        background()
        val activation = checkSession(token)
        val data = pluginGrowthPortalArguments(path, dataJson)
        val body = runBlocking { request(activation, path, data) }
        checkSession(token)
        buildJsonObject { put("body", body) }
    }

    override fun openSchoolService(token: String, applicationId: String): String = answer {
        background()
        val activation = checkSession(token)
        if (applicationId.isBlank() || applicationId.length > 256) throw PluginSchoolFailure("not_allowed")
        val opened = runBlocking { open(activation, applicationId) }
        checkSession(token)
        if (!opened) throw PluginSchoolFailure("navigation_unavailable")
        buildJsonObject {}
    }

    override fun openSchoolAccounts(): Boolean = mainThread() && active() && accounts()

    private fun checkSession(token: String): AccountActivation {
        checkActive()
        val session = held?.takeIf { it.token == token && token.isNotBlank() }
            ?: throw PluginSchoolFailure("account_changed")
        if (!current(session.activation)) throw PluginSchoolFailure("account_changed")
        return session.activation
    }

    private fun checkActive() {
        if (!active()) throw PluginSchoolFailure("plugin_unavailable")
    }

    private fun background() {
        if (mainThread()) throw PluginSchoolFailure("main_thread")
    }

    private fun answer(block: () -> JsonObject): String = try {
        val result = block()
        buildJsonObject { put("ok", true); result.forEach { (key, value) -> put(key, value) } }.toString()
    } catch (e: CancellationException) {
        throw e
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw e
    } catch (e: Exception) {
        buildJsonObject {
            put("ok", false)
            put("error", (e as? PluginSchoolFailure)?.reason ?: "request_failed")
        }.toString()
    }
}

internal fun pluginGrowthPortalArguments(path: String, raw: String): JsonObject {
    if (raw.length > 8192) throw PluginSchoolFailure("not_allowed")
    val data = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: throw PluginSchoolFailure("not_allowed")
    val valid = when (path) {
        "modules/xszm/getFzxx.do", "modules/xszm/getCyfw.do" -> data.isEmpty()
        "modules/xszm/getFxYy.do" -> data.keys == setOf("FZDM") &&
            (data["FZDM"] as? JsonPrimitive)?.let { it.isString && it.content.isNotBlank() && it.content.length <= 128 } == true
        else -> false
    }
    if (!valid) throw PluginSchoolFailure("not_allowed")
    return data
}

/** Selection follows a fresh school directory, never an arbitrary route or URL from the plugin. */
internal fun pluginGrowthServiceRoute(application: GrowthApplication): AppRoute = when (application.serviceKey) {
    "jjrlfxapp" -> AppRoute.HolidayRegistration
    "xwzsappxjtu" -> AppRoute.OffCampusHousing
    "publicspace" -> AppRoute.GrowthBusiness("publicspace")
    else -> GrowthBusinessType.entries.firstOrNull { it.appName == application.serviceKey }
        ?.let { AppRoute.GrowthBusiness(it.appName) }
        ?: AppRoute.Browser(application.launchUrl, bare = true)
}
