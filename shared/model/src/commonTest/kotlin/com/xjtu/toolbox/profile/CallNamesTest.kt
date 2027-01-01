package com.xjtu.toolbox.profile

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class CallNamesTest {
    @Test
    fun onlyTheGivenNameWhenTheSurnameIsCertain() {
        assertEquals("建国", callNameOf("张建国"))
        assertEquals("建国", callNameOf(" 欧阳建国 "))
    }

    @Test
    fun theFullNameWhenItIsNot() {
        for (name in listOf("张伟", "欧阳锋", "司马", "张王建国", "阿依古丽", "迪丽热巴·迪力木拉提", "John Smith", "萨日娜", "2223312345", "")) {
            assertEquals(name, callNameOf(name))
        }
    }

    @Test
    fun theChoiceStaysWithItsAccount() {
        val mine = "call_${Random.nextLong()}"
        val other = "call_${Random.nextLong()}"
        CallNames.setCustom(mine, "  小张\n你好  ")
        assertEquals("小张 你好", CallNames.of(mine, "张建国"))
        assertEquals("建国", CallNames.of(other, "张建国"))
        CallNames.set(mine, CallNameMode.FULL)
        assertEquals("张建国", CallNames.of(mine, "张建国"))
        CallNames.set(mine, CallNameMode.HIDDEN)
        assertEquals("", CallNames.of(mine, "张建国"))
    }

    @Test
    fun anEmptyCustomNameFallsBack() {
        val account = "call_${Random.nextLong()}"
        CallNames.setCustom(account, "   ")
        assertEquals("建国", CallNames.of(account, "张建国"))
    }
}
