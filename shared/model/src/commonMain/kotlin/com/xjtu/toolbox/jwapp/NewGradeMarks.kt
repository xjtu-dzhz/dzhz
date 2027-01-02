package com.xjtu.toolbox.jwapp

/** 哪几门是新出的成绩，给成绩页做标记。 */
fun interface NewGradeMarks {
    /**
     * [terms] 里还没在成绩页看过的新成绩，返回成绩行 id；取过就算看过，下次不再给。
     * [terms] 要用移动教务原样返回的：教务补上课程号以后，标识和提醒那边对不上。
     */
    suspend fun take(terms: List<TermScore>): Set<String>
}
