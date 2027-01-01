package com.xjtu.toolbox.profile

import com.xjtu.toolbox.profile.UsualCampus.Basis
import com.xjtu.toolbox.profile.UsualCampus.Choice
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsualCampusTest {
    private val harbour = "创新港校区"

    @Test
    fun coursesComeBeforeTheProfile() {
        assertEquals(Choice(harbour, Basis.COURSES), UsualCampus.infer(listOf("1-2050", "涵英楼-3014", "主楼A-403"), "兴庆校区"))
        assertEquals(Choice("兴庆校区", Basis.COURSES), UsualCampus.infer(listOf("主楼A-403", "西二楼-305", "待定"), harbour))
    }

    @Test
    fun withoutAClearMajorityTheProfileDecides() {
        assertEquals(Choice(harbour, Basis.PROFILE), UsualCampus.infer(listOf("1-2050", "主楼A-403"), "中国西部科技创新港"))
        assertEquals(Choice("雁塔校区", Basis.PROFILE), UsualCampus.infer(listOf("", "线上"), "雁塔"))
        assertEquals(Choice("兴庆校区", Basis.DEFAULT), UsualCampus.infer(emptyList(), "不详"))
    }

    @Test
    fun placesFoundOnEveryCampusDoNotVote() {
        assertEquals(Basis.DEFAULT, UsualCampus.infer(listOf("足球场", "体育馆", "图书馆"), null).basis)
        assertEquals("兴庆校区", UsualCampus.infer(listOf("足球场", "羽毛球场", "西二楼-305"), harbour).campus)
    }

    @Test
    fun theUsersChoiceWinsUntilItIsCleared() {
        val account = "campus_${Random.nextLong()}"
        UsualCampus.choose(account, harbour)
        assertEquals(Choice(harbour, Basis.CHOSEN), UsualCampus.of(account))
        assertNull(UsualCampus.chosen("campus_${Random.nextLong()}"))
        UsualCampus.choose(account, null)
        assertEquals(Basis.DEFAULT, UsualCampus.of(account).basis)
    }
}
