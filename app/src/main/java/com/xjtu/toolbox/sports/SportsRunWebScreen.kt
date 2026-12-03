package com.xjtu.toolbox.sports

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.xjtu.toolbox.BuildConfig
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.browser.webFileChooserIntent

import com.xjtu.toolbox.fitness.CampusSportsSource
import com.xjtu.toolbox.fitness.FitnessProtocol
import com.xjtu.toolbox.network.APP_UA
import com.xjtu.toolbox.plugin.PluginManager
import com.xjtu.toolbox.plugin.PluginWebUi
import com.xjtu.toolbox.ui.components.ErrorState
import com.xjtu.toolbox.ui.components.LoadingState
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import com.xjtu.toolbox.util.recoverFromRendererGone
import com.xjtu.toolbox.util.releaseSafely
import com.xjtu.toolbox.util.WebViewAccountStorage
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

internal const val SPORTS_RUN_WEB_ORIGIN = "https://tyxylp.xjtu.edu.cn"

internal class SportsRunWebView(context: Context) : WebView(context) {
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.onTouchEvent(event)
    }
}

internal fun isSportsRunWebOrigin(url: String): Boolean = runCatching {
    val uri = Uri.parse(url)
    uri.scheme == "https" && uri.host == "tyxylp.xjtu.edu.cn" &&
        uri.port in listOf(-1, 443) && uri.userInfo == null
}.getOrDefault(false)

/** The H5 App.onLaunch reads credentials from the hash query, then removes them from history. */
internal fun sportsRunWebEntry(tokens: Map<String, String>): String {
    check(FitnessProtocol.REQUIRED_LAUNCH_FIELDS.all { !tokens[it].isNullOrBlank() }) { "校园体育登录已失效，请重新进入。" }
    val query = Uri.Builder().apply {
        (FitnessProtocol.REQUIRED_LAUNCH_FIELDS + listOf("nonce", "login_type")).forEach { key ->
            tokens[key]?.takeIf(String::isNotBlank)?.let { appendQueryParameter(key, it) }
        }
    }.build().encodedQuery.orEmpty()
    return Uri.parse(FitnessProtocol.H5_HOME_URL).buildUpon()
        .encodedFragment("/pages/run/index?$query").build().toString()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SportsRunWebScreen(
    source: CampusSportsSource,
    site: SiteSession?,
    accountId: String,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    // 原生实时跑步已下线：清掉旧版本留下的加密草稿，避免它们占空间。
    remember(accountId) { runCatching { java.io.File(context.filesDir, "sports_run").deleteRecursively() } }
    val epoch = remember { AccountContext.switchEpoch }
    fun matchingAccount() = AccountContext.switchEpoch == epoch &&
        (AccountContext.activeAccountId == null || AccountContext.activeAccountId == accountId)
    fun currentAccount() = !WebViewAccountStorage.isClearing && matchingAccount()
    val entry = remember(site, epoch) { runCatching {
        check(site != null) { "校园体育会话未就绪，请返回后重试。" }
        check(matchingAccount()) { "账号已切换，请重新进入。" }
        sportsRunWebEntry(site.localToken.toMap())
    } }
    var web by remember { mutableStateOf<WebView?>(null) }
    val cookieLease = remember { SportsRunCookies() }
    var error by remember { mutableStateOf(entry.exceptionOrNull()?.message) }
    var currentUrl by remember { mutableStateOf("") }
    var confirmExit by remember { mutableStateOf(false) }
    var runVisited by remember { mutableStateOf(false) }
    var permissionError by remember { mutableStateOf<String?>(null) }
    val pendingGeo = remember { mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null) }
    val pendingFile = remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    fun precisePermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    fun replyLocation(granted: Boolean) {
        pendingGeo.value?.let { (origin, callback) ->
            callback.invoke(origin, granted && currentAccount() && isSportsRunWebOrigin(origin), false)
        }
        pendingGeo.value = null
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = precisePermission()
        permissionError = if (granted) null else "请在应用设置中允许精确定位，再重试学校定位。"
        replyLocation(granted)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val files = if (result.resultCode != android.app.Activity.RESULT_OK || !currentAccount()) null
        else data?.clipData?.let { clip -> Array(clip.itemCount) { clip.getItemAt(it).uri } }
            ?: data?.data?.let { arrayOf(it) }
        pendingFile.value?.onReceiveValue(files)
        pendingFile.value = null
    }
    val colors = MiuixTheme.colorScheme
    val dark = LocalIsDarkTheme.current
    var extension by remember { mutableStateOf<PluginWebUi?>(null) }
    var extensionLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        extension = PluginManager.get(context).sportsRunUi()
        extensionLoaded = true
    }
    val pageBackground = if (extension == null) Color.White else if (dark) Color(0xFF0F1115) else colors.background
    val script = remember(extension, currentUrl, colors, dark) {
        extension?.script(currentUrl, colors.background.toArgb(), colors.onSurface.toArgb(), colors.primary.toArgb(), dark)
    }
    val latestScript by rememberUpdatedState(script)
    var pageReady by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var documentVersion by remember { mutableLongStateOf(0L) }
    var launchAttempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(web, entry, extensionLoaded, launchAttempt) {
        if (!extensionLoaded) return@LaunchedEffect
        val view = web ?: return@LaunchedEffect
        try {
            WebViewAccountStorage.awaitReady(context)
            check(currentAccount()) { "账号已切换，请重新进入。" }
            cookieLease.install(site, ::currentAccount)
            check(currentAccount()) { "账号已切换，请重新进入。" }
            view.loadUrl(entry.getOrThrow())
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "学校页面会话准备失败，请返回后重试。" }
    }
    LaunchedEffect(web, script, pageLoaded, documentVersion) {
        val view = web ?: return@LaunchedEffect
        if (!pageLoaded || !isSportsRunWebOrigin(view.url.orEmpty()) || !currentAccount()) return@LaunchedEffect
        val version = documentVersion
        pageReady = false
        view.setBackgroundColor(pageBackground.toArgb())
        val ready = withTimeoutOrNull(15_000) {
            script?.let { view.awaitScript(it) }
            while (error == null && currentAccount()) {
                if (view.awaitScript(sportsRunWebPageReady()) == "true" && view.isAttachedToWindow) return@withTimeoutOrNull true
                delay(80)
            }
            false
        }
        val settled = ready == true || (error == null && currentAccount() &&
            // Never trap the user behind a spinner: show the school page if its DOM is there.
            sportsRunFallbackReady {
                view.awaitScript(
                    "(function(){return !!(document.querySelector('uni-app')&&document.querySelector('.runing,uni-page-body'))})()",
                )
            })
        if (settled) {
            // DOM readiness alone does not guarantee the CSS/WebGL update is in the next frame.
            view.postVisualStateCallback(version, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (web === view && documentVersion == version &&
                        latestScript == script && error == null && currentAccount()) {
                        view.alpha = 1f
                        pageReady = true
                    }
                }
            })
        } else if (error == null && currentAccount()) {
            error = "学校跑步页面加载超时，请重试。"
        }
    }
    fun close() { if (runVisited) onChanged(); onClose() }
    fun back() {
        val uri = runCatching { Uri.parse(currentUrl) }.getOrNull()
        val path = uri?.fragment.orEmpty().substringBefore('?')
        fun leave() {
            if (path.isNotBlank() && path != "/pages/run/index" && web?.canGoBack() == true) web?.goBack()
            else close()
        }
        if (path.contains("runing")) {
            web?.evaluateJavascript(sportsRunBackConfirmationScript()) { needsConfirmation ->
                if (needsConfirmation == "false") close() else confirmExit = true
            }
        } else leave()
    }
    BackHandler { if (error != null) close() else back() }
    val view = LocalView.current
    val darkTheme = dark && extension != null
    // The school page is edge-to-edge; keep the status bar icons readable on its light background.
    DisposableEffect(view, darkTheme) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        val previousNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !darkTheme
        controller?.isAppearanceLightNavigationBars = !darkTheme
        onDispose {
            if (previous != null) controller?.isAppearanceLightStatusBars = previous
            if (previousNavigation != null) controller?.isAppearanceLightNavigationBars = previousNavigation
        }
    }
    Box(Modifier.fillMaxSize().background(pageBackground).testTag("sports-run-web")) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            permissionError?.let { message ->
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(message, style = MiuixTheme.textStyles.body2)
                    TextButton("打开定位权限设置", {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    })
                }
            }
            if (error != null) {
                ErrorState(error.orEmpty(), {
                    error = entry.exceptionOrNull()?.message
                    if (error == null && matchingAccount()) {
                        launchAttempt++
                    }
                })
            }
            // The school keeps its own navigation; only an error needs a native close control.
            if (error != null) {
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.padding(start = 12.dp).size(36.dp).clip(CircleShape)
                            .background(colors.surfaceContainer.copy(alpha = 0.92f)).clickable(onClick = { if (error != null) close() else back() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp), tint = colors.onSurface)
                    }
                }
            }
            if (entry.isSuccess) Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { host ->
                    SportsRunWebView(host).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        alpha = 0f
                        setBackgroundColor(pageBackground.toArgb())
                        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.setGeolocationEnabled(true)
                        settings.userAgentString = APP_UA
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.allowFileAccess = false
                        settings.allowContentAccess = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        // 缩放交给高德地图自己处理，WebView 内置缩放会和地图手势打架。
                        settings.setSupportZoom(false)
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        settings.offscreenPreRaster = true
                        overScrollMode = View.OVER_SCROLL_NEVER
                        isHapticFeedbackEnabled = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                                if (currentAccount()) null else WebResourceResponse("text/plain", "utf-8", 403, "Account changed",
                                    emptyMap(), ByteArrayInputStream(byteArrayOf()))
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                !currentAccount() || !isSportsRunWebOrigin(request.url.toString())
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                if (!currentAccount()) { view.stopLoading(); return }
                                error = null
                                pageLoaded = false
                                pageReady = false
                                documentVersion++
                                view.alpha = 0f
                            }
                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                currentUrl = url.orEmpty()
                                view.keepScreenOn = Uri.parse(url.orEmpty()).fragment.orEmpty().contains("runing")
                                if (view.keepScreenOn) runVisited = true
                            }
                            override fun onPageFinished(view: WebView, url: String?) {
                                if (currentAccount() && isSportsRunWebOrigin(url.orEmpty())) {
                                    pageLoaded = true
                                }
                            }
                            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: android.webkit.WebResourceError) {
                                if (request.isForMainFrame) error = "学校页面加载失败，请检查网络后重试。"
                            }
                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (request.isForMainFrame) error = "学校页面响应 ${response.statusCode}，请稍后重试。"
                            }
                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean =
                                view.recoverFromRendererGone { web = null; close() }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                                replyLocation(false)
                                if (!currentAccount() || !isSportsRunWebOrigin(origin) || !isSportsRunWebOrigin(url.orEmpty())) {
                                    callback.invoke(origin, false, false)
                                    return
                                }
                                pendingGeo.value = origin to callback
                                if (precisePermission()) replyLocation(true)
                                else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            }
                            override fun onGeolocationPermissionsHidePrompt() { replyLocation(false) }
                            override fun onShowFileChooser(view: WebView?, callback: ValueCallback<Array<Uri>>, params: FileChooserParams?): Boolean {
                                if (!currentAccount() || !isSportsRunWebOrigin(url.orEmpty())) return false
                                pendingFile.value?.onReceiveValue(null)
                                pendingFile.value = callback
                                runCatching { filePicker.launch(webFileChooserIntent(params)) }.onFailure {
                                    pendingFile.value = null; callback.onReceiveValue(null)
                                }
                                return true
                            }
                        }
                        web = this
                    }
                },
                onRelease = { view ->
                    replyLocation(false)
                    pendingFile.value?.onReceiveValue(null)
                    pendingFile.value = null
                    view.keepScreenOn = false
                    view.alpha = 0f
                    if (web === view) web = null
                    view.releaseSafely()
                    if (currentAccount()) cookieLease.release()
                },
            )
                if (!pageReady && error == null) {
                    Box(Modifier.fillMaxSize().background(pageBackground), contentAlignment = Alignment.Center) {
                        LoadingState(message = null, modifier = Modifier.progressSemantics())
                    }
                }
            }
        }
        WindowDialog(show = confirmExit, title = "退出跑步页面？", onDismissRequest = { confirmExit = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("退出后网页定位可能中断。请先在学校页面结束并保存跑步。")
                TextButton("继续跑步", { confirmExit = false }, modifier = Modifier.fillMaxWidth())
                TextButton("退出页面", { confirmExit = false; close() }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private suspend fun WebView.awaitScript(script: String): String? = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { value -> if (continuation.isActive) continuation.resume(value) }
}

internal suspend fun sportsRunFallbackReady(probe: suspend () -> String?): Boolean =
    withTimeoutOrNull(2_000) { probe() == "true" } == true

internal fun sportsRunWebPageReady(): String = """
    (function(){
      var page=document.querySelector('uni-page-body');
      return !!(page&&page.getBoundingClientRect().height>0&&page.children.length);
    })();
""".trimIndent()

/** Active and paused/unfinished runs both need the explicit exit warning. */
internal fun sportsRunBackConfirmationScript(): String = """
    (function(){
      try{
        var p=getCurrentPages(),v=p[p.length-1].${'$'}vm;
        return !!(v.isStart||Number(v.runTime)>0);
      }catch(e){return true;}
    })();
""".trimIndent()
