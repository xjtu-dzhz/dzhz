package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.card.MEAL_HOURS

// 吃饭的几页和版权页，年度、学期两份札记共用。底色、点缀色由各自的页面给，文案规矩同 YearReportHtml 开头写的。

/** 两份札记对这段日子和前后两半的叫法。 */
internal enum class MealSpan(val whole: String, val first: String, val second: String, val shareNote: String) {
    YEAR("这一年", "上半年", "下半年", "百分比是占那半年全部顿数的多少，寒暑假长短不影响。"),
    TERM("这学期", "前半学期", "后半学期", "百分比是占那半学期全部顿数的多少，前后两半按天数对半分。"),
}

/** 先猜再翻：点了哪个都翻开；分享和导出的图里直接是翻开的样子。第一名要明显、选项要够，不然没得猜。 */
internal fun MealStory.guessSlide(span: MealSpan, from: String, to: String, accent: String): String? {
    val top = canteens.take(4)
    if (top.size < 3 || top[0].second < 10 || top[0].second == top[1].second) return null
    val (answer, times) = top[0]
    return slide("先猜一下", from, to, accent, null) {
        lead("bowl", "先猜一下")
        raw("<div class=\"gs-q\">${span.whole}，<br>你在哪儿吃得最多？</div>")
        raw(buildString {
            append("<div class=\"gs\"><div class=\"gs-l\">")
            // 按名字排，不让位置漏了答案
            top.sortedBy { it.first }.forEach { (name, n) ->
                append("<button type=\"button\" class=\"gs-o${if (name == answer) " right" else ""}\" data-n=\"$n\"><span>${esc(name)}</span><em>$n 次</em></button>")
            }
            append("</div><p class=\"gs-a\">是${esc(answer)}，$times 次</p></div>")
        })
        foot("同一顿在同一个食堂刷几次卡，只算去了一次。")
    }
}

internal fun MealStory.monthlySlide(from: String, to: String, accent: String): String? {
    if (monthly.isEmpty()) return null
    val (often, months) = monthly.groupingBy { it.place }.eachCount().maxBy { it.value }
    return slide("每个月的窗口", from, to, accent, null) {
        lead("store", "每个月吃得最多的")
        raw(monthly.joinToString("", "<ol class=\"mp\">", "</ol>") {
            "<li style=\"--c:${MONTH_COLORS[it.month - 1]}\"><b>${it.month} 月</b><span>${esc(it.place)}</span><em>${it.times} 次</em></li>"
        })
        streak?.let { streakNote(it) }
        quote(when {
            months >= 3 -> "有 $months 个月都是$often，换口味这事你不着急"
            monthly.map { it.place }.distinct().size == monthly.size -> "${monthly.size} 个月换了 ${monthly.size} 家，没有哪家留得住你"
            else -> "一年就是这么吃过来的"
        })
    }
}

private fun SlideBuilder.streakNote(s: PlaceStreak) =
    note("flame", "${s.from.md()}起，连着 ${s.days} 天都吃${s.place}，那几天大概别的都不想吃")

internal fun MealStory.changedSlide(span: MealSpan, from: String, to: String, accent: String): String? {
    if (faded == null && more == null && less == null) return null
    return slide("口味换了", from, to, accent, null) {
        lead("store", when {
            faded == null && less == null -> "去多了的"
            faded == null && more == null -> "去少了的"
            faded == null -> "去多了的，和去少了的"
            more != null -> "去多了的，和不去了的"
            less != null -> "去少了的，和不去了的"
            else -> "不去了的"
        })
        faded?.let { f ->
            val months = if (f.first.monthNumber == f.last.monthNumber) "${f.first.monthNumber} 月" else "${f.first.monthNumber} 月到 ${f.last.monthNumber} 月"
            big(f.place, 30)
            body("$months，你去了 ${f.times} 次。${f.last.md()}之后，再没去过")
        }
        for (share in listOfNotNull(more, less)) {
            section(share.name)
            hbar(span.first, "${share.before}%", share.before / 100f)
            hbar(span.second, "${share.after}%", share.after / 100f)
        }
        // 年度的写在每月那页，没有那页才写在这儿
        if (span == MealSpan.TERM || monthly.isEmpty()) streak?.let { streakNote(it) }
        quote(changedLine(span, more, less) ?: "是吃腻了，还是那个窗口换人了？")
        if (more != null || less != null) foot(span.shareNote)
    }
}

/** 收尾那句得和上面的百分比对得上：两家真换了位次才说换了，前一半几乎没去过才说才吃熟。 */
internal fun changedLine(span: MealSpan, more: CanteenShare?, less: CanteenShare?): String? = when {
    more != null && less != null -> when {
        less.before >= 20 && more.after >= 20 && less.before > more.before && more.after > less.after ->
            "${span.first}常去${less.name}，${span.second}常去${more.name}，也说不上是哪天换的"
        // 少了三分之一以上就不算没落下
        less.after >= more.after && less.after * 3 >= less.before * 2 -> "${span.second}往${more.name}跑得勤了，${less.name}也没落下"
        else -> "${more.name}越去越多，${less.name}越去越少"
    }
    more != null -> if (more.before <= 10) "${more.name}是${span.second}才吃熟的" else "${more.name}越吃越顺口，${span.second}去得更勤了"
    less != null -> "${less.name}${span.second}去得少了，可能只是不顺路了"
    else -> null
}

internal const val MEAL_HOURS_NOTE = "5 点到 11 点算早餐，11 点到 15 点算午餐，17 点到 22 点算晚餐。"

/** 三顿各一条时间轴，标出最早、一般、最晚。 */
internal fun SlideBuilder.clockLines(clocks: List<MealClock>) = raw(clocks.joinToString("") { c ->
    val hours = MEAL_HOURS.getValue(c.slot)
    val start = hours.first * 60
    val span = (hours.last + 1) * 60 - start
    fun at(minute: Int) = "left:${((minute - start) * 100 / span).coerceIn(0, 100)}%"
    "<div class=\"mc\"><div class=\"mc-h\"><b>${c.slot}</b><span>一般 <em>${c.usual.clockText()}</em></span></div>" +
        "<div class=\"mc-x\"><i style=\"${at(c.earliest)}\"></i><i class=\"u\" style=\"${at(c.usual)}\"></i><i style=\"${at(c.latest)}\"></i></div>" +
        "<div class=\"mc-l\"><span>最早 ${c.earliest.clockText()}</span><span>最晚 ${c.latest.clockText()}</span></div></div>"
})

internal fun MealStory.clockSlide(from: String, to: String, accent: String): String? {
    if (clocks.isEmpty()) return null
    return slide("一般几点吃饭", from, to, accent, null) {
        lead("clock", "一般几点吃饭")
        clockLines(clocks)
        if (clocks.none { it.slot == "早餐" }) note("sunrise", "早饭记到的太少，凑不出一个“一般”")
        clocks.firstOrNull { it.slot == "午餐" }?.let { lunch ->
            val at = lunch.usual.clockText()
            quote(when {
                lunch.usual < 11 * 60 + 50 -> "$at 就吃上午饭了，队应该还没排起来"
                lunch.usual > 12 * 60 + 20 -> "$at 才吃午饭，队是短了，好菜也没剩几样了"
                else -> "$at，正是人最多的时候，那些队你大概都排过"
            })
        }
        foot("一顿刷几次卡，按第一次算。$MEAL_HOURS_NOTE")
    }
}

/** [period]：「2026 年」「2025-2026学年第一学期」，印在小票抬头下面。 */
internal fun MealStory.receiptSlide(period: String, from: String, to: String, accent: String): String? = receipt?.let { r ->
    val cm = r.lengthCm
    val long = if (cm >= 100) "${cm / 100}.${cm / 10 % 10} 米" else "$cm 厘米"
    slide("食堂小票", from, to, accent, null) {
        raw(buildString {
            fun line(l: ReceiptLine) = "<tr><td>${esc(l.name)}</td><td>${l.count}</td><td><span class=\"sens\">${"%.2f".fmt(l.amount)}</span></td></tr>"
            append("<div class=\"rc\"><div class=\"rc-t\">岱宗盒子</div><div class=\"rc-s\">${esc(period)}食堂小票</div>")
            append("<table><tr><th>品名</th><th>数量</th><th>金额</th></tr>")
            r.lines.forEach { append(line(it)) }
            r.others?.let { append(line(it)) }
            append("<tr class=\"sum\"><td>合计</td><td>${r.count}</td><td><span class=\"sens\">${"%.2f".fmt(r.amount)}</span></td></tr></table>")
            append("<div class=\"rc-e\">当面吃清，概不退换</div><div class=\"rc-b\" aria-hidden=\"true\"></div><span class=\"rc-seal\" aria-hidden=\"true\">已下肚</span></div>")
        })
        quote("${r.count} 笔，一笔一行打出来有 ${long}长" + if (cm >= 220) "，比门还高" else "")
        foot("按校园卡流水计，外卖和流水里没写商户名的不在其内。小票一行按 ${MealReceipt.LINE_MM} 毫米算。")
    }
}

internal fun YearReport.colophonSlide(from: String, to: String, accent: String): String {
    val sources = listOfNotNull(
        card?.perDay?.values?.sum()?.takeIf { it > 0 }?.let { "校园卡流水 $it 笔" },
        courses?.sections?.takeIf { it > 0 }?.let { "课 $it 节" },
        library?.days?.takeIf { it > 0 }?.let { "图书馆约座 $it 天" },
    )
    return slide("版权页", from, to, accent, null) { colophon(year.inChinese(), year, "年度札记", author, sources) }
}

internal fun TermReport.colophonSlide(from: String, to: String, accent: String): String {
    val sources = listOfNotNull(
        card?.swipes?.takeIf { it > 0 }?.let { "校园卡流水 $it 笔" },
        courses?.totalSections?.takeIf { it > 0 }?.let { "课 $it 节" },
        library?.days?.takeIf { it > 0 }?.let { "图书馆约座 $it 天" },
    )
    val season = when (term.code.takeLast(2)) { "-1" -> "秋"; "-2" -> "春"; "-3" -> "夏"; else -> "" }
    return slide("版权页", from, to, accent, null) {
        // 秋季学期放寒假时还没过年，春季学期过完年才开学：都按开学那年算
        colophon("${start.year.inChinese()}年$season", start.year, "学期札记", author, sources)
    }
}

/** 仿旧书末尾的牌记：双线框里竖排，写明哪一年、谁写的、谁刊行。盒子的署名收在这里。 */
private fun SlideBuilder.colophon(time: String, year: Int, title: String, author: String, sources: List<String>) = raw(buildString {
    append("<div class=\"cp\"><div class=\"cp-f\"><b>$time　岁在${ganzhi(year)}</b><strong>$title</strong>")
    append("<span class=\"cp-a sens\">${esc(author.ifBlank { "你" })}　著</span><span>岱宗盒子刊行　印一册</span><i>岱宗</i></div><p>")
    if (sources.isNotEmpty()) append("据${esc(sources.joinToString("、"))}写成<br>")
    append("有错漏之处，以你记得的为准</p></div>")
})

/** 这一年大半所在的干支年，2026 是丙午。 */
internal fun ganzhi(year: Int) = "${"甲乙丙丁戊己庚辛壬癸"[(year - 4).mod(10)]}${"子丑寅卯辰巳午未申酉戌亥"[(year - 4).mod(12)]}"

/** 「2027」→「二〇二七」。 */
private fun Int.inChinese() = toString().map { "〇一二三四五六七八九"[it - '0'] }.joinToString("")

private fun Int.clockText() = "${this / 60}:${(this % 60).toString().padStart(2, '0')}"
