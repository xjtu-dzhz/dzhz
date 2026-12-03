package com.xjtu.toolbox.profile

import com.xjtu.toolbox.platform.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.xjtu.toolbox.ui.sensitive
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.home.EnrollmentCertificate
import com.xjtu.toolbox.ui.components.AppCardColor
import com.xjtu.toolbox.ui.components.ArrowPreference
import com.xjtu.toolbox.ui.components.CouiPreferenceSpec
import com.xjtu.toolbox.ui.components.enterOnce
import com.xjtu.toolbox.data.CredentialStore
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.platform.copyOnLongPress
import com.xjtu.toolbox.platform.rememberCopyText
import com.xjtu.toolbox.platform.rememberPhoneDialer
import com.xjtu.toolbox.ui.components.AppDropdownMenu
import com.xjtu.toolbox.ui.components.AppDropdownMenuItem
import com.xjtu.toolbox.util.toDialableTels
import com.xjtu.toolbox.util.withXianAreaCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import com.xjtu.toolbox.ui.glass.CouiTopBarScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import com.xjtu.toolbox.account.PROFILE_GAP
import com.xjtu.toolbox.account.PROFILE_RADIUS
import com.xjtu.toolbox.account.ProfileAccountsRow
import com.xjtu.toolbox.account.ProfileDownloadsRow
import com.xjtu.toolbox.account.ProfileFeedbackRow
import com.xjtu.toolbox.account.ProfileHeroCard
import com.xjtu.toolbox.account.ProfileMenuGroup
import com.xjtu.toolbox.account.ProfileMenuRow
import com.xjtu.toolbox.account.ProfileTipsRow
import com.xjtu.toolbox.account.applyDetectedAccountType
import com.xjtu.toolbox.account.profilePressOverlay
import com.xjtu.toolbox.nav.AppRoute

// ══════════════════════════════════════════
//  Tab 4 — 我的（含统一登录）
// ══════════════════════════════════════════

/**
 * 学籍档案卡。数据来自 hello.xjtu.edu.cn，字段缺失时整行不渲染——
 * 宁可少一行，也不要出现"专业：—"这种占位。
 */
@Composable
private fun ProfileInfoCard(p: com.xjtu.toolbox.hello.HelloProfile, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .squircleClip(PROFILE_RADIUS)
            .background(AppCardColor)
    ) {
        ProfileMenuRow(
            icon = Icons.Default.School,
            tint = TINT_BLUE,
            title = "学籍信息",
            subtitle = p.departmentName.takeIf { it.isNotBlank() },
            trailingIcon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            onClick = { expanded = !expanded },
        )
        AnimatedVisibility(visible = expanded) {
            // 左缘对齐标题文字，行距统一 8dp，导师一组再多空 6dp
            Column(
                Modifier.fillMaxWidth().padding(
                    start = CouiPreferenceSpec.dividerStartInset,
                    end = CouiPreferenceSpec.rowPaddingHorizontal,
                    bottom = 14.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val rows = buildList {
                    p.departmentName.takeIf { it.isNotBlank() }?.let { add("学院" to it) }
                    p.academyName.takeIf { it.isNotBlank() }?.let { add("书院" to it) }
                    p.professionName.takeIf { it.isNotBlank() }?.let { add("专业" to it) }
                    p.className.takeIf { it.isNotBlank() }?.let { add("班级" to it) }
                    p.campusName.takeIf { it.isNotBlank() }?.let { add("校区" to it) }
                    if (p.grade > 0) {
                        val len = if (p.schoolingLen > 0) "（学制 ${p.schoolingLen} 年）" else ""
                        add("年级" to "${p.grade} 级$len")
                    }
                    p.enterSchoolDate.takeIf { it.isNotBlank() }?.let { add("入学" to it) }
                    p.cardId.takeIf { it.isNotBlank() }?.let { add("校园卡号" to it) }
                }
                rows.forEach { (label, value) -> InfoLine(label, value) }

                if (p.hasMentor()) {
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        p.counselorName.takeIf { it.isNotBlank() }?.let { MentorLine("辅导员", it, p.counselorPhone) }
                        p.counselorOffice.takeIf { it.isNotBlank() }?.let { InfoLine("办公室", it) }
                        p.classTeacherName.takeIf { it.isNotBlank() }?.let { MentorLine("班主任", it, p.classTeacherPhone) }
                    }
                }
            }
        }
    }
}

/**
 * 辅导员 / 班主任一行：姓名 + 电话。
 *
 * 只有 [toDialableTels] 解析出号码时才画成可点的蓝色：一个号码直接拨，多个号码先弹菜单选；
 * 长按复制原文（保留分机号）。号码紧跟姓名，多个号码放不下就换行，不挤掉姓名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MentorLine(label: String, name: String, phone: String) {
    val dial = rememberPhoneDialer()
    val copy = rememberCopyText()
    val numbers = remember(phone) { phone.toDialableTels() }
    val shown = remember(phone) { phone.withXianAreaCode() }
    var choosing by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth()) {
        InfoLabel(label)
        Text(
            name,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 112.dp).copyOnLongPress(name, copy)
        )
        if (phone.isNotBlank()) {
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                Text(
                    shown,
                    style = MiuixTheme.textStyles.body2,
                    color = if (numbers.isEmpty()) MiuixTheme.colorScheme.onSurfaceVariantSummary
                    else MiuixTheme.colorScheme.primary,
                    modifier = if (numbers.isEmpty()) Modifier.copyOnLongPress(shown, copy)
                    else Modifier.combinedClickable(
                        onClickLabel = if (numbers.size == 1) "拨打 ${numbers[0]}" else "选择号码拨打",
                        onLongClickLabel = "复制号码",
                        onLongClick = { copy(shown) },
                    ) { if (numbers.size == 1) dial(numbers[0]) else choosing = true }
                )
                AppDropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    numbers.forEach { number ->
                        AppDropdownMenuItem(
                            text = { Text("拨打 $number") },
                            onClick = {
                                choosing = false
                                dial(number)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val copy = rememberCopyText()
    Row(Modifier.fillMaxWidth().copyOnLongPress(value, copy)) {
        InfoLabel(label)
        Text(value, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    }
}

/** 标签列定宽 64dp，标签都控制在四个字以内，免得折行。 */
@Composable
private fun InfoLabel(label: String) = Text(
    label,
    style = MiuixTheme.textStyles.body2,
    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    modifier = Modifier.width(64.dp)
)

/** 同一组菜单行之间的细线：直接用设置页那条共享的实现（1px、从文字起点开始）。 */
@Composable
private fun MenuDivider() = com.xjtu.toolbox.ui.components.CouiSectionDivider()

// 图标配色与设置页同一套固定色板，不跟主题色走：主题色可能被设成黑色这类极端色，
// 跟着它走时有的图标底块看得见、有的看不见，一页里就不齐了
private val TINT_TEAL = com.xjtu.toolbox.settings.SettingsColors.Teal
private val TINT_BLUE = com.xjtu.toolbox.settings.SettingsColors.Blue
private val TINT_INDIGO = com.xjtu.toolbox.settings.SettingsColors.Indigo
private val TINT_ORANGE = com.xjtu.toolbox.settings.SettingsColors.Orange

@Composable
internal fun ProfileTab(
    loginState: AppLoginState,
    credentialStore: CredentialStore,
    accountManager: com.xjtu.toolbox.account.AccountManager,
    onNavigate: (AppRoute) -> Unit,
    scrollBehavior: CouiTopBarScrollBehavior? = null,
    /** 悬浮底栏的总占位高度（= MainScreen 的 floatingBarReserve）：底栏浮在内容之上，页面末尾得自己留出来。 */
    extraBottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onWarmupRequest: () -> Unit = {},
    contentTopPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val scope = rememberCoroutineScope()

    // 登录表单状态
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLoggingIn by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginProgress by remember { mutableStateOf(0f) }   // 0.0 ~ 1.0
    var loginStage by remember { mutableStateOf("") }       // 当前步骤描述

    // ── 个人档案（hello.xjtu.edu.cn）──
    // 缓存优先：进页面先把磁盘上的读出来立刻渲染，再按新鲜度决定要不要静默刷新，
    // 全程不阻塞 UI，也不显示加载态——拿不到就退回原有的 YWTB 基础信息。
    val ctx = LocalContext.current
    // 只在副作用里等它变真，组合里不读（读了整页每次切底栏都重组）
    val pageVisible = com.xjtu.toolbox.ui.components.LocalPageVisible.current
    var helloProfile by remember {
        mutableStateOf(com.xjtu.toolbox.hello.HelloProfileStore.cached(ctx))
    }
    // 头像在下面的 LaunchedEffect 里于 IO 线程解码，组合时不读盘
    var helloAvatar by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    /**
     * 学工档案拿到的姓名同时记成账号昵称。档案缓存在 cacheDir，会被系统清理、升级清缓存
     * 抹掉；昵称以前只从一网通办来，而一网通办经常登不上，两头都落空时"我的"页就只剩学号。
     */
    fun rememberRealName(name: String?) {
        if (name.isNullOrBlank() || name == loginState.cachedNickname) return
        loginState.cachedNickname = name
        credentialStore.saveNickname(name)
        loginState.accountId.takeIf { it.isNotEmpty() }?.let { accountManager.updateNickname(it, name) }
    }
    // ── 自定义头像 ──
    // 默认仍是学工证件照，用户点头像可换成自己的图；换完只刷新这一处 state，不动档案缓存。
    var showAvatarSheet by remember { mutableStateOf(false) }
    var hasCustomAvatar by remember {
        mutableStateOf(com.xjtu.toolbox.hello.HelloProfileStore.hasCustomAvatar(ctx))
    }
    var avatarSaving by remember { mutableStateOf(false) }
    /** 用户自己换 / 恢复头像的次数，头像只在它变化时弹一下。 */
    var avatarVersion by remember { mutableIntStateOf(0) }
    // 选中的图先交给裁剪器，确认后才落盘。直接存原图的话，非正方形的照片
    // 会被显示侧的圆形裁切成随机的一块（多数人截图都是竖的，脸正好在圈外）。
    var avatarCropUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val avatarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        avatarCropUri = uri
    }

    LaunchedEffect(loginState.isLoggedIn, loginState.activeUsername) {
        if (!loginState.isLoggedIn) {
            helloProfile = null
            helloAvatar = null
            return@LaunchedEffect
        }
        // 切账号后缓存目录随之变化，这里重新读一次本账号的
        helloProfile = com.xjtu.toolbox.hello.HelloProfileStore.cached(ctx)
        helloAvatar = com.xjtu.toolbox.hello.HelloProfileStore.cachedAvatar(ctx)
        hasCustomAvatar = com.xjtu.toolbox.hello.HelloProfileStore.hasCustomAvatar(ctx)
        // 联网（可能要短信验证）等这一页真显示了再做：底栏会在后台提前落地这一页
        androidx.compose.runtime.snapshotFlow { pageVisible.value }.first { it }
        com.xjtu.toolbox.hello.HelloProfileStore
            .ensure(ctx, loginState.sessionManager)
            ?.let {
                helloProfile = it
                helloAvatar = com.xjtu.toolbox.hello.HelloProfileStore.cachedAvatar(ctx)
                rememberRealName(it.name)
            }
    }

    // 智能登录：JWXT→核心登录→YWTB后台
    fun loginAllSystems(user: String, pwd: String) {
        val user = user.trim()
        isLoggingIn = true
        loginError = null
        loginProgress = 0f
        loginState.prepareCredentialsForLogin(user, pwd)

        scope.launch {
            loginStage = "认证中…"
            loginProgress = 0.1f
            try {
                withContext(Dispatchers.IO) {
                    loginState.ensureCampusDetected()
                    loginState.sessionManager?.purgeAnonymousSession()
                    loginState.sessionManager?.ensureSite(LoginType.JWXT, userInitiated = true)
                }
            } catch (e: Exception) {
                loginState.discardPreparedCredentials()
                isLoggingIn = false
                if (e is kotlinx.coroutines.CancellationException) throw e
                // 熔断已上＝CAS 明确判了密码错（包括原样重试被熔断拦下），直接说人话
                loginError = if (loginState.passwordInvalidatedLatch) "学号或密码错误，请检查后再试"
                else FriendlyError.of(e, "登录")
                return@launch
            }

            loginProgress = 1f
            // 先落库并把会话搬进账号命名空间，再让界面切成已登录
            accountManager.persistCurrentLogin(user, pwd, loginState.accountType)
            loginState.saveCredentials(user, pwd)
            isLoggingIn = false

            // ── 后台: 仅预热必要 SSO，其余子系统由用户进入时按需登录 ──
            // 姓名、头像来自学工档案，和一网通办互不依赖，两路同时开始：
            // 以前串在一网通办后面，它慢或者登不上时，头像和姓名要白等十几秒。
            // 而且要在预热（onWarmupRequest）之前发起：所有站点的 CAS 登录共用一把公平锁排队，
            // 先发起的先登，档案不该排在一串子系统预热后面。
            scope.launch(Dispatchers.IO) {
                try {
                    helloProfile = com.xjtu.toolbox.hello.HelloProfileStore
                        .ensure(ctx, loginState.sessionManager, force = true) { p ->
                            // 档案一到先上姓名、专业，头像下完再补
                            helloProfile = p
                            rememberRealName(p.name)
                        }
                    helloAvatar = com.xjtu.toolbox.hello.HelloProfileStore.cachedAvatar(ctx)
                } catch (_: Exception) { }
            }
            onWarmupRequest()
            scope.launch(Dispatchers.IO) {
                try {
                    val ywtbSite = loginState.sessionManager?.ensureSite(LoginType.YWTB)
                    if (ywtbSite != null && loginState.ywtbUserInfo == null) {
                        // 请求期间可能已经切走：记下发起时的账号与代数，晚到的结果直接丢。
                        val publishAccount = loginState.accountId
                        val publishEpoch = com.xjtu.toolbox.account.AccountContext.switchEpoch
                        val info = com.xjtu.toolbox.ywtb.YwtbApi(ywtbSite).getUserInfo()
                        if (!com.xjtu.toolbox.account.accountActivationUnchanged(
                                publishAccount, publishEpoch,
                                com.xjtu.toolbox.account.AccountContext.activeAccountId,
                                com.xjtu.toolbox.account.AccountContext.switchEpoch,
                            )
                        ) {
                            android.util.Log.w("ProfileTab", "ywtb result arrived after account switch; discard")
                            return@launch
                        }
                        loginState.ywtbUserInfo = info
                        // YWTB 拿到昵称后回写到 AccountStore
                        if (info.userName.isNotBlank()) accountManager.updateNickname(publishAccount, info.userName)
                        // 身份（本科生/研究生）以学校的登记为准，不劳用户自己在设置里选。
                        // identityTypeName 是一网通办返回的原字段，见 AccountType.fromIdentityName。
                        applyDetectedAccountType(ctx, loginState, info.identityTypeName)
                    }
                } catch (_: Exception) { }
            }
        }
    }

    // ── 头像裁剪 ──
    avatarCropUri?.let { cropUri ->
        com.xjtu.toolbox.ui.components.AvatarCropDialog(
            uri = cropUri,
            onCancel = { avatarCropUri = null },
            onConfirm = { bitmap ->
                avatarCropUri = null
                avatarSaving = true
                scope.launch {
                    val ok = com.xjtu.toolbox.hello.HelloProfileStore
                        .saveCustomAvatarBitmap(ctx, bitmap)
                    if (ok) {
                        helloAvatar = com.xjtu.toolbox.hello.HelloProfileStore.cachedAvatar(ctx)
                        hasCustomAvatar = true
                        avatarVersion++
                    }
                    avatarSaving = false
                    showAvatarSheet = false
                }
            },
        )
    }

    // ── 换头像弹窗 ──
    if (showAvatarSheet) {
        BackHandler { if (!avatarSaving) showAvatarSheet = false }
        OverlayDialog(
            show = true,
            title = "更换头像",
            summary = if (hasCustomAvatar) "只保存在本机，不会修改学校系统里的照片。可重新选择，或恢复为证件照。"
                      else "默认使用学工系统证件照。换成自己的图片只在本机生效，不会修改学校系统里的照片。",
            onDismissRequest = { if (!avatarSaving) showAvatarSheet = false }
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    text = if (avatarSaving) "处理中…" else "从相册选择",
                    onClick = {
                        if (!avatarSaving) {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
                if (hasCustomAvatar) {
                    TextButton(
                        text = "恢复默认头像",
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.error.copy(alpha = 0.10f),
                            textColor = MiuixTheme.colorScheme.error,
                        ),
                        onClick = {
                            if (!avatarSaving) {
                                com.xjtu.toolbox.hello.HelloProfileStore.clearCustomAvatar(ctx)
                                hasCustomAvatar = false
                                showAvatarSheet = false
                                scope.launch {
                                    helloAvatar = com.xjtu.toolbox.hello.HelloProfileStore.cachedAvatar(ctx)
                                    avatarVersion++
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                TextButton(
                    text = "取消",
                    onClick = { if (!avatarSaving) showAvatarSheet = false },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    // 已登录时后台补一次一网通办的基础信息（身份校正也在这里）
    if (loginState.isLoggedIn) {
        LaunchedEffect(loginState.hasCredentials) {
            if (loginState.ywtbUserInfo != null) return@LaunchedEffect
            if (!loginState.hasCredentials) return@LaunchedEffect
            // 同上：等这一页真显示了再登一网通办
            androidx.compose.runtime.snapshotFlow { pageVisible.value }.first { it }
            if (loginState.ywtbUserInfo != null) return@LaunchedEffect
            withContext(Dispatchers.IO) {
                val ywtbSite = runCatching { loginState.sessionManager?.ensureSite(LoginType.YWTB) }.getOrNull()
                if (ywtbSite != null && loginState.ywtbUserInfo == null) {
                    val publishAccount = loginState.accountId
                    val publishEpoch = com.xjtu.toolbox.account.AccountContext.switchEpoch
                    runCatching {
                        val info = com.xjtu.toolbox.ywtb.YwtbApi(ywtbSite).getUserInfo()
                        if (!com.xjtu.toolbox.account.accountActivationUnchanged(
                                publishAccount, publishEpoch,
                                com.xjtu.toolbox.account.AccountContext.activeAccountId,
                                com.xjtu.toolbox.account.AccountContext.switchEpoch,
                            )
                        ) {
                            android.util.Log.w("ProfileTab", "ywtb result arrived after account switch; discard")
                            return@runCatching
                        }
                        loginState.ywtbUserInfo = info
                        // 老用户不会再走一次首登流程，身份校正得在这儿也挂一次，
                        // 否则升级上来的人还停在当初手选的那个值上。
                        applyDetectedAccountType(ctx, loginState, info.identityTypeName)
                    }
                }
            }
        }
    }

    // 账号数、下载统计都在后台读一次：以前 accountCount() 直接写在组合里，每次重组都解析一遍加密账号库
    val accountCount by produceState(0, loginState.accountId) {
        value = withContext(Dispatchers.IO) { runCatching { accountManager.accountCount() }.getOrDefault(0) }
    }
    val downloadSummary by produceState<String?>(null, loginState.isLoggedIn) {
        if (!loginState.isLoggedIn) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val stats = com.xjtu.toolbox.media.AppDownloadManager.getInstance(ctx).getDownloadStats()
                val lms = com.xjtu.toolbox.lms.LmsDownloadStore.getAll(ctx).size
                buildString {
                    if (stats.downloadingCount > 0) append("${stats.downloadingCount} 个下载中")
                    if (stats.completedCount > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("${stats.completedCount} 个已完成")
                    }
                    if (lms > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("$lms 个课件")
                    }
                    if (isEmpty()) append("暂无下载")
                }
            }.getOrNull()
        }
    }

    val displayName = helloProfile?.name?.takeIf { it.isNotBlank() }
        ?: loginState.ywtbUserInfo?.userName ?: loginState.cachedNickname ?: loginState.activeUsername
    com.xjtu.toolbox.ui.components.ReportToPidai(
        title = "我的",
        screenshotAllowed = { loginState.isLoggedIn },
    ) {
        if (!loginState.isLoggedIn) return@ReportToPidai "未登录统一身份认证，页面上有账号密码输入框。"
        com.xjtu.toolbox.ui.components.pidaiSnapshot {
            note("已登录：$displayName（${loginState.activeUsername}，${loginState.accountType.displayName}）")
            helloProfile?.let { p ->
                val parts = listOfNotNull(
                    p.departmentName.takeIf { it.isNotBlank() },
                    p.academyName.takeIf { it.isNotBlank() },
                    p.professionName.takeIf { it.isNotBlank() },
                    p.className.takeIf { it.isNotBlank() },
                    p.campusName.takeIf { it.isNotBlank() },
                )
                if (parts.isNotEmpty()) note("学籍：" + parts.joinToString("｜"))
            }
            downloadSummary?.let { note("下载：$it") }
            if (accountCount > 0) note("已保存账号：$accountCount 个")
        }
    }

    // ── UI ──
    Column(
        Modifier
            .fillMaxSize()
            .then(if (scrollBehavior != null) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier)
            .overScrollVertical()
            .verticalScroll(com.xjtu.toolbox.ui.glass.rememberReportedScrollState(scrollBehavior))
    ) {
        // 玻璃顶栏：内容铺到顶栏下面，留白放在滚动内容里
        Spacer(Modifier.height(contentTopPadding))
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp),
        ) {
            ProfileHeroCard(
                isLoggedIn = loginState.isLoggedIn,
                name = displayName,
                // 学号和专业各占一行；专业太长时自己吃省略号
                subtitle = listOfNotNull(loginState.activeUsername, helloProfile?.professionName?.takeIf { it.isNotBlank() })
                    .joinToString("\n"),
                // 书院 + 班级（academyName 是书院，学院是 departmentName）；年级从学号就能看出来，不放
                tags = listOfNotNull(
                    helloProfile?.academyName?.takeIf { it.isNotBlank() },
                    helloProfile?.className?.takeIf { it.isNotBlank() },
                ),
                avatar = remember(helloAvatar) { helloAvatar?.asImageBitmap() },
                avatarVersion = avatarVersion,
                onAvatarClick = {
                    if (hasCustomAvatar) showAvatarSheet = true
                    else avatarPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onClick = { onNavigate(AppRoute.Accounts) },
                modifier = Modifier.enterOnce(0),
            )
            Spacer(Modifier.height(PROFILE_GAP))

            if (!loginState.isLoggedIn) {
                // ━━ 未登录 → 登录表单 ━━
                Column(
                    Modifier
                        .enterOnce(1)
                        .fillMaxWidth()
                        .squircleClip(PROFILE_RADIUS)
                        .background(AppCardColor)
                        .padding(20.dp)
                ) {
                    Text("统一身份认证", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.Bold)
                    Text(
                        "用学号（或手机号）和统一认证密码登录",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(18.dp))
                    TextField(
                        value = username,
                        onValueChange = { username = it; loginError = null },
                        label = "学号 / 手机号",
                        singleLine = true,
                        enabled = !isLoggingIn,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                    )
                    Spacer(Modifier.height(12.dp))
                    var passwordVisible by remember { mutableStateOf(false) }
                    TextField(
                        value = password,
                        onValueChange = { password = it; loginError = null },
                        label = "密码",
                        singleLine = true,
                        enabled = !isLoggingIn,
                        modifier = Modifier.fillMaxWidth().sensitive(),
                        visualTransformation = if (passwordVisible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (passwordVisible) "隐藏密码" else "显示密码"
                                )
                            }
                        }
                    )
                    if (loginError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(loginError!!, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(start = 4.dp))
                    }
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = {
                            if (username.isBlank() || password.isBlank()) {
                                loginError = "请输入学号和密码"
                                return@Button
                            }
                            loginAllSystems(username, password)
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        enabled = !isLoggingIn,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        if (isLoggingIn) {
                            CircularProgressIndicator(
                                size = 20.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                    foregroundColor = MiuixTheme.colorScheme.onPrimary
                                ),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(loginStage, color = MiuixTheme.colorScheme.onPrimary)
                        } else {
                            Text("登录", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                    if (isLoggingIn) {
                        Spacer(Modifier.height(14.dp))
                        val animatedProgress by animateFloatAsState(
                            targetValue = loginProgress,
                            animationSpec = tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                            label = "loginProgress"
                        )
                        LinearProgressIndicator(
                            progress = animatedProgress,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                backgroundColor = MiuixTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null, Modifier.size(12.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.6f))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "密码加密保存在本机，只发往学校统一认证",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.6f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.height(PROFILE_GAP))
                // 没登录的多半是新人：小贴士单独一组放在最前
                ProfileMenuGroup(Modifier.enterOnce(2)) { ProfileTipsRow(TINT_ORANGE, onNavigate) }

                Spacer(Modifier.height(PROFILE_GAP))
                ProfileMenuGroup(Modifier.enterOnce(2)) {
                    ProfileFeedbackRow(TINT_BLUE, onNavigate)
                }
            } else {
                // ━━ 已登录 ━━
                helloProfile?.takeIf { it.hasContent() }?.let { p ->
                    ProfileInfoCard(p, Modifier.enterOnce(1))
                    Spacer(Modifier.height(PROFILE_GAP))
                }

                if (loginState.accountType == AccountType.UNDERGRADUATE) {
                    var showCertificate by remember { mutableStateOf(false) }
                    // 学业进度、成绩单只放首页（首页保证带上，见 HomeLayoutStore.withEveryService）
                    Box {
                        ProfileMenuGroup(Modifier.enterOnce(2)) {
                            ProfileMenuRow(Icons.Default.School, TINT_TEAL, "在读证明", subtitle = "中文或中英文",
                                onClick = { showCertificate = true })
                        }
                        com.xjtu.toolbox.ui.components.AppDropdownMenu(
                            expanded = showCertificate,
                            onDismissRequest = { showCertificate = false },
                            morph = com.xjtu.toolbox.ui.components.MenuMorph.FromRow,
                        ) {
                            EnrollmentCertificate.entries.forEach { certificate ->
                                com.xjtu.toolbox.ui.components.AppDropdownOption(
                                    text = certificate.label,
                                    selected = false,
                                    onClick = {
                                        showCertificate = false
                                        onNavigate(AppRoute.Browser(certificate.url))
                                    },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(PROFILE_GAP))
                }

                ProfileMenuGroup(Modifier.enterOnce(3)) {
                    ProfileAccountsRow(TINT_INDIGO, accountCount, onNavigate)
                    MenuDivider()
                    ProfileDownloadsRow(TINT_ORANGE, downloadSummary, onNavigate)
                    MenuDivider()
                    ProfileMenuRow(
                        Icons.Default.Extension, TINT_TEAL, "插件",
                        onClick = { onNavigate(AppRoute.Plugins) },
                        subtitle = "给盒子加功能的小包",
                        route = AppRoute.Plugins,
                    )
                    MenuDivider()
                    ProfileTipsRow(TINT_ORANGE, onNavigate)
                }
                Spacer(Modifier.height(PROFILE_GAP))
                ProfileMenuGroup(Modifier.enterOnce(4)) {
                    ProfileFeedbackRow(TINT_BLUE, onNavigate)
                }
                Spacer(Modifier.height(PROFILE_GAP))

                // 退出登录单独一张：危险操作不和日常入口挤在一组里
                val showLogoutDialog = remember { mutableStateOf(false) }
                ProfileMenuGroup(Modifier.enterOnce(5)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = CouiPreferenceSpec.rowMinHeight)
                            .profilePressOverlay { showLogoutDialog.value = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout,
                                null,
                                Modifier.size(CouiPreferenceSpec.iconSize),
                                tint = MiuixTheme.colorScheme.error,
                            )
                            Spacer(Modifier.width(CouiPreferenceSpec.iconSpacing))
                            Text(
                                "退出登录",
                                fontSize = CouiPreferenceSpec.titleSize,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                }

                if (showLogoutDialog.value) {
                    BackHandler { showLogoutDialog.value = false }
                    OverlayDialog(
                        show = showLogoutDialog.value,
                        title = "确认退出",
                        summary = "账号和缓存会保留，之后可在「账号管理」一键切回。",
                        onDismissRequest = { showLogoutDialog.value = false }
                    ) {
                        Row(Modifier.fillMaxWidth()) {
                            TextButton(
                                text = "取消",
                                onClick = { showLogoutDialog.value = false },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(20.dp))
                            TextButton(
                                text = "退出登录",
                                onClick = {
                                    showLogoutDialog.value = false
                                    scope.launch { accountManager.logoutCurrent() }
                                },
                                modifier = Modifier.weight(1f),
                                colors = com.xjtu.toolbox.ui.components.appDangerTextButtonColors()
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(PROFILE_GAP + extraBottomPadding))
    }
}
