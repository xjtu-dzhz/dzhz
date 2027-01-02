package com.xjtu.toolbox.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.l10n.AppLanguage
import com.xjtu.toolbox.l10n.AppLocale
import com.xjtu.toolbox.mail.MailAccount
import com.xjtu.toolbox.mail.MailAccountStore
import com.xjtu.toolbox.mail.MailScreen
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import io.github.dzhz.ui.theme.DzhzTheme
import java.io.File
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/** 学校邮箱离线预览：绑定、列表、正文、写信，手机、平板和深色。邮件是编的，不联网。 */
@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    AppLocale.setPreference(AppLanguage.ZH_CN, persist = false)
    val output = File(args.firstOrNull() ?: "build/mail-preview").apply { mkdirs() }
    val unbound = object : MailAccountStore {
        override fun load(): MailAccount? = null
        override fun save(account: MailAccount) = Unit
        override fun clear() = Unit
    }

    // 文字按钮认文字，图标按钮认说明
    fun SemanticsNode.says(label: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { label in it.text } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { label in it } ||
            children.any { it.says(label) }

    fun find(root: SemanticsNode, label: String): SemanticsNode? =
        root.children.firstNotNullOfOrNull { find(it, label) }
            ?: root.takeIf { it.config.getOrNull(SemanticsActions.OnClick) != null && it.says(label) }

    fun capture(name: String, width: Int = 824, height: Int = 1830, scale: Float = 2f, dark: Boolean = false, bind: Boolean = false, clicks: List<String> = emptyList()) {
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        lateinit var scene: ImageComposeScene
        var clock = 0L
        fun play(frames: Int) = repeat(frames) {
            Thread.sleep(60)
            clock += 100_000_000L
            SwingUtilities.invokeAndWait { scene.render(clock) }
        }
        SwingUtilities.invokeAndWait {
            scene = ImageComposeScene(width, height, Density(scale)) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    XJTUToolBoxTheme(darkModeOverride = if (dark) "dark" else "light") {
                        Box(Modifier.fillMaxSize().background(DzhzTheme.colors.page)) {
                            MailScreen(
                                accountId = "preview", isDemo = !bind, accountStore = { unbound },
                                onBack = {}, onOpenUrl = {}, saveAttachment = { _, _, _ -> },
                            )
                        }
                    }
                }
            }
            scene.render(0)
        }
        play(20)
        for (label in clicks) {
            SwingUtilities.invokeAndWait {
                val target = scene.semanticsOwners.reversed().firstNotNullOfOrNull { find(it.rootSemanticsNode, label) }
                requireNotNull(target) { "$name：找不到 $label" }.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
            }
            play(20)
        }
        SwingUtilities.invokeAndWait {
            File(output, name).writeBytes(requireNotNull(scene.render(clock).encodeToData()).bytes)
            scene.close()
        }
        println("wrote $name")
    }

    val notice = "关于期末考试安排的通知"
    capture("bind.png", bind = true)
    capture("list.png")
    capture("detail.png", clicks = listOf(notice))
    capture("reply.png", clicks = listOf(notice, "回复"))
    capture("compose.png", clicks = listOf("写邮件"))
    capture("list-dark.png", dark = true)
    capture("detail-dark.png", dark = true, clicks = listOf(notice))
    capture("tablet.png", width = 1280, height = 800, scale = 1f)
    exitProcess(0)
}
