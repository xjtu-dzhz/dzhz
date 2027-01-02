package com.xjtu.toolbox.game.board

import com.xjtu.toolbox.game.GameIds
import com.xjtu.toolbox.game.GameStore
import com.xjtu.toolbox.platform.AnonymousId
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 榜单身份跟着用户的存档走：换了设备能接着用原来那一行，不同的身份由用户选。 */
class LeaderboardIdentityTest {
    private val previous = keyValueStoreRootOverride
    private val games get() = keyValueStore("games")

    /** 假榜单：身份 → 分数，按服务端的规则只留最高分。 */
    private val rows = linkedMapOf<String, Int>()

    @BeforeTest fun setUp() {
        keyValueStoreRootOverride = Files.createTempDirectory("board-identity").toFile()
        LeaderboardApi.install("https://example.test", MockEngine { request ->
            val json = headersOf("Content-Type", "application/json")
            if (request.url.encodedPath.endsWith("/score")) {
                val body = (request.body as TextContent).text
                val uid = Regex("\"uid\":\"(.+?)\"").find(body)!!.groupValues[1]
                val score = Regex("\"score\":(\\d+)").find(body)!!.groupValues[1].toInt()
                rows[uid] = maxOf(rows[uid] ?: 0, score)
                respond("{}", HttpStatusCode.OK, json)
            } else {
                val me = rows[request.url.parameters["uid"]]?.let { ""","me":{"rank":1,"name":"小明","score":$it}""" }.orEmpty()
                respond("""{"rows":[],"total":${rows.size}$me}""", HttpStatusCode.OK, json)
            }
        })
    }

    @AfterTest fun tearDown() {
        // 后台上报没跑完就换目录，会把身份写进下一条测试的存储里
        finishUploads()
        LeaderboardApi.install("")
        keyValueStoreRootOverride = previous
    }

    private fun finishUploads() = runBlocking { Leaderboard.background.coroutineContext.job.children.toList().joinAll() }

    /** 换一台设备：存档带得过去的留下，本机的编号和身份不带。 */
    private fun moveToAnotherDevice() = keyValueStore("usage_device").clear()

    @Test
    fun `没玩过的新起身份，和反馈的分开，之后不变`() {
        LeaderboardRun.resume(GameIds.G2048)
        val uid = LeaderboardStore.uid(GameIds.G2048)
        GameStore.submitScore(GameIds.G2048, 500)
        assertNotEquals(AnonymousId.get(), uid)
        assertTrue(Regex("^[A-Za-z0-9_-]{8,64}$").matches(uid), "服务端只收这种写法")
        assertEquals(uid, LeaderboardStore.uid(GameIds.G2048))
    }

    @Test
    fun `升级前玩过的接着用原来的身份，只看榜不写进存档`() = runTest {
        games.putInt("best_2048", 900)
        assertEquals(AnonymousId.get(), LeaderboardStore.uid(GameIds.G2048))
        Leaderboard.board(GameIds.G2048)
        assertTrue(games.keys().none { it.startsWith("board_uid") }, "没上过榜的身份不该让别的设备来选")
    }

    @Test
    fun `换设备后先问再上传，沿用后只更新原来那一行`() = runTest {
        LeaderboardRun.resume(GameIds.G2048)
        assertNotNull(Leaderboard.report(GameIds.G2048, 800))
        assertEquals(Leaderboard.AnswerResult.OK, Leaderboard.answer(GameIds.G2048, 800, "小明", silent = true))
        val first = LeaderboardStore.uid(GameIds.G2048)

        moveToAnotherDevice()
        val feedback = AnonymousId.get()
        assertNotEquals(first, LeaderboardStore.uid(GameIds.G2048))
        // 勾过「不再提示」也要先问，不能悄悄多出一行
        val ask = assertNotNull(Leaderboard.report(GameIds.G2048, 900))
        assertEquals(mapOf(first to 800), rows.toMap())
        assertEquals(listOf(first), ask.others.map { it.uid })

        Leaderboard.chooseIdentity(GameIds.G2048, ask.others, ask.others.single())
        assertEquals(first, LeaderboardStore.uid(GameIds.G2048))
        assertNull(Leaderboard.report(GameIds.G2048, 900), "选过以后照旧静默更新")
        assertEquals(mapOf(first to 900), rows.toMap())
        assertEquals(LeaderboardStore.Identity("小明", silent = true), LeaderboardStore.identity(GameIds.G2048))
        assertEquals(feedback, AnonymousId.get(), "反馈的身份不跟着变")
        assertTrue(Leaderboard.otherRecords(GameIds.G2048).isEmpty())
    }

    @Test
    fun `不沿用就各记各的，不再问，原来的记录还在`() = runTest {
        games.putString("board_uid|2048|another1", "u:aaaaaaaa")
        rows["aaaaaaaa"] = 700
        LeaderboardStore.remember(GameIds.G2048, null, silent = true)
        val ask = assertNotNull(Leaderboard.report(GameIds.G2048, 300))
        val own = LeaderboardStore.uid(GameIds.G2048)
        Leaderboard.chooseIdentity(GameIds.G2048, ask.others, null)
        assertNull(Leaderboard.report(GameIds.G2048, 300))
        assertEquals(mapOf("aaaaaaaa" to 700, own to 300), rows.toMap())
        assertEquals("u:aaaaaaaa", games.getString("board_uid|2048|another1"), "别的设备的那份不能动")
    }

    @Test
    fun `存档里有别的身份但不在榜上时不问`() = runTest {
        games.putString("board_uid|2048|another1", "u:aaaaaaaa")
        LeaderboardStore.remember(GameIds.G2048, null, silent = true)
        assertNull(Leaderboard.report(GameIds.G2048, 300))
        assertEquals(mapOf(LeaderboardStore.uid(GameIds.G2048) to 300), rows.toMap())
    }

    @Test
    fun `在一款游戏上沿用，不动其他榜上的身份和名次`() = runTest {
        games.putString("board_uid|hop|another1", "u:aaaaaaaa")
        rows["aaaaaaaa"] = 700
        val own = LeaderboardStore.uid(GameIds.G2048)
        val others = Leaderboard.otherRecords(GameIds.HOP)
        Leaderboard.chooseIdentity(GameIds.HOP, others, others.single())
        assertEquals("aaaaaaaa", LeaderboardStore.uid(GameIds.HOP))
        assertEquals(own, LeaderboardStore.uid(GameIds.G2048))
        assertTrue(Leaderboard.otherRecords(GameIds.G2048).isEmpty(), "另一台没在 2048 上榜，不该在这里问")
    }

    @Test
    fun `重装后本机没有成绩，旧版本用反馈标识上的榜也找得到`() = runTest {
        rows[AnonymousId.get()] = 900
        LeaderboardRun.resume(GameIds.G2048)
        assertNotEquals(AnonymousId.get(), LeaderboardStore.uid(GameIds.G2048))
        assertEquals(listOf(AnonymousId.get()), Leaderboard.otherRecords(GameIds.G2048).map { it.uid })
    }

    @Test
    fun `反馈标识不在榜上时只查一次`() = runTest {
        LeaderboardRun.resume(GameIds.G2048)
        assertEquals(setOf(AnonymousId.get()), LeaderboardStore.others(GameIds.G2048))
        assertTrue(Leaderboard.otherRecords(GameIds.G2048).isEmpty())
        assertTrue(LeaderboardStore.others(GameIds.G2048).isEmpty())
    }

    @Test
    fun `中途退出选了上传，先在原来的弹窗里选身份，选完再退出`() = runTest {
        games.putString("board_uid|2048|another1", "u:aaaaaaaa")
        rows["aaaaaaaa"] = 700
        val asker = RunAsker(GameIds.G2048)
        asker.resume()
        var left = false
        asker.leave(800) { left = true }
        asker.upload()
        assertEquals(listOf("aaaaaaaa"), asker.others.map { it.uid })
        assertEquals(false, left)
        asker.choose(asker.others.single())
        assertTrue(left)
        assertNull(asker.offer)
        assertEquals("aaaaaaaa", LeaderboardStore.uid(GameIds.G2048))
        finishUploads()
        assertEquals(mapOf("aaaaaaaa" to 800), rows.toMap())
        assertNull(LeaderboardRun.pending(GameIds.G2048), "传上去了就不留账")
    }

    @Test
    fun `原来的身份也在榜上时，沿用别的以后不再问回原来的`() = runTest {
        games.putInt("best_2048", 500)
        val own = LeaderboardStore.uid(GameIds.G2048)
        assertEquals(AnonymousId.get(), own)
        rows[own] = 500
        rows["aaaaaaaa"] = 700
        games.putString("board_uid|2048|another1", "u:aaaaaaaa")
        val others = Leaderboard.otherRecords(GameIds.G2048)
        Leaderboard.chooseIdentity(GameIds.G2048, others, others.single())
        assertTrue(Leaderboard.otherRecords(GameIds.G2048).isEmpty())

        // 另一台那边反过来换成了这台原来的：两台又不一样了，这时要问
        games.putString("board_uid|2048|another1", "u:$own")
        assertEquals(listOf(own), Leaderboard.otherRecords(GameIds.G2048).map { it.uid })
    }

    @Test
    fun `旧版本存档里的身份可以沿用，不被本机的盖掉`() = runTest {
        val own = LeaderboardStore.uid(GameIds.G2048)
        AnonymousId.get()
        keyValueStore("feedback").putString("anon_id", "aaaaaaaa")
        rows["aaaaaaaa"] = 700
        assertEquals(listOf("aaaaaaaa"), Leaderboard.otherRecords(GameIds.G2048).map { it.uid })
        assertNotEquals("aaaaaaaa", own)
    }

    @Test
    fun `没查到其他身份时留着这笔账，照常退出`() = runTest {
        LeaderboardApi.install("https://example.test", MockEngine { respond("", HttpStatusCode.ServiceUnavailable) })
        val asker = RunAsker(GameIds.G2048)
        asker.resume()
        var left = 0
        asker.leave(800) { left++ }
        asker.upload()
        assertEquals(1, left)
        assertEquals(RunOffer(GameIds.G2048, 800, RunEnd.UNSENT), LeaderboardRun.pending(GameIds.G2048))
    }
}
