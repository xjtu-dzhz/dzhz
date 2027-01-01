package com.xjtu.toolbox.profile

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class CallNamesTest {
    @Test
    fun onlyTheGivenNameWhenTheSurnameIsCertain() {
        for (name in listOf("张建国", "欧阳建国", " 张建国 ", "张 建国", "欧阳\u3000建国")) assertEquals("建国", callNameOf(name), name)
    }

    @Test
    fun theFullNameWhenItIsNot() {
        val names = listOf(
            "张伟", "欧阳雪", "欧阳锋", "司马", // 只剩一个字，或者没有名字
            "张杨果", "王李明", // 可能是父母双姓
            "张王易阳", "陈方安生", "田中太郎", // 四个字，不是复姓
            "萨日娜", "阿依古丽", // 表外的姓
            "迪丽热巴·迪力木拉提", "买买提•艾力", "阿里・汗", "阿里．汗", "John Smith", "张A国", // 间隔号、字母
            "张\uE000国", "张\u3400国", "张\uD840\uDC00国", // 私有区字符、生僻字
            "2223312345", "",
        )
        for (name in names) assertEquals(name, callNameOf(name), name)
    }

    @Test
    fun theChoiceStaysWithItsAccount() {
        val mine = "call_${Random.nextLong()}"
        val other = "call_${Random.nextLong()}"
        CallNames.setCustom(mine, "  小张\n你好  ")
        assertEquals("小张 你好", CallNames.of(mine, "张建国"))
        assertEquals(CallNames.DEFAULT, CallNames.mode(other))
        for ((mode, name) in listOf(CallNameMode.GIVEN to "建国", CallNameMode.FULL to "张建国", CallNameMode.HIDDEN to "")) {
            CallNames.set(mine, mode)
            assertEquals(name, CallNames.of(mine, "张建国"))
        }
    }

    @Test
    fun anEmptyCustomNameFallsBackToTheDefault() {
        val account = "call_${Random.nextLong()}"
        val before = CallNames.of(account, "张建国")
        CallNames.setCustom(account, "   ")
        assertEquals(before, CallNames.of(account, "张建国"))
    }

    @Test
    fun theRealNameOnlyReachesTheAgentWhenChosen() {
        val account = "call_${Random.nextLong()}"
        assertEquals("", CallNames.forAgent(account, "张伟"))
        CallNames.set(account, CallNameMode.GIVEN)
        assertEquals("建国", CallNames.forAgent(account, "张建国"))
        assertEquals("", CallNames.forAgent(account, "张伟"))
        CallNames.set(account, CallNameMode.FULL)
        assertEquals("张伟", CallNames.forAgent(account, "张伟"))
        CallNames.setCustom(account, "小张")
        assertEquals("小张", CallNames.forAgent(account, "张伟"))
    }
}
