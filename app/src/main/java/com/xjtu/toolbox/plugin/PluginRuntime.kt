package com.xjtu.toolbox.plugin

import android.os.Build
import com.xjtu.toolbox.agent.AgentWidget
import kotlinx.serialization.builtins.ListSerializer
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import androidx.core.app.NotificationCompat
import com.xjtu.toolbox.util.AppJson
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.xjtu.toolbox.BuildConfig
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.agent.AgentHost
import com.xjtu.toolbox.agent.AgentToolRegistry
import com.xjtu.toolbox.agent.AgentTools
import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.auth.ProcessLoginState
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.hello.HelloProfileStore
import com.xjtu.toolbox.plugin.api.PluginContext
import com.xjtu.toolbox.plugin.api.PluginSchoolServices
import com.xjtu.toolbox.account.AccountActivation
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.growth.GROWTH_PORTAL_BASE
import com.xjtu.toolbox.growth.GROWTH_PORTAL_INDEX
import com.xjtu.toolbox.growth.GrowthPortalApi
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.readLimitedBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.zip.ZipFile

/**
 * 一个插件实例的宿主上下文。
 *
 * 只把"只读学校取数"做成显式 API：登录、MFA、WebVPN、缓存、限流全部复用
 * [AgentToolRegistry]，不把 cookie / SiteSession 交给插件。写类工具不在白名单里。
 */
internal class PluginRuntime(
    private val appContext: Context,
    override val pluginId: String,
    private val loginState: AppLoginState,
    private val apkFile: File,
    /** 插件包解压后的目录（`files/plugins/<id>/<versionCode>`），[openPackageFile] 从这里读。 */
    private val packageDir: File,
    private val isActive: () -> Boolean,
) : PluginContext, PluginSchoolServices {

    @Volatile override var isDarkTheme: Boolean = false
    @Volatile override var primaryColor: Int = 0

    override val appVersionCode: Int get() = BuildConfig.VERSION_CODE
    override val applicationContext: Context get() = appContext

    private val mainHandler = Handler(Looper.getMainLooper())
    private val registryLock = Any()
    private var cachedAccount: String? = null
    private var cachedRegistry: AgentTools? = null
    @Volatile var schoolNavigator: ((AppRoute) -> Unit)? = null

    private val school by lazy {
        val accounts = ProcessLoginState.get(appContext).accountManager
        PluginSchoolGateway(
            capture = { accounts.withCommittedAccount { _, activation -> activation } },
            current = ::currentSchoolAccount,
            active = isActive,
            mainThread = { Looper.myLooper() == Looper.getMainLooper() },
            request = { activation, path, data ->
                checkSchoolAccount(activation)
                val site = loginState.sessionManager?.ensureSite("ss_growth", userInitiated = true)
                    ?: throw PluginSchoolFailure("not_logged_in")
                checkSchoolAccount(activation)
                val req = Request.Builder().url("$GROWTH_PORTAL_BASE/$path")
                    .header("Referer", GROWTH_PORTAL_INDEX).header("X-Requested-With", "XMLHttpRequest")
                    .post(FormBody.Builder().add("data", data.toString()).build()).build()
                site.executeWithReAuth(req, followRedirects = false).use { reply ->
                    val body = readLimitedBytes(reply.body.byteStream(), 1024 * 1024).toString(Charsets.UTF_8)
                    checkSchoolAccount(activation)
                    if (!reply.isSuccessful || site.isAuthFailureResponse(reply, body.take(8192))) {
                        throw PluginSchoolFailure("request_failed")
                    }
                    body
                }
            },
            open = { activation, id ->
                checkSchoolAccount(activation)
                val site = loginState.sessionManager?.ensureSite("ss_growth", userInitiated = true)
                    ?: throw PluginSchoolFailure("not_logged_in")
                checkSchoolAccount(activation)
                val application = GrowthPortalApi(site).directory().applications.firstOrNull { it.id == id }
                    ?: throw PluginSchoolFailure("service_unavailable")
                withContext(Dispatchers.Main) {
                    accounts.withActivation(activation) {
                        checkSchoolAccount(activation)
                        schoolNavigator?.let { navigate ->
                            navigate(pluginGrowthServiceRoute(application))
                            true
                        } ?: false
                    } ?: throw PluginSchoolFailure("account_changed")
                }
            },
            accounts = { schoolNavigator?.let { it(AppRoute.Accounts); true } ?: false },
        )
    }

    private fun currentSchoolAccount(activation: AccountActivation): Boolean =
        loginState.isLoggedIn && loginState.accountId == activation.accountId &&
            AccountContext.activeAccountId == activation.accountId && AccountContext.switchEpoch == activation.epoch &&
            loginState.sessionManager?.credentials?.first == activation.accountId

    private fun checkSchoolAccount(activation: AccountActivation) {
        if (!isActive()) throw PluginSchoolFailure("plugin_unavailable")
        if (!currentSchoolAccount(activation)) throw PluginSchoolFailure("account_changed")
    }

    override fun schoolSession(): String = school.schoolSession()
    override fun isSchoolSessionCurrent(token: String): Boolean = school.isSchoolSessionCurrent(token)
    override fun requestSchoolPortal(token: String, path: String, dataJson: String): String =
        school.requestSchoolPortal(token, path, dataJson)
    override fun openSchoolService(token: String, applicationId: String): String = school.openSchoolService(token, applicationId)
    override fun openSchoolAccounts(): Boolean = school.openSchoolAccounts()

    fun applyTheme(dark: Boolean, colorArgb: Int) {
        isDarkTheme = dark
        primaryColor = colorArgb
    }

    override fun schoolTool(name: String, argsJson: String): String {
        val tool = name.trim()
        if (tool !in READ_ONLY_TOOLS) {
            return errorJson(tool, "not_allowed")
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return errorJson(tool, "main_thread")
        }
        return try {
            val registry = registry()
            val text = runBlocking { registry.execute(tool, argsJson.ifBlank { "{}" }) }
            // 工具会往 registry 里塞结构化卡片（课表、成绩、空教室……）。给小岱用的时候这些被丢掉，
            // 但插件要拿它们画界面——所以取出来一并回给插件。没有卡片的工具这里就是空数组。
            val widgets = runCatching { registry.drainWidgets() }.getOrDefault(emptyList())
            buildJsonObject {
                put("ok", true)
                put("tool", tool)
                put("text", text)
                put(
                    "widgets",
                    AppJson.encodeToJsonElement(ListSerializer(AgentWidget.serializer()), widgets),
                )
            }.toString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorJson(tool, e.message?.take(200) ?: e.javaClass.simpleName)
        }
    }

    private fun registry(): AgentTools = synchronized(registryLock) {
        val account = AccountContext.activeAccountId
        cachedRegistry?.takeIf { cachedAccount == account }?.let { return it }
        val created = AgentToolRegistry(
            env = com.xjtu.toolbox.agent.AndroidAgentToolEnv(appContext, loginState, account),
            host = AgentHost.None,
            allowInteractiveLogin = true,
            ocrKey = "",
        )
        cachedRegistry = created
        cachedAccount = account
        created
    }

    private fun errorJson(tool: String, reason: String): String = buildJsonObject {
        put("ok", false)
        put("tool", tool)
        put("error", reason)
    }.toString()

    override fun currentUserProfile(): String = try {
        ProcessLoginState.get(appContext).accountManager.withCommittedAccount { _, activation ->
            pluginUserProfileJson(HelloProfileStore.cached(appContext, activation.accountId))
        } ?: pluginUserProfileError(if (loginState.isLoggedIn) "profile_unavailable" else "not_logged_in")
    } catch (_: Exception) {
        pluginUserProfileError("profile_unavailable")
    }

    override fun openAsset(name: String): ByteArray? = runCatching {
        ZipFile(apkFile).use { zip ->
            val entry = zip.getEntry("assets/${name.trimStart('/')}") ?: return null
            zip.getInputStream(entry).use { it.readBytes() }
        }
    }.getOrNull()

    override fun openPackageFile(path: String): ByteArray? = runCatching {
        val relative = path.trimStart('/')
        if (!PluginPackages.isSafePath(relative)) return null
        val root = packageDir.canonicalFile
        val target = File(root, relative).canonicalFile
        // 防 ../ 跳出包目录：解析完的真实路径必须还在包里
        if (!target.path.startsWith(root.path + File.separator)) return null
        if (!target.isFile) return null
        target.readBytes()
    }.getOrNull()

    override fun notify(title: String, text: String) = notify(title, text, headsUp = false)

    override fun notify(title: String, text: String, headsUp: Boolean) {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val channel = ensureChannel(manager, headsUp)
        val launch = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
        val pending = launch?.let {
            PendingIntent.getActivity(
                appContext,
                0,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val notification = NotificationCompat.Builder(appContext, channel)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(
                if (headsUp) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT,
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()
        runCatching { manager.notify(pluginId.hashCode(), notification) }
    }

    /** 建渠道并返回它的 id。渠道建过之后重要级别就改不动了，所以要按需重建。 */
    private fun ensureChannel(manager: NotificationManager, headsUp: Boolean): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return CHANNEL_ID
        val id = if (headsUp) CHANNEL_ID_ALERTS else CHANNEL_ID
        val wanted = if (headsUp) {
            NotificationManager.IMPORTANCE_HIGH
        } else {
            NotificationManager.IMPORTANCE_DEFAULT
        }
        val existing = manager.getNotificationChannel(id)
        if (existing != null) {
            if (existing.importance >= wanted) return id
            // 重要级别建的时候定死，想升只能删了重建（用户改过的设置会跟着重置）
            manager.deleteNotificationChannel(id)
        }
        manager.createNotificationChannel(
            NotificationChannel(
                id,
                if (headsUp) "插件提醒（悬浮）" else "插件通知",
                wanted,
            ).apply {
                description = if (headsUp) {
                    "需要你马上看一眼的插件提醒，会弹在屏幕上"
                } else {
                    "插件给你的普通提醒，不弹窗"
                }
                if (headsUp) enableVibration(true)
            },
        )
        return id
    }

    override fun dataDir(): String = PluginRegistry.dataDir(appContext, pluginId).absolutePath

    override fun toast(message: String) {
        mainHandler.post {
            runCatching { Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show() }
        }
    }

    override fun log(message: String) {
        Log.d("Plugin/$pluginId", message)
    }

    companion object {
        /** 普通插件通知的渠道 id。 */
        private const val CHANNEL_ID = "plugin_notifications"

        /** 会悬浮的插件通知渠道 id（重要级别 HIGH）。 */
        private const val CHANNEL_ID_ALERTS = "plugin_alerts"

        /**
         * 只读学校工具白名单。写入类（add_schedule_event / set_alarm / preference /
         * app_setting / save_file / activity）刻意不在这里，插件硬调会回 not_allowed。
         */
        private val READ_ONLY_TOOLS = setOf(
            "get_calendar",
            "get_schedule",
            "get_exam_schedule",
            "search_school_courses",
            "get_empty_rooms",
            "get_attendance",
            "get_grades",
            "get_card_info",
            "get_notifications",
            "search_yellow_page",
            "find_faculty",
            "get_library",
            "list_zyxf",
            "read_zyxf_file",
            "get_textbooks",
            "get_coupons",
            "get_lms",
            "get_lms_activity",
            "get_fitness_score",
        )
    }
}
