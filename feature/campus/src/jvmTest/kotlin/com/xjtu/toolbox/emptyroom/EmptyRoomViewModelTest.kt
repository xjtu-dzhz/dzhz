package com.xjtu.toolbox.emptyroom

import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.error.AuthenticationCancelled
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.campusEpochMsOf
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

class EmptyRoomViewModelTest {
    private val main = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        Dispatchers.resetMain()
        keyValueStore("empty_room").clear()
    }

    private val room = RoomInfo("主楼A-101", 90, List(11) { 0 })

    private inner class Source : EmptyRoomSource {
        var noData = false
        var saved: Pair<List<RoomInfo>, Long>? = null
        override val availableSources = listOf(RoomSource.CDN)
        override fun availableDates() = listOf(todayOnCampus().toString())
        override suspend fun liveSnapshot(campus: String, force: Boolean): LiveSnapshot = error("不走实时状态")
        override fun readStaleLive(campus: String): LiveSnapshot? = null
        override suspend fun rooms(
            campus: String, buildings: Set<String>, date: String, direct: Boolean, force: Boolean, onProgress: (Int, Int) -> Unit,
        ) = if (noData) throw NoDataException("今天没有更新") else listOf(room)
        override fun readStaleRooms(campus: String, buildings: Set<String>, date: String, direct: Boolean) = saved
        override suspend fun seatCount(roomName: String): Int? = null
    }

    /** 查询有 350 毫秒的防抖，把时间拨过去。 */
    private fun settle() = main.scheduler.advanceUntilIdle()

    private fun open(source: Source) = EmptyRoomViewModel(source, AccountType.UNDERGRADUATE).also { settle() }

    @Test
    fun `下拉刷新时学校没给数据：接着显示存着的那份，写明是什么时候的`() {
        val source = Source()
        val vm = open(source)
        assertEquals(listOf(room), vm.rooms)

        source.noData = true
        source.saved = listOf(room) to campusEpochMsOf(LocalDateTime(todayOnCampus(), LocalTime(8, 5)))
        vm.refresh()
        settle()
        assertEquals(listOf(room), vm.rooms)
        assertNull(vm.errorMessage)
        assertTrue("今天 08:05" in vm.staleNote.orEmpty(), vm.staleNote)
    }

    @Test
    fun `平时查不到就说没有，不拿旧的顶`() {
        val source = Source().apply { noData = true; saved = listOf(room) to 1L }
        val vm = open(source)
        assertTrue(vm.rooms.isEmpty())
        assertNotNull(vm.errorMessage)
    }

    /** 综合模式的课表要逐栋直查教务，每栋都可能要登录。 */
    private inner class DirectSource(private val failure: Exception) : EmptyRoomSource {
        val asked = mutableListOf<String>()
        override val availableSources = listOf(RoomSource.LIVE, RoomSource.DIRECT)
        override fun availableDates() = listOf(todayOnCampus().toString())
        override suspend fun liveSnapshot(campus: String, force: Boolean) =
            LiveSnapshot(campus = campus, buildings = listOf("甲楼", "乙楼", "丙楼"), rooms = emptyList(), fetchedAt = 1L)
        override fun readStaleLive(campus: String): LiveSnapshot? = null
        override suspend fun rooms(
            campus: String, buildings: Set<String>, date: String, direct: Boolean, force: Boolean, onProgress: (Int, Int) -> Unit,
        ): List<RoomInfo> {
            if (!direct) throw NoDataException("今天没有更新")
            asked += buildings
            throw failure
        }
        override fun readStaleRooms(campus: String, buildings: Set<String>, date: String, direct: Boolean): Pair<List<RoomInfo>, Long>? = null
        override suspend fun seatCount(roomName: String): Int? = null
    }

    private fun askedInCombinedMode(failure: Exception): List<String> {
        val source = DirectSource(failure)
        val vm = EmptyRoomViewModel(source, AccountType.UNDERGRADUATE).also { settle() }
        vm.setSheetSelected(setOf("甲楼", "乙楼"))
        vm.selectCombined()
        settle()
        assertNotNull(vm.liveSnapshot, "实时状态照常显示")
        assertNotNull(vm.scheduleNote)
        return source.asked
    }

    @Test
    fun `取消验证后不再查剩下的楼，免得一栋弹一次`() {
        class Cancelled : RuntimeException("已取消验证"), AuthenticationCancelled
        assertEquals(listOf("甲楼"), askedInCombinedMode(Cancelled()))
    }

    @Test
    fun `一栋查不到不影响下一栋`() {
        assertEquals(listOf("甲楼", "乙楼"), askedInCombinedMode(RuntimeException("超时")))
    }

    /** 直查一栋要发十几个请求：每栋等 [gates] 放行才查完。 */
    private inner class SlowDirectSource : EmptyRoomSource {
        val asked = mutableListOf<String>()
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        private val today = todayOnCampus()
        override val availableSources = listOf(RoomSource.DIRECT)
        override fun availableDates() = listOf(today, today.plus(1, DateTimeUnit.DAY)).map { it.toString() }
        override suspend fun liveSnapshot(campus: String, force: Boolean): LiveSnapshot = error("不走实时状态")
        override fun readStaleLive(campus: String): LiveSnapshot? = null
        override suspend fun rooms(
            campus: String, buildings: Set<String>, date: String, direct: Boolean, force: Boolean, onProgress: (Int, Int) -> Unit,
        ): List<RoomInfo> {
            val building = buildings.single()
            asked += building
            gates[building]?.await()
            return listOf(RoomInfo("$building-101", 90, List(11) { 0 }))
        }
        override fun readStaleRooms(campus: String, buildings: Set<String>, date: String, direct: Boolean): Pair<List<RoomInfo>, Long>? = null
        override suspend fun seatCount(roomName: String): Int? = null
    }

    @Test
    fun `加选楼不打断正在直查的那栋`() {
        val source = SlowDirectSource()
        val vm = EmptyRoomViewModel(source, AccountType.UNDERGRADUATE)
        val (a, b) = vm.buildings
        val gate = CompletableDeferred<Unit>()
        source.gates[a] = gate
        vm.setSheetSelected(setOf(a))
        settle()
        vm.setSheetSelected(setOf(a, b))
        settle()
        assertEquals(listOf(a), source.asked, "这栋还没查完，不能从头再来")
        assertTrue(vm.isLoading)

        gate.complete(Unit)
        settle()
        assertEquals(listOf(a, b), source.asked)
        assertEquals(setOf("$a-101", "$b-101"), vm.rooms.map { it.name }.toSet())
        assertFalse(vm.isLoading)
    }

    @Test
    fun `去掉正在直查的那栋就不等它，查完的留着`() {
        val source = SlowDirectSource()
        val vm = EmptyRoomViewModel(source, AccountType.UNDERGRADUATE)
        val (a, b, c) = vm.buildings
        source.gates[b] = CompletableDeferred()
        vm.setSheetSelected(linkedSetOf(a, b))
        settle()
        assertEquals(listOf(a, b), source.asked)

        vm.setSheetSelected(linkedSetOf(a, c))
        settle()
        assertEquals(listOf(a, b, c), source.asked, "查完的那栋不重查")
        assertEquals(setOf("$a-101", "$c-101"), vm.rooms.map { it.name }.toSet())
    }

    @Test
    fun `换日期再换回来不重查，下拉刷新才重查`() {
        val source = SlowDirectSource()
        val vm = EmptyRoomViewModel(source, AccountType.UNDERGRADUATE)
        val a = vm.buildings.first()
        vm.setSheetSelected(setOf(a))
        settle()
        val (today, tomorrow) = vm.availableDates
        vm.selectDate(tomorrow)
        settle()
        vm.selectDate(today)
        settle()
        assertEquals(listOf(a, a), source.asked)

        vm.refresh()
        settle()
        assertEquals(listOf(a, a, a), source.asked)
    }
}
