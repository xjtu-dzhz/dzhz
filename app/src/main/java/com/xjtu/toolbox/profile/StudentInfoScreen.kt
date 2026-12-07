package com.xjtu.toolbox.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.PROFILE_RADIUS
import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.demo.DemoStudent
import com.xjtu.toolbox.hello.HelloProfileStore
import com.xjtu.toolbox.platform.copyOnLongPress
import com.xjtu.toolbox.platform.rememberCopyText
import com.xjtu.toolbox.platform.rememberPhoneDialer
import com.xjtu.toolbox.ui.components.AppCardColor
import com.xjtu.toolbox.ui.components.AppDropdownMenu
import com.xjtu.toolbox.ui.components.AppDropdownMenuItem
import com.xjtu.toolbox.ui.components.AppPageScaffold
import com.xjtu.toolbox.ui.components.CouiPreferenceSpec
import com.xjtu.toolbox.ui.glass.GlassTopAppBar
import com.xjtu.toolbox.ui.glass.glassSource
import com.xjtu.toolbox.ui.glass.glassTop
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior
import com.xjtu.toolbox.ui.glass.rememberPageGlass
import com.xjtu.toolbox.ui.glass.rememberReportedScrollState
import com.xjtu.toolbox.util.toDialableTels
import com.xjtu.toolbox.util.withXianAreaCode
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * 学籍信息页（#857，从「我的」页移出）。上半是 hello.xjtu.edu.cn 的学籍结构（字段缺失时整行不渲染——
 * 宁可少一行，也不要出现"专业：—"这种占位），下半是学工系统「基本信息」的分级资料（#721）：
 * 公开直接显示、个人遮挡点开看、敏感要系统验证且 60 秒自动隐藏。
 * hello 资料取不到时上半不渲染，但学工资料仍独立可用——两个站点互不阻断。
 */
@Composable
fun StudentInfoScreen(
    loginState: AppLoginState,
    accountManager: com.xjtu.toolbox.account.AccountManager,
    demo: DemoStudent?,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val accountId = if (demo == null) loginState.accountId else com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
    var profile by remember(accountId) {
        mutableStateOf(if (demo != null) com.xjtu.toolbox.hello.HelloProfile(
            name = demo.name, sno = demo.studentId, departmentName = demo.department,
            professionName = demo.major, className = demo.className, academyName = demo.academy,
            campusName = demo.campus, grade = demo.grade, schoolingLen = demo.schoolingYears, cardId = demo.cardNumber,
        ) else accountId.takeIf { it.isNotBlank() }?.let { HelloProfileStore.cached(ctx, it) })
    }
    LaunchedEffect(accountId) {
        if (demo == null && accountId.isNotBlank()) HelloProfileStore.ensure(ctx, accountManager)?.let { profile = it }
    }
    val p = profile?.takeIf { it.hasContent() }
    val fetchStudentInfo: (suspend () -> StudentInfoDoc?)? =
        { if (demo == null) StudentInfoSource.fetch(loginState) else StudentInfoSource.demo(demo) }

    // 给小岱只报 hello 的学籍结构：不登记的话会走页面文本回退，把学工档案里的敏感值一并读走
    com.xjtu.toolbox.ui.components.ReportToPidai(title = "学籍信息", screenshotAllowed = { false }) {
        com.xjtu.toolbox.ui.components.pidaiSnapshot {
            p?.let {
                val parts = listOf(it.departmentName, it.academyName, it.professionName, it.className, it.campusName)
                    .filter { v -> v.isNotBlank() }
                if (parts.isNotEmpty()) note("学籍：" + parts.joinToString("｜"))
            }
            note("学工档案（含个人与敏感字段）不提供给小岱")
        }
    }

    val glass = rememberPageGlass()
    val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar("学籍信息", glass = glass, scrollBehavior = scroll, onBack = onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .nestedScroll(scroll.nestedScrollConnection)
                .overScrollVertical()
                .glassSource(glass)
                .verticalScroll(rememberReportedScrollState(scroll))
                .padding(horizontal = 16.dp)
                .padding(top = padding.glassTop(glass) + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            // 行距统一 8dp，导师一组再多空 6dp
            Column(
                Modifier
                    .fillMaxWidth()
                    .squircleClip(PROFILE_RADIUS)
                    .background(AppCardColor)
                    .padding(horizontal = CouiPreferenceSpec.rowPaddingHorizontal, vertical = 14.dp),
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

                if (fetchStudentInfo != null) SsInfoSection(accountId, fetchStudentInfo)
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
    // 状态全部绑账号：切换账号时销毁重建，旧账号的资料与验证状态不会带过来（#721 CodeRabbit）
    var loading by remember(accountId) { mutableStateOf(false) }
    var doc by remember(accountId) { mutableStateOf<StudentInfoDoc?>(null) }
    var error by remember(accountId) { mutableStateOf<String?>(null) }
    /** 敏感组是否已通过验证并展示；展示期间窗口加 FLAG_SECURE。 */
    var sensitiveRevealed by remember(accountId) { mutableStateOf(false) }
    /** 这次展示的锚点：再次验证会更新它，60 秒计时跟着重置。 */
    var revealedAt by remember(accountId) { mutableStateOf<Long?>(null) }
    /** 个人字段里被点开看完整的栏目名。 */
    var personalShown by remember(accountId) { mutableStateOf(setOf<String>()) }

    fun load() {
        loading = true; error = null
        scope.launch {
            try {
                doc = fetchStudentInfo()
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

    // 每次展开卡片 / 切换账号都重新现取：不做任何本地缓存
    LaunchedEffect(accountId) { load() }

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
                    doc = fetchStudentInfo()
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
                            "验证后查看",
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
