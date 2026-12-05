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
import androidx.compose.foundation.clickable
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
import top.yukonga.miuix.kmp.basic.HorizontalDivider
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
import com.xjtu.toolbox.account.AccountActivation
import com.xjtu.toolbox.account.applyDetectedAccountType
import com.xjtu.toolbox.hello.HelloProfileStore
import com.xjtu.toolbox.ywtb.YwtbApi
import com.xjtu.toolbox.account.profilePressOverlay
import com.xjtu.toolbox.nav.AppRoute

// ══════════════════════════════════════════
//  Tab 4 — 我的（含统一登录）
// ══════════════════════════════════════════

/**
 * 学籍档案卡。上半是 hello.xjtu.edu.cn 的学籍结构（字段缺失时整行不渲染——宁可少一行，
 * 也不要出现"专业：—"这种占位），下半是学工系统「基本信息」的分级资料（#721）：
 * 公开直接显示、个人遮挡点开看、敏感要系统验证且 60 秒自动隐藏。
 * hello 资料取不到时卡片上半不渲染，但学工资料仍独立可用——两个站点互不阻断。
 */
@Composable
private fun ProfileInfoCard(
    p: com.xjtu.toolbox.hello.HelloProfile?,
    accountId: String,
    fetchStudentInfo: suspend () -> StudentInfoDoc?,
    modifier: Modifier = Modifier,
) {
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
            subtitle = p?.departmentName?.takeIf { it.isNotBlank() },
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
                if (p != null) {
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

                SsInfoSection(accountId, fetchStudentInfo)
            }
        }
    }
}

/**
 * 学籍卡下半：学工系统「基本信息 · 家庭成员 · 教育经历」的分级展示（#721）。
 *
 * - 数据每次展开都现取（敏感字段不写任何本地缓存）；
 * - 公开字段直接显示；个人字段遮挡显示、点一下看完整；
 * - 敏感字段默认收起，点「验证查看」走系统锁屏验证（指纹 / 密码），通过后重新现取再展示，
 *   显示期间页面禁止截图（FLAG_SECURE），60 秒后自动隐藏；
 * - 分级按字段名写死（见 [StudentInfoPrivacy]），认不出的字段一律按敏感。
 */
@Composable
private fun SsInfoSection(
    accountId: String,
    fetchStudentInfo: suspend () -> StudentInfoDoc?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 状态全部绑账号 + 演示会话：切换账号或演示开关翻转时销毁重建，旧会话的资料与验证状态
    // 不会带过来（#721 / #843 CodeRabbit；DemoFlag.active 是 Compose 快照状态，可直接作 key）
    val demoSession = com.xjtu.toolbox.demo.DemoFlag.active
    var loading by remember(accountId, demoSession) { mutableStateOf(false) }
    var doc by remember(accountId, demoSession) { mutableStateOf<StudentInfoDoc?>(null) }
    var error by remember(accountId, demoSession) { mutableStateOf<String?>(null) }
    /** 敏感组是否已通过验证并展示；展示期间窗口加 FLAG_SECURE。 */
    var sensitiveRevealed by remember(accountId, demoSession) { mutableStateOf(false) }
    /** 这次展示的锚点：再次验证会更新它，60 秒计时跟着重置。 */
    var revealedAt by remember(accountId, demoSession) { mutableStateOf<Long?>(null) }
    /** 个人字段里被点开看完整的栏目名。 */
    var personalShown by remember(accountId, demoSession) { mutableStateOf(setOf<String>()) }

    fun load() {
        loading = true; error = null
        scope.launch {
            // 请求期间演示状态翻转：结果可能是真实资料，丢弃不显示（#843 CodeRabbit）
            val demoAtStart = com.xjtu.toolbox.demo.DemoFlag.active
            try {
                val fetched = fetchStudentInfo()
                if (com.xjtu.toolbox.demo.DemoFlag.active != demoAtStart) return@launch
                doc = fetched
                error = if (doc == null) "暂时取不到学工资料，可能没登录统一认证" else null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message?.take(80) ?: "取数失败"
            } finally {
                loading = false
            }
        }
    }

    // 每次展开卡片 / 切换账号 / 演示开关翻转都重新现取：不做任何本地缓存
    LaunchedEffect(accountId, demoSession) { load() }

    // 敏感字段显示 60 秒后自动隐藏；重新验证会重置计时
    LaunchedEffect(revealedAt) {
        if (revealedAt != null) {
            kotlinx.coroutines.delay(60_000)
            sensitiveRevealed = false
            revealedAt = null
        }
    }

    // 敏感字段展示期间禁止截图 / 概览（FLAG_SECURE）
    DisposableEffect(sensitiveRevealed) {
        var c: android.content.Context? = context
        while (c != null && c !is android.app.Activity && c is android.content.ContextWrapper) c = c.baseContext
        val window = (c as? android.app.Activity)?.window
        if (sensitiveRevealed) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            // 验证通过：重新现取再展示（每次查看都现取），并重置 60 秒计时
            scope.launch {
                loading = true
                try {
                    // 取数期间演示状态翻转：结果可能是真实资料，丢弃不显示（#843 CodeRabbit）
                    val demoAtStart = com.xjtu.toolbox.demo.DemoFlag.active
                    val fetched = fetchStudentInfo()
                    if (com.xjtu.toolbox.demo.DemoFlag.active != demoAtStart) return@launch
                    doc = fetched
                    if (doc != null) {
                        sensitiveRevealed = true
                        revealedAt = android.os.SystemClock.elapsedRealtime()
                    } else {
                        error = "暂时取不到学工资料"
                    }
                } finally {
                    loading = false
                }
            }
        }
    }

    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)

        Text(
            "学工档案",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )

        when {
            loading -> Text(
                "正在读取学工资料…",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            error != null -> Text(error!!, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error, modifier = Modifier.clickable { load() })
            doc == null -> {}
            else -> {
                val d = doc!!
                val base = d.parts.firstOrNull { !it.restricted }
                val restricted = d.parts.filter { it.restricted }
                val baseRows = base?.rows.orEmpty().flatten()
                val public = baseRows.filter { it.level == StudentFieldLevel.PUBLIC }
                val personal = baseRows.filter { it.level == StudentFieldLevel.PERSONAL }
                val baseSensitive = baseRows.filter { it.level == StudentFieldLevel.SENSITIVE }

                public.forEach { InfoLine(it.caption, it.value) }
                personal.forEach { field ->
                    val shown = field.caption in personalShown
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            personalShown = if (shown) personalShown - field.caption else personalShown + field.caption
                        },
                    ) {
                        InfoLabel(field.caption)
                        Text(
                            if (shown) field.value else StudentInfoPrivacy.maskValue(field.value),
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (shown) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (shown) "隐藏" else "显示",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 6.dp).size(14.dp),
                        )
                    }
                }

                // 敏感组：基本信息里的敏感字段 + 家庭成员 + 教育经历，验证后才展开
                val hasSensitive = baseSensitive.isNotEmpty() || restricted.any { it.rows.isNotEmpty() }
                if (hasSensitive && !sensitiveRevealed) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val km = context.getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                            if (km == null || !km.isKeyguardSecure) {
                                error = "这台手机没设置锁屏密码或指纹，无法验证；请先在系统里设置锁屏"
                            } else {
                                val intent = km.createConfirmDeviceCredentialIntent("查看敏感信息", "验证后将显示身份证号、家庭成员等敏感字段，60 秒后自动隐藏")
                                authLauncher.launch(intent)
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(14.dp))
                        Text(
                            "敏感信息 · 点击验证后查看",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                if (sensitiveRevealed) {
                    baseSensitive.forEach { InfoLine(it.caption, it.value, copyable = false) }
                    restricted.forEach { part ->
                        part.rows.forEachIndexed { index, row ->
                            if (part.rows.size > 1) {
                                Text(
                                    "${part.title} ${index + 1}",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            row.forEach { field -> InfoLine(field.caption, field.value, copyable = false) }
                        }
                    }
                    Text(
                        "敏感信息 60 秒后自动隐藏；显示期间本页禁止截图",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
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
/** [copyable] = false 时不响应长按复制：敏感值明文只活在受保护的展示里，不进剪贴板。 */
private fun InfoLine(label: String, value: String, copyable: Boolean = true) {
    val copy = rememberCopyText()
    Row(
        if (copyable) Modifier.fillMaxWidth().copyOnLongPress(value, copy)
        else Modifier.fillMaxWidth()
    ) {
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
    var refreshAfterLogin by remember { mutableStateOf<AccountActivation?>(null) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginProgress by remember { mutableStateOf(0f) }   // 0.0 ~ 1.0
    var loginStage by remember { mutableStateOf("") }       // 当前步骤描述

    // ── 个人档案（hello.xjtu.edu.cn）──
    // 缓存优先：进页面先把磁盘上的读出来立刻渲染，再按新鲜度决定要不要静默刷新，
    // 全程不阻塞 UI，也不显示加载态——拿不到就退回原有的 YWTB 基础信息。
    val ctx = LocalContext.current
    // 只在副作用里等它变真，组合里不读（读了整页每次切底栏都重组）
    val pageVisible = com.xjtu.toolbox.ui.components.LocalPageVisible.current
    val demoMode = com.xjtu.toolbox.demo.DemoFlag.active
    var helloProfile by remember(loginState.accountId, demoMode) {
        mutableStateOf(loginState.accountId.takeUnless { demoMode }?.takeIf { it.isNotBlank() }?.let { HelloProfileStore.cached(ctx, it) })
    }
    // 头像在下面的 LaunchedEffect 里于 IO 线程解码，组合时不读盘
    var helloAvatar by remember(loginState.accountId, demoMode) { mutableStateOf<android.graphics.Bitmap?>(null) }

    /**
     * 学工档案拿到的姓名同时记成账号昵称。档案缓存在 cacheDir，会被系统清理、升级清缓存
     * 抹掉；昵称以前只从一网通办来，而一网通办经常登不上，两头都落空时"我的"页就只剩学号。
     */
    fun rememberRealName(accountId: String, name: String?) {
        // 演示模式（#843）：假档案的姓名不落昵称存储，避免污染真实账号
        if (com.xjtu.toolbox.demo.DemoFlag.active) return
        if (name.isNullOrBlank() || name == loginState.cachedNickname) return
        loginState.cachedNickname = name
        credentialStore.saveNickname(name)
        accountManager.updateNickname(accountId, name)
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

    suspend fun refreshHello(activation: AccountActivation, force: Boolean = false) {
        val session = com.xjtu.toolbox.demo.DemoFlag.session
        if (session.active) return
        val profile = HelloProfileStore.ensure(ctx, accountManager, force = force, expected = activation)
            ?: withContext(Dispatchers.IO) { HelloProfileStore.cached(ctx, activation.accountId) }
        if (com.xjtu.toolbox.demo.DemoFlag.session != session) return
        val avatar = withContext(Dispatchers.IO) { HelloProfileStore.cachedAvatarFor(ctx, activation.accountId) }
        accountManager.withActivation(activation) {
            if (com.xjtu.toolbox.demo.DemoFlag.session != session) return@withActivation
            helloProfile = profile
            helloAvatar = avatar
            rememberRealName(activation.accountId, profile?.name)
        }
    }

    suspend fun refreshYwtb(activation: AccountActivation) = withContext<Unit>(Dispatchers.IO) {
        val session = com.xjtu.toolbox.demo.DemoFlag.session
        if (session.active || loginState.ywtbUserInfo != null || !accountManager.isCurrentActivation(activation)) return@withContext
        try {
            val site = accountManager.sessionManager.ensureSite(LoginType.YWTB)
            if (com.xjtu.toolbox.demo.DemoFlag.session != session || !accountManager.isCurrentActivation(activation)) return@withContext
            val info = YwtbApi(site).getUserInfo()
            accountManager.withActivation(activation) {
                if (com.xjtu.toolbox.demo.DemoFlag.session != session || loginState.ywtbUserInfo != null) return@withActivation
                loginState.ywtbUserInfo = info
                rememberRealName(activation.accountId, info.userName)
                applyDetectedAccountType(ctx, loginState, activation.accountId, info.identityTypeName)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("ProfileTab", "YWTB profile refresh failed", e)
        }
    }

    val accountId = loginState.accountId
    // key 带上演示状态（DemoFlag.active 是 Compose 快照状态，#843）：
    // 开关演示模式时这里重跑，学籍卡在真档案与「小岱」之间即时切换
    LaunchedEffect(accountId, isLoggingIn, com.xjtu.toolbox.demo.DemoFlag.active) {
        // 等登录流程交出本次激活，再用新账号这一轮组合的档案和头像状态刷新。
        if (demoMode || isLoggingIn || accountId.isBlank()) return@LaunchedEffect
        accountManager.captureActivation()?.takeIf { it.accountId == accountId }?.let { initial ->
            val avatar = withContext(Dispatchers.IO) { HelloProfileStore.cachedAvatarFor(ctx, accountId) }
            accountManager.withActivation(initial) {
                helloAvatar = avatar
                hasCustomAvatar = HelloProfileStore.hasCustomAvatar(ctx)
            }
        }
        val justLoggedIn = refreshAfterLogin?.takeIf { it.accountId == accountId }
        if (justLoggedIn == null || !accountManager.isCurrentActivation(justLoggedIn)) {
            androidx.compose.runtime.snapshotFlow { pageVisible.value }.first { it }
        }
        val activation = accountManager.captureActivation()?.takeIf { it.accountId == accountId }
            ?: return@LaunchedEffect
        launch { refreshHello(activation, force = activation == justLoggedIn) }
        launch { refreshYwtb(activation) }
    }

    // 智能登录：JWXT→核心登录→YWTB后台
    fun loginAllSystems(user: String, pwd: String) {
        val user = user.trim()
        isLoggingIn = true
        loginError = null
        loginProgress = 0f

        scope.launch {
            loginStage = "认证中…"
            loginProgress = 0.1f
            try {
                refreshAfterLogin = accountManager.loginFromProfile(loginState, user, pwd)
            } catch (e: Exception) {
                isLoggingIn = false
                if (e is kotlinx.coroutines.CancellationException) throw e
                // 熔断已上＝CAS 明确判了密码错（包括原样重试被熔断拦下），直接说人话
                loginError = if (loginState.passwordInvalidatedLatch) "学号或密码错误，请检查后再试"
                else FriendlyError.of(e, "登录")
                return@launch
            }

            loginProgress = 1f
            isLoggingIn = false
            onWarmupRequest()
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

    // 演示模式（#843）：英雄卡姓名/学号用演示值，真实昵称与学号不上屏
    val showProfile = demoMode || loginState.isLoggedIn
    val displayProfile = if (demoMode) com.xjtu.toolbox.demo.DummyProfile.hello else helloProfile
    val displayName = if (demoMode) com.xjtu.toolbox.demo.DummyStudent.NAME
        else helloProfile?.name?.takeIf { it.isNotBlank() }
            ?: loginState.ywtbUserInfo?.userName ?: loginState.cachedNickname ?: loginState.activeUsername
    com.xjtu.toolbox.ui.components.ReportToPidai(
        title = "我的",
        screenshotAllowed = { loginState.isLoggedIn && !com.xjtu.toolbox.demo.DemoFlag.active },
    ) {
        if (com.xjtu.toolbox.demo.DemoFlag.active) return@ReportToPidai "正在展示演示账号小岱。"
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
                isLoggedIn = showProfile,
                name = displayName,
                // 学号和专业各占一行；专业太长时自己吃省略号
                subtitle = listOfNotNull(
                    if (demoMode) com.xjtu.toolbox.demo.DummyStudent.STUDENT_NO else loginState.activeUsername,
                    displayProfile?.professionName?.takeIf { it.isNotBlank() },
                ).joinToString("\n"),
                // 书院 + 班级（academyName 是书院，学院是 departmentName）；年级从学号就能看出来，不放
                tags = listOfNotNull(
                    displayProfile?.academyName?.takeIf { it.isNotBlank() },
                    displayProfile?.className?.takeIf { it.isNotBlank() },
                ),
                avatar = if (demoMode) null else remember(helloAvatar) { helloAvatar?.asImageBitmap() },
                avatarVersion = avatarVersion,
                onAvatarClick = if (demoMode) null else fun() {
                    if (hasCustomAvatar) showAvatarSheet = true
                    else avatarPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onClick = { onNavigate(AppRoute.Accounts) },
                modifier = Modifier.enterOnce(0),
            )
            Spacer(Modifier.height(PROFILE_GAP))

            if (!showProfile) {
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
                // 演示模式（#843）：明确告知当前看到的是假账号「小岱」的数据，避免误当真
                if (com.xjtu.toolbox.demo.DemoFlag.active) {
                    Text(
                        "演示模式：页面数据为演示账号「小岱」（8073686573）",
                        style = MiuixTheme.textStyles.footnote2,
                        color = TINT_ORANGE,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                    Spacer(Modifier.height(PROFILE_GAP))
                }
                // 学籍卡不依赖 hello 资料加载成功：hello 挂了学工资料也要能看（#721 CodeRabbit）
                ProfileInfoCard(
                    displayProfile?.takeIf { it.hasContent() },
                    accountId = loginState.accountId,
                    fetchStudentInfo = { StudentInfoSource.fetch(loginState) },
                    modifier = Modifier.enterOnce(1),
                )
                Spacer(Modifier.height(PROFILE_GAP))

                // #720：在读证明收进首页「证明材料」，这里不再单列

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
                if (loginState.isLoggedIn) ProfileMenuGroup(Modifier.enterOnce(5)) {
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

                if (loginState.isLoggedIn && showLogoutDialog.value) {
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
