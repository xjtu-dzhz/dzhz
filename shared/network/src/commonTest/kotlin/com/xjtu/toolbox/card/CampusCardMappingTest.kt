package com.xjtu.toolbox.card

import com.xjtu.toolbox.core.net.CampusCardNetApi
import com.xjtu.toolbox.core.net.createToolboxClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

/** `CampusCardNetApi`（Web 端的校园卡取数）的字段映射测试。 */
class CampusCardMappingTest {

    private val balancePayload = """
        {"code":0,"data":{"balance":22.54,"pendingAmount":5.0,"lostFlag":false,"frozenFlag":true,
          "expireDate":"2033-01-21","cardType":"正式卡","department":""}}
    """.trimIndent()

    private val transactionsPayload = """
        {"code":0,"data":{"page":1,"size":50,"total":96,"transactions":[
          {"time":"2026-10-07 23:51:00","type":"消费","merchant":"东区浴室","description":"东区浴室-电子账户消费","amount":-0.02,"balance":22.54},
          {"time":"2026-10-06 18:30:22","type":"充值","merchant":"充值","description":"充值-支付宝转账","amount":100.0,"balance":122.54}]}}
    """.trimIndent()

    @Test
    fun cardAndTransactionsKeepServerFields() = runTest {
        val card = apiFor().card()
        assertEquals("正式卡", card.cardType)
        assertEquals(22.54, card.balance, 0.0)
        assertEquals(5.0, card.pendingAmount, 0.0)
        assertTrue(card.frozenFlag)
        val (total, rows) = apiFor().transactions(LocalDate(2026, 7, 10), LocalDate(2026, 10, 8), 1, 50)
        assertEquals(96, total)
        assertEquals(listOf(-0.02, 100.0), rows.map { it.amount })
        assertEquals("东区浴室-电子账户消费", rows[0].description)
    }

    private fun apiFor(
        balance: String = balancePayload,
        transactions: String = transactionsPayload,
        recorder: MutableList<String> = mutableListOf(),
    ): CampusCardNetApi {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            recorder += path
            val body = when {
                path.endsWith("/api/card/balance") -> balance
                path.endsWith("/api/card/transactions") -> transactions
                else -> error("不该请求 $path")
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }
        return CampusCardNetApi(createToolboxClient(engine = engine))
    }

    @Test
    fun sessionSnapshotIsInMemoryOnlyAndClippedToTheRange() = runTest {
        val api = apiFor()
        val card = api.card()
        val (_, rows) = api.transactions(LocalDate(2026, 7, 10), LocalDate(2026, 10, 8), 1, 50)

        assertNull(api.snapshot(LocalDate(2026, 7, 10), LocalDate(2026, 10, 8)))

        api.persist(card, rows, LocalDate(2026, 7, 10), LocalDate(2026, 10, 8))
        val held = api.snapshot(LocalDate(2026, 7, 10), LocalDate(2026, 10, 8))
        assertEquals(22.54, held?.cardInfo?.balance ?: 0.0, 0.0)
        assertEquals(2, held?.transactions?.size)
        assertEquals("2026-07-10", held?.rangeStart)
        assertEquals("2026-10-08", held?.rangeEnd)
        assertTrue((held?.savedAt ?: 0L) > 0L)

        // 要的区间比快照窄 ⇒ 裁到这一段（只有 10-07 那一笔）
        val narrow = api.snapshot(LocalDate(2026, 10, 7), LocalDate(2026, 10, 7))
        assertEquals(1, narrow?.transactions?.size)
        assertEquals("2026-10-07 23:51:00", narrow?.transactions?.single()?.time)
    }

    @Test
    fun persistCardIsANoOpBecauseWebHasNoHomeCache() = runTest {
        val recorder = mutableListOf<String>()
        val watched = apiFor(recorder = recorder)
        // Web 没有首页卡片与桌面小组件读的那组 key ⇒ 空实现（也不该因此多打一次请求）
        watched.persistCard(CardInfo(balance = 1.0), accountId = null)
        assertTrue(recorder.isEmpty())
    }
}
