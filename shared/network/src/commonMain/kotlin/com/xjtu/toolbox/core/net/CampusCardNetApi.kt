package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.CampusCardSource
import com.xjtu.toolbox.card.CardInfo
import com.xjtu.toolbox.card.Transaction
import com.xjtu.toolbox.card.coversCurrentCardPeriod
import com.xjtu.toolbox.card.extendedBack
import com.xjtu.toolbox.card.withTransactions
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeDouble
import com.xjtu.toolbox.util.safeInt
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock

/** 校园卡的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `AppCampusCardSource`）。 */
class CampusCardNetApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : CampusCardSource {

    override suspend fun card(): CardInfo {
        val data = getData("/api/card/balance")
        return CardInfo(
            account = "",
            name = "",
            studentNo = "",
            balance = data["balance"].safeDouble(),
            pendingAmount = data["pendingAmount"].safeDouble(),
            lostFlag = data["lostFlag"].safeBoolean(),
            frozenFlag = data["frozenFlag"].safeBoolean(),
            expireDate = data["expireDate"].safeString(),
            cardType = data["cardType"].safeString(),
            department = data["department"].safeString(),
        )
    }

    override suspend fun transactions(
        from: LocalDate,
        to: LocalDate,
        page: Int,
        pageSize: Int,
    ): Pair<Int, List<Transaction>> {
        val data = getData(
            "/api/card/transactions",
            "from" to from.toString(),
            "to" to to.toString(),
            "page" to page.toString(),
            "size" to pageSize.toString(),
        )
        val total = data["total"].safeInt()
        val rows = data.arr("transactions").orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            Transaction(
                time = row["time"].safeString(),
                merchant = row["merchant"].safeString(),
                amount = row["amount"].safeDouble(),
                balance = row["balance"].safeDouble(),
                type = row["type"].safeString(),
                description = row["description"].safeString(),
            )
        }
        return total to rows
    }

    override suspend fun snapshot(
        from: LocalDate,
        to: LocalDate,
        accountId: String?,
    ): CampusCardSnapshot? {
        val held = session?.takeIf { sessionOwner == accountId } ?: return null
        return held.copy(
            transactions = held.transactions.filter { tx ->
                val date = tx.time.take(10)
                date >= from.toString() && date <= to.toString()
            },
        )
    }

    /** Web 没有首页卡片与桌面小组件要读的那组 key ⇒ 空实现（见类 KDoc）。 */
    override suspend fun persistCard(card: CardInfo, accountId: String?) = Unit

    override suspend fun persist(
        card: CardInfo,
        transactions: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        accountId: String?,
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        val held = session?.takeIf { sessionOwner == accountId }
        sessionOwner = accountId
        session = (held?.copy(cardInfo = card, savedAt = now) ?: CampusCardSnapshot(cardInfo = card, savedAt = now))
            .withTransactions(transactions, from, to)
    }

    override suspend fun persistTransactions(transactions: List<Transaction>, from: LocalDate, to: LocalDate, accountId: String?) {
        val held = session?.takeIf { sessionOwner == accountId } ?: return
        session = if (coversCurrentCardPeriod(to)) held.withTransactions(transactions, from, to) else held.extendedBack(transactions, from, to) ?: held
    }

    /** 本次会话里最后落盘的那一份；刷新页面即失效。 */
    private var session: CampusCardSnapshot? = null

    /** [session] 是谁的。切了账号不能把两个人的流水并到一起。 */
    private var sessionOwner: String? = null

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.cardModuleName, baseUrl, path, query.toList())
}
