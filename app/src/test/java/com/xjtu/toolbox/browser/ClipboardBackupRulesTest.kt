package com.xjtu.toolbox.browser

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * #1131 审核：剪贴板识别落盘的 `school_link_clipboard` 偏好文件存着「上一次提醒过的目标地址」（可能带路径 / 参数）
 * 和开关，页面承诺「只在本机」，不能跟着系统云备份或换机迁移走。
 * 所以 `data_extraction_rules.xml` 的 `<cloud-backup>` 与 `<device-transfer>` 都必须排除它——这里扫源文件拦一道，
 * 谁以后把它从规则里删掉，单测先红。
 */
class ClipboardBackupRulesTest {
    private val rules: Element = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/xml/data_extraction_rules.xml"))
        .documentElement

    private fun Element.sections(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }
            .filter { it.nodeType == Node.ELEMENT_NODE && (it as Element).tagName == tag }
            .map { it as Element }

    private fun Element.excludedSharedPrefPatterns(): List<String> =
        sections("exclude")
            .filter { it.getAttribute("domain") == "sharedpref" }
            .map { it.getAttribute("path") }

    /** 规则里的通配写法（`xxx*`）是否覆盖到给定的偏好文件名。 */
    private fun List<String>.covers(prefFile: String): Boolean = any { pattern ->
        val star = pattern.indexOf('*')
        when {
            star < 0 -> pattern == prefFile || pattern == prefFile.removeSuffix(".xml")
            else -> {
                val prefix = pattern.substring(0, star).removeSuffix(".xml")
                prefFile.startsWith(prefix)
            }
        }
    }

    @Test fun clipboardLinkPrefsAreExcludedFromCloudBackupAndDeviceTransfer() {
        val prefFile = "school_link_clipboard.xml"
        listOf("cloud-backup", "device-transfer").forEach { section ->
            val blocks = rules.sections(section)
            assertTrue("规则里应有 <$section>", blocks.isNotEmpty())
            blocks.forEach { block ->
                assertTrue(
                    "<$section> 必须排除 school_link_clipboard：${block.excludedSharedPrefPatterns()}",
                    block.excludedSharedPrefPatterns().covers(prefFile),
                )
            }
        }
        // 既有凭据类排除还在（没有把整块规则改坏）
        val cloud = rules.sections("cloud-backup").first()
        assertTrue(cloud.excludedSharedPrefPatterns().any { it.startsWith("xjtu_credentials") })
    }
}
