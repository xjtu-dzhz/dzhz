package com.xjtu.toolbox.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.ui.components.TextLink
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 骨架的登录页：先连上开发机的 `:server`（地址 + 启动横幅里的访问令牌），再用统一认证账号登录。
 * 登录与短信二验发生在 `:server` 里；流程逐条照 `:web` 的 `WebServeSessionScreen`。
 */
@Composable
internal fun IosServeLoginScreen(
    auth: IosAuth,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccounts: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    val session = auth.session

    var baseUrl by remember { mutableStateOf(IosServeConfig.baseUrl) }
    var token by remember { mutableStateOf(IosServeConfig.token.orEmpty()) }
    // 地址与令牌都通过一次 `GET /api/session` 才算连上
    var connected by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var mfa by remember { mutableStateOf<IosMfaState?>(null) }

    fun connect() {
        error = null
        busy = true
        IosServeConfig.baseUrl = baseUrl
        IosServeConfig.token = token
        baseUrl = IosServeConfig.baseUrl
        auth.rebindServer()
        scope.launch {
            session.sessionState().fold(
                onSuccess = { authenticated ->
                    connected = true
                    // 服务端已有会话（它从落盘凭据静默恢复了）：直接进主界面
                    if (authenticated) auth.onLoginSucceeded()
                },
                onFailure = {
                    connected = false
                    error = "连不上服务器，或访问令牌不对：${it.message ?: it}"
                },
            )
            busy = false
        }
    }

    fun login() {
        error = null
        mfa = null
        busy = true
        scope.launch {
            // ⚠️ 必须并发：登录那一发在等短信验证码时会挂住，串行等它就拿不到询问
            val attempt = async { session.login(username.trim(), password) }
            while (!attempt.isCompleted) {
                delay(MFA_POLL_INTERVAL_MS)
                session.mfa().onSuccess { if (it.pending) mfa = it }
            }
            attempt.await().fold(
                onSuccess = {
                    mfa = null
                    password = ""
                    code = ""
                    auth.onLoginSucceeded()
                },
                onFailure = { mfa = null; error = it.message ?: it.toString() },
            )
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row {
            Text("岱宗盒子", color = colors.onSurface, fontSize = 20.sp, modifier = Modifier.weight(1f))
            if (!busy) {
                TextLink(text = "返回", onClick = onBack)
                TextLink(text = "设置", onClick = onOpenSettings)
                TextLink(text = "账号管理", onClick = onOpenAccounts)
            }
        }
        Text(
            "iOS 骨架版通过开发机上的服务器取数：在电脑上运行 `./gradlew :server:run --args=\"--host 0.0.0.0\"`，" +
                "填入它的地址和启动时打印的访问令牌。",
            color = colors.onBackgroundVariant,
            fontSize = 12.sp,
        )

        Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; connected = false },
                    label = "服务器地址（如 http://MacBook.local:8123）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = token,
                    onValueChange = { token = it; connected = false },
                    label = "访问令牌",
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { connect() },
                    enabled = !busy && baseUrl.isNotBlank() && token.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(if (connected) "已连接，重新连接" else "连接服务器", color = colors.onPrimary) }
            }
        }

        if (connected) {
            Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextField(
                        value = username,
                        onValueChange = { username = it },
                        label = "学号",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "统一身份认证密码",
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { login() },
                        enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text(if (busy) "正在登录…" else "登录", color = colors.onPrimary) }
                }
            }
        }

        error?.let { Text(it, color = colors.error, fontSize = 12.sp) }
        Spacer(Modifier.height(8.dp))
    }

    // 短信二验：轮询来的那条询问
    val pending = mfa?.takeIf { it.pending }
    if (pending != null) {
        OverlayDialog(
            show = true,
            title = "短信验证码",
            summary = mfaSummary(pending),
            // 登录那一发还开着：不让点外面关掉，免得以为没在登录
            onDismissRequest = {},
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    value = code,
                    onValueChange = { code = it },
                    label = "验证码",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                session.submitMfa(code.trim())
                                    .onSuccess { mfa = it }
                                    .onFailure { error = "验证码没有提交成功：${it.message ?: it}" }
                            }
                        },
                        enabled = code.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("提交", color = colors.onPrimary) }
                    TextLink(
                        text = "取消这次登录",
                        onClick = {
                            scope.launch {
                                session.cancelMfa()
                                    .onSuccess { mfa = it }
                                    .onFailure { error = "取消没有成功：${it.message ?: it}" }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 站点名 / 被拒次数 / 还剩几次：有哪个写哪个。 */
private fun mfaSummary(state: IosMfaState): String {
    val site = state.siteName?.let { "「$it」要求短信二次验证" } ?: "需要短信二次验证"
    val rejections = state.rejections?.takeIf { it > 0 }?.let { "已被拒 $it 次" }
    val attempts = state.attemptsLeft?.let { "还能试 $it 次" }
    return listOfNotNull(site, rejections, attempts).joinToString("；")
}

private const val MFA_POLL_INTERVAL_MS = 2_000L
