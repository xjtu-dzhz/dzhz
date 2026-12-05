package com.xjtu.toolbox.growth

import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Html
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream
import java.time.LocalDate

/** 用户选择保存位置后导出当前学校返回的档案。无个人资料临时文件，也不冒充学校证明。 */
internal fun writeGrowthArchive(output: OutputStream, data: GrowthBusinessPage) {
    require(data.sections.any { it.items.isNotEmpty() }) { "没有可导出的学校档案" }
    val pdf = PdfDocument(); var page: PdfDocument.Page? = null; var number = 0; var y = 45
    fun nextPage() {
        page?.let(pdf::finishPage); number++
        page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()); y = 45
    }
    fun text(raw: String, bold: Boolean = false, size: Float = 11f) {
        val clean = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim().ifBlank { "未填写" }
        val paint = TextPaint().apply { color = android.graphics.Color.BLACK; textSize = size; isAntiAlias = true; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        val layout = StaticLayout.Builder.obtain(clean, 0, clean.length, paint, 505).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(4f, 1f).build()
        for (line in 0 until layout.lineCount) {
            val top = layout.getLineTop(line); val bottom = layout.getLineBottom(line); val height = bottom - top
            if (page == null || y + height > 795) nextPage()
            val canvas = checkNotNull(page).canvas; canvas.save(); canvas.clipRect(45, y, 550, y + height); canvas.translate(45f, (y - top).toFloat()); layout.draw(canvas); canvas.restore(); y += height
        }
        y += if (bold) 8 else 5
    }
    try {
        text("学生成长档案", bold = true, size = 19f)
        text("导出日期：${LocalDate.now()}。岱宗盒子依据学校返回数据整理；本文件不是学校盖章证明。", size = 9f)
        data.sections.forEach { section ->
            if (section.items.isNotEmpty()) {
                y += 12; text(section.title, bold = true, size = 14f)
                section.items.forEachIndexed { index, item ->
                    if (section.items.size > 1) text("${index + 1}. ${item.title}", bold = true)
                    // 分级按字段名从严（#721）：敏感字段不进导出，个人级字段遮挡后再保存
                    item.values.forEach { (caption, value) ->
                        when (com.xjtu.toolbox.profile.StudentInfoPrivacy.levelOf(caption)) {
                            com.xjtu.toolbox.profile.StudentFieldLevel.SENSITIVE -> {}
                            com.xjtu.toolbox.profile.StudentFieldLevel.PERSONAL ->
                                text("$caption：${com.xjtu.toolbox.profile.StudentInfoPrivacy.maskValue(value)}")
                            com.xjtu.toolbox.profile.StudentFieldLevel.PUBLIC -> text("$caption：$value")
                        }
                    }
                    y += 7
                }
            }
        }
        page?.let(pdf::finishPage); page = null; pdf.writeTo(output)
    } finally { if (page != null) pdf.finishPage(checkNotNull(page)); pdf.close() }
}
