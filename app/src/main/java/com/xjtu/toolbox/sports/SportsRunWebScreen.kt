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
    val pageBackground = if (dark) Color(0xFF0F1115) else colors.background
    val css = remember(colors, dark) {
        sportsRunWebStyle(colors.background.toArgb(), colors.onSurface.toArgb(), colors.primary.toArgb(), dark)
    }
    val latestCss by rememberUpdatedState(css)
    // 进页面直接落在跑步页：先在首页完成登录桥接与配置拉取，再立刻跳转。
    var openedRun by remember { mutableStateOf(false) }
    var pageReady by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var documentVersion by remember { mutableLongStateOf(0L) }
    LaunchedEffect(web, entry) {
        val view = web ?: return@LaunchedEffect
        try {
            WebViewAccountStorage.awaitReady()
            check(currentAccount()) { "账号已切换，请重新进入。" }
            cookieLease.install(site, ::currentAccount)
            check(currentAccount()) { "账号已切换，请重新进入。" }
            view.loadUrl(entry.getOrThrow())
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "学校页面会话准备失败，请返回后重试。" }
    }
    LaunchedEffect(web, css, currentUrl, pageLoaded, documentVersion) {
        val view = web ?: return@LaunchedEffect
        if (!pageLoaded || !isSportsRunWebOrigin(view.url.orEmpty()) || !currentAccount()) return@LaunchedEffect
        val version = documentVersion
        val url = currentUrl
        pageReady = false
        view.setBackgroundColor(pageBackground.toArgb())
        view.alpha = 0f
        val ready = withTimeoutOrNull(15_000) {
            view.awaitScript(css)
            while (error == null && currentAccount()) {
                if (view.awaitScript(sportsRunWebPageReady(dark)) == "true" && view.isAttachedToWindow) return@withTimeoutOrNull true
                delay(80)
            }
            false
        }
        val settled = if (ready == true) true else if (error == null && currentAccount()) {
            // Never trap the user behind a spinner: show the school page if its DOM is there.
            view.awaitScript(
                "(function(){return !!(document.querySelector('uni-app')&&document.querySelector('.runing,uni-page-body'))})()",
            ) == "true"
        } else {
            false
        }
        if (settled) {
            // DOM readiness alone does not guarantee the CSS/WebGL update is in the next frame.
            view.postVisualStateCallback(version, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (web === view && documentVersion == version && currentUrl == url &&
                        latestCss == css && error == null && currentAccount()) {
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
            web?.evaluateJavascript(
                "(function(){try{var p=getCurrentPages();return !!p[p.length-1].${'$'}vm.isStart;}catch(e){return true;}})()",
            ) { active -> if (active == "false") close() else confirmExit = true }
        } else leave()
    }
    BackHandler { if (error != null) close() else back() }
    val view = LocalView.current
    val darkTheme = LocalIsDarkTheme.current
    // The school page is edge-to-edge; keep the status bar icons readable on its light background.
    DisposableEffect(view, darkTheme) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !darkTheme
        controller?.isAppearanceLightNavigationBars = !darkTheme
        onDispose { if (previous != null) controller?.isAppearanceLightStatusBars = previous }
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
                    if (error == null && currentAccount()) {
                        openedRun = false
                        web?.reload()
                    }
                })
            }
            // 标题栏已去掉：只在正文上方保留返回按钮的位置，错误态也能直接返回。
            if (error != null || (pageReady && !currentUrl.contains("runing"))) {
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
                                if (view.keepScreenOn) { runVisited = true; openedRun = true }
                            }
                            override fun onPageFinished(view: WebView, url: String?) {
                                if (currentAccount() && isSportsRunWebOrigin(url.orEmpty())) {
                                    pageLoaded = true
                                    view.evaluateJavascript(latestCss, null)
                                    // 学校首页只用于登录桥接与配置加载，随后立即进入跑步页。
                                    if (!openedRun && url.orEmpty().contains("/pages/run/index")) {
                                        openedRun = true
                                        view.evaluateJavascript(
                                            "(function(){try{uni.reLaunch({url:'/pages_run/runing'});}catch(e){}})()",
                                            null,
                                        )
                                    }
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
        // 跑步页自身已有返回控件，其他页面在正文上方保留一个返回按钮的位置，不再占整条标题栏。
    }
}

private suspend fun WebView.awaitScript(script: String): String? = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { value -> if (continuation.isActive) continuation.resume(value) }
}

internal fun sportsRunWebPageReady(dark: Boolean): String = """
    (function(){
      var root=document.documentElement;
      var style=document.getElementById('dzhz-run-theme');
      if(!style||!style.sheet||!style.sheet.cssRules.length||root.getAttribute('data-dzg-dark')!=='${if (dark) "1" else "0"}')return false;
      var route=location.hash.split('?')[0];
      if(!route||route==='#/pages/run/index'||route==='#/pages/index/index')return false;
      if(route.indexOf('/pages_run/runing')===-1)return !!document.querySelector('uni-page-body');
      var map=document.querySelector('.runing-map uni-map');
      var component=map&&map.__vue__;
      var state=document.querySelector('.runing-state');
      var panel=document.querySelector('.runing-handle__info');
      var row=document.querySelector('.runing-handle__btns');
      if(!component||!component.isMapReady||!component._map||!state||!panel||!row)return false;
      return state.getBoundingClientRect().height>0&&panel.getBoundingClientRect().height>0&&map.getBoundingClientRect().height>0;
    })();
""".trimIndent()

/** Adapt appearance and remember the rules acknowledgement without changing run or location handlers. */
internal fun sportsRunWebStyle(background: Int, foreground: Int, primary: Int, dark: Boolean): String {
    fun hex(color: Int) = "#%06x".format(color and 0xffffff)
    val pageBg = if (dark) "#0F1115" else hex(background)
    val card = if (dark) "#1A1D23" else "#FFFFFF"
    val tint = if (dark) "#1B2130" else "#EDF1FF"
    val line = if (dark) "#2A2F38" else "#E4E6EA"
    val sub = if (dark) "#9AA2AE" else "#6B7280"
    val controlBg = if (dark) "#303640" else "#EDF1F5"
    val controlFg = if (dark) "#ECEEF2" else "#353B46"
    val brand = hex(primary)
    val map = if (dark) "'uni-map{filter:invert(1) hue-rotate(180deg) saturate(.5) brightness(.8) contrast(.95)!important}'+" else ""
    return """
        (function(){
          try { if (window.DarkReader) DarkReader.disable(); } catch (e) {}
          ${sportsRunWebRulesReminder()}
          ${sportsRunWebControls()}
          var style=document.getElementById('dzhz-run-theme');
          if(!style){style=document.createElement('style');style.id='dzhz-run-theme';document.head.appendChild(style);}
          document.documentElement.setAttribute('data-dzg-dark','${if (dark) "1" else "0"}');
          style.textContent='uni-page-head{display:none!important}'+
            'html{height:100vh!important}'+
            'body,uni-app,uni-page,uni-page-wrapper,uni-page-body{height:100%!important;min-height:100%!important}'+
            'html,body,uni-page-body{background:${pageBg}!important;color:${hex(foreground)}!important}'+
            'uni-page-body>div,.uni-page-wrapper,.pages-run-index,.runing{background:${pageBg}!important}'+
            'uni-page-wrapper{--window-top:0px!important}'+
            'uni-button{border-radius:20px!important}'+
            'uni-button[type=primary],.run__start-btn,.runing-handle__btn--primary{background:${brand}!important;background-image:none!important}'+
            '.run__notice{background:${tint}!important;border-radius:20px!important}'+
            '.run__notice-txt{color:${brand}!important}'+
            '.run__label,.runing-state__label,.runing-handle__item-pass{color:${sub}!important}'+
            '.run__nav,.run__count-item,.runing-handle__nav{background:${card}!important}'+
            '.run__nav,.run__handle,.runing-state,.u-model,.runing-handle__tips{border-radius:20px!important}'+
            '.run__handle{background:${card}!important;border:1px solid ${line}!important}'+
            '.run__handle uni-view,.runing-handle__item-label{color:${hex(foreground)}!important}'+
            '.runing{--dzhz-run-inset:10px}'+
            '.runing-state{background:${card}!important;top:var(--dzhz-run-inset)!important;left:var(--dzhz-run-inset)!important;right:var(--dzhz-run-inset)!important;margin:0!important}'+
            '.runing-state__num{color:${hex(foreground)}!important}'+
            '.runing-handle{background:transparent!important;border:0!important;box-shadow:none!important;border-radius:0!important;overflow:visible!important;left:var(--dzhz-run-inset)!important;right:var(--dzhz-run-inset)!important;bottom:var(--dzhz-run-inset)!important}'+
            '.runing-handle .runing-handle__info{background:${card}!important;border:1px solid ${line}!important;box-shadow:none!important;border-radius:20px!important;margin-top:0!important}'+
            '.runing-handle__scroll,.runing-handle__btns{background:transparent!important}'+
            '.runing-handle__btns>.runing-handle__btns-icon{display:none!important}'+
            '.runing-handle__btns[data-dzhz-locate]{min-height:44px!important}'+
            '.runing-handle__btns[data-dzhz-locate]>.runing-handle__btn{max-width:calc(100% - 112px)!important}'+
            '.dzhz-run-control{position:absolute!important;box-sizing:border-box;width:44px;height:44px;padding:10px;border:0;border-radius:50%;background:${controlBg}!important;color:${controlFg}!important;display:flex;align-items:center;justify-content:center;cursor:pointer;-webkit-tap-highlight-color:transparent}'+
            '.dzhz-run-control:active{opacity:.7}'+
            '.dzhz-run-locate{left:0!important}.dzhz-run-refresh{right:0!important}'+
            '.dzhz-run-control svg{display:block;width:24px;height:24px;flex:none;pointer-events:none}'+
            '.runing-handle__nav[data-dzhz-redundant-nav],.runing-handle__nav:has([src*="icon-run-dingwei"]),.runing-handle__nav:has([src*="icon-run-hegebiaozhun"]){display:none!important}'+
            '.runing-map,.runing-map uni-map,.runing-map canvas{touch-action:none!important;overscroll-behavior:contain}'+
            '.runing-handle__item{background:transparent!important}'+
            '.runing-handle__tips{background:${tint}!important;border:0!important;box-shadow:none!important;margin-bottom:10px!important}'+
            '.runing-handle__tips-tag,.runing-handle__tips uni-view[class*=tag]{border:0!important;background:${tint}!important;color:${brand}!important}'+
            '.runing-handle__tips-txt{color:${brand}!important}'+
            '.runing-handle__nav{border:1px solid ${line}!important}'+
            '.u-model{background:${card}!important;color:${hex(foreground)}!important;overflow:hidden!important;box-shadow:0 18px 48px rgba(0,0,0,.28)!important}'+
            '.u-model__content,.u-model__content uni-view{color:${hex(foreground)}!important}'+
            '.modal-btns .u-button{background:transparent!important;color:${brand}!important}'+
            // uni 原生确认框（如“本次跑步距离过短”）与 App 弹窗统一
            '.uni-modal{background:${card}!important;border-radius:20px!important;overflow:hidden!important;box-shadow:0 24px 60px rgba(0,0,0,.32)!important}'+
            '.uni-modal__title,.uni-modal__bd,.uni-modal__bd *{color:${hex(foreground)}!important}'+
            '.uni-modal__ft{border-top:1px solid ${line}!important;background:transparent!important}'+
            '.uni-modal__btn{color:${brand}!important;background:transparent!important}'+
            '.uni-modal__btn_primary,.uni-modal__btn--primary{color:${brand}!important;font-weight:600!important}'+
            '.uni-modal__btn:after{border-color:${line}!important}'+
            // 开跑倒计时整屏遮罩跟主题一致
            '.runing-mask{background:${pageBg}!important}'+
            '.runing-mask__txt,.runing-mask__txt *{color:${brand}!important}'+
            // 学校弹窗（u-drawer + u-model）与 App 弹窗统一
            '.u-mode-center-box{background:${card}!important;border-radius:20px!important;overflow:hidden!important;color:${hex(foreground)}!important}'+
            '.modal-btn{border-radius:20px!important;font-weight:600!important}'+
            '.u-model__title,.u-model__content,.u-model__content uni-view{color:${hex(foreground)}!important}'+
            '.modal-btn--primary{background:${brand}!important;color:#FFFFFF!important}'+
            '.modal_green{background:${brand}!important;color:#FFFFFF!important;border:0!important}'+
            '.modal-btn--default{background:transparent!important;color:${hex(foreground)}!important;border:1px solid ${line}!important}'+
            $map
            '';
        })();
    """.trimIndent()
}

/** Keep this preference separate from the school's session and running data. */
internal fun sportsRunWebRulesReminder(): String = """
    (function(){
      var key='dzhz.sports.run.rules-acknowledged.v1';
      var tipsKey='dzhz.sports.run.tips-dismissed.v1';
      var root=document.documentElement;
      var acknowledged=root.hasAttribute('data-dzhz-run-rules-acknowledged');
      try{acknowledged=acknowledged||localStorage.getItem(key)==='1';}catch(e){}
      if(acknowledged)root.setAttribute('data-dzhz-run-rules-acknowledged','1');
      try{
        if(localStorage.getItem(tipsKey)==='1')root.setAttribute('data-dzhz-run-tips-dismissed','1');
      }catch(e){}
      if(!document.getElementById('dzhz-run-rules-style')){
        var style=document.createElement('style');
        style.id='dzhz-run-rules-style';
        style.textContent='html[data-dzhz-run-rules-acknowledged] .runing-modal-pass,'+
          'html[data-dzhz-run-tips-dismissed] .runing-handle__tips{display:none!important}';
        document.head.appendChild(style);
      }
      if(!window.__dzhzRunRulesClick){
        window.__dzhzRunRulesClick=true;
        document.addEventListener('click',function(event){
          var target=event.target;
          var close=target&&target.closest&&target.closest('.runing-handle__tips-icon');
          if(close){
            root.setAttribute('data-dzhz-run-tips-dismissed','1');
            try{localStorage.setItem(tipsKey,'1');}catch(e){}
          }
          var button=target&&target.closest&&target.closest('.runing-modal-pass .modal_green');
          if(!button||button.textContent.trim()!=='我知道了')return;
          root.setAttribute('data-dzhz-run-rules-acknowledged','1');
          try{localStorage.setItem(key,'1');}catch(e){}
        },true);
      }
      // Clear only this modal's Vue flag so its drawer cannot leave an invisible input mask.
      function dismissAcknowledgedRules(){
        if(!document.querySelector('.runing'))return;
        try{
          var pages=getCurrentPages();
          var page=pages[pages.length-1];
          var vm=page&&page.${'$'}vm;
          if(vm&&root.hasAttribute('data-dzhz-run-rules-acknowledged')&&vm.showPassSetting===true)vm.showPassSetting=false;
          if(vm&&root.hasAttribute('data-dzhz-run-tips-dismissed')&&vm.showTips===true)vm.showTips=false;
        }catch(e){}
      }
      dismissAcknowledgedRules();
      if(!window.__dzhzRunRulesObserver){
        window.__dzhzRunRulesObserver=new MutationObserver(dismissAcknowledgedRules);
        window.__dzhzRunRulesObserver.observe(document.body,{
          childList:true,subtree:true,attributes:true,attributeFilter:['style']
        });
      }
    })();
""".trimIndent()

/** Delegation survives the school's button recreation when a run is cancelled. */
internal fun sportsRunWebControls(): String = """
    (function(){
      // Lucide locate-fixed / refresh-cw, ISC; see THIRD_PARTY_NOTICES.md.
      var icons={
        locate:'<line x1="2" x2="5" y1="12" y2="12"/><line x1="19" x2="22" y1="12" y2="12"/><line x1="12" x2="12" y1="2" y2="5"/><line x1="12" x2="12" y1="19" y2="22"/><circle cx="12" cy="12" r="7"/><circle cx="12" cy="12" r="3"/>',
        refresh:'<path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M8 16H3v5"/>'
      };
      function ensureButton(row,kind,label){
        var button=row.querySelector('.dzhz-run-'+kind);
        if(!button){
          button=document.createElement('button');
          button.type='button';
          button.className='dzhz-run-control dzhz-run-'+kind;
          button.title=label;
          button.setAttribute('aria-label',label);
          row.appendChild(button);
        }
        if(!button.querySelector('svg')){
          button.innerHTML='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+icons[kind]+'</svg>';
        }
        button.classList.add('dzhz-run-control');
      }
      function pageVm(){
        try{var pages=getCurrentPages();return pages[pages.length-1].${'$'}vm;}catch(e){return null;}
      }
      function locate(){
        var vm=pageVm();
        if(!vm||!vm.mapCtx)return;
        var point=vm.point||{};
        var latitude=Number(point.latitude==null?vm.latitude:point.latitude);
        var longitude=Number(point.longitude==null?vm.longitude:point.longitude);
        if(!Number.isFinite(latitude)||!Number.isFinite(longitude)||(latitude===0&&longitude===0)){
          if(window.uni)uni.showToast({title:'正在获取当前位置，请稍后重试',icon:'none'});
          return;
        }
        var element=document.querySelector('.runing-map uni-map');
        var map=element&&element.__vue__&&element.__vue__._map;
        if(map&&typeof map.setZoomAndCenter==='function'){
          map.setZoomAndCenter(17,[longitude,latitude]);
        }else{
          if(map&&typeof map.setZoom==='function')map.setZoom(17);
          vm.mapCtx.moveToLocation({latitude:latitude,longitude:longitude});
        }
      }
      // Outside the school's scoring window the page hides checkpoints and starts free runs;
      // say so on the panel so an empty card does not look like a failure.
      function windowHint(){
        try{
        var el=document.getElementById('dzhz-window-hint');
        var host=document.querySelector('.runing-handle');
        if(!host){if(el)el.remove();return;}
        var vm=pageVm();
        var mapInfo=null;
        try{
          var app=document.querySelector('uni-app');
          mapInfo=app&&app.__vue__&&app.__vue__.${'$'}store&&app.__vue__.${'$'}store.state.map.mapInfo;
        }catch(e){}
        var cfg=(mapInfo&&mapInfo.config)||{};
        var windows=(cfg.time_rule_arr||[]).map(function(t){
          return [Number(t.start_time),Number(t.end_time)];
        }).filter(function(w){return isFinite(w[0])&&isFinite(w[1])&&w[1]>w[0];});
        if(!windows.length){if(el)el.remove();return;}
        if(vm&&(vm.isStart||Number(vm.runTime)>0)){if(el)el.remove();return;}
        var now=new Date();
        var second=now.getHours()*3600+now.getMinutes()*60+now.getSeconds();
        var inside=windows.some(function(w){return second>=w[0]&&second<w[1];});
        if(inside){if(el)el.remove();return;}
        if(!el){
          el=document.createElement('div');
          el.id='dzhz-window-hint';
          var anchor=host.querySelector('.runing-handle__info');
          if(anchor)host.insertBefore(el,anchor);else host.appendChild(el);
        }
        var dark=document.documentElement.getAttribute('data-dzhz-dark')==='1';
        el.style.cssText='margin:0 3px 10px;padding:9px 12px;border-radius:14px;'+
          'font-size:12px;line-height:1.5;display:flex;gap:8px;align-items:flex-start;'+
          (dark?'background:rgba(251,191,36,.16);color:#F5C451;':'background:rgba(245,158,11,.12);color:#A16207;');
        var pad=function(n){return (n<10?'0':'')+n;};
        var clock=function(v){return pad(Math.floor(v/3600))+':'+pad(Math.floor(v%3600/60));};
        var start=Math.min.apply(null,windows.map(function(w){return w[0];}));
        var end=Math.max.apply(null,windows.map(function(w){return w[1];}));
        var hint='⏱ 当前不在计分时段（'+clock(start)+'–'+clock(end)+'），开跑将记为自由跑，不计成绩。';
        if(el.textContent!==hint)el.textContent=hint;
        }catch(e){}
      }
      function tune(){
        try{ windowHint(); }catch(e){}
        var row=document.querySelector('.runing-handle__btns');
        if(row){
          var original=row.querySelector('.runing-handle__btns-icon');
          if(original){
            ensureButton(row,'locate','回到当前位置');
            // Free runs have no school refresh control.
            var vm=pageVm();
            if(vm&&vm.isStart===false&&Number(vm.runTime||0)===0&&row.querySelectorAll('.runing-handle__btns-icon').length>1)ensureButton(row,'refresh','刷新打卡点');
            else row.querySelector('.dzhz-run-refresh')?.remove();
            if(!row.hasAttribute('data-dzhz-locate'))row.setAttribute('data-dzhz-locate','1');
          }else{
            row.querySelectorAll('.dzhz-run-control').forEach(function(button){button.remove();});
            row.removeAttribute('data-dzhz-locate');
          }
        }
        document.querySelectorAll('.runing-handle__nav').forEach(function(nav){
          if(nav.querySelector('[src*="icon-run-dingwei"],[src*="icon-run-hegebiaozhun"]')&&!nav.hasAttribute('data-dzhz-redundant-nav')){
            nav.setAttribute('data-dzhz-redundant-nav','1');
          }
        });
        var element=document.querySelector('.runing-map uni-map');
        var component=element&&element.__vue__;
        var map=component&&component._map;
        if(map&&map!==window.__dzhzGestureMap){
          if(typeof map.setStatus==='function'){
            map.setStatus({dragEnable:true,zoomEnable:true,doubleClickZoom:false,touchZoom:true,rotateEnable:false,pitchEnable:false});
          }else if(typeof map.setOptions==='function'){
            map.setOptions({draggable:true,disableDoubleClickZoom:true,gestureHandling:'greedy'});
          }
          window.__dzhzGestureMap=map;
        }
      }
      if(window.__dzhzRunControlsHandler)document.removeEventListener('click',window.__dzhzRunControlsHandler,true);
      window.__dzhzRunControlsHandler=function(event){
          var target=event.target;
          var custom=target&&target.closest&&target.closest('.dzhz-run-control');
          var original=target&&target.closest&&target.closest('.runing-handle__btns-icon');
          if(!custom&&!original)return;
          var row=(custom||original).closest('.runing-handle__btns');
          if(!row)return;
          event.preventDefault();
          event.stopImmediatePropagation();
          if(custom?custom.classList.contains('dzhz-run-locate'):original===row.querySelector('.runing-handle__btns-icon'))locate();
          else {
            var vm=pageVm();
            if(vm&&vm.isStart===false&&Number(vm.runTime||0)===0)location.reload();
          }
      };
      document.addEventListener('click',window.__dzhzRunControlsHandler,true);
      tune();
      if(window.__dzhzRunControlsObserver)window.__dzhzRunControlsObserver.disconnect();
      window.__dzhzRunControlsObserver=new MutationObserver(tune);
      window.__dzhzRunControlsObserver.observe(document.body,{childList:true,subtree:true});
      // The SDK can create its map object after the map element is already mounted.
      if(window.__dzhzRunControlsTimer)clearInterval(window.__dzhzRunControlsTimer);
      window.__dzhzRunControlsTimer=setInterval(tune,800);
    })();
""".trimIndent()
