package com.xjtu.toolbox.notification

import com.xjtu.toolbox.jwapp.NewGradeMarks
import com.xjtu.toolbox.jwapp.TermScore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 新成绩的标记，和「出新成绩」提醒用同一份游标（[GradeCursorStore]）。 */
class CursorNewGradeMarks(private val account: String?) : NewGradeMarks {
    override suspend fun take(terms: List<TermScore>): Set<String> =
        withContext(Dispatchers.Default) { GradeCursorStore.takeUnviewed(terms, account) }
}
