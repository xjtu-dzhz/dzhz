package com.xjtu.toolbox.game

import com.xjtu.toolbox.game.board.LeaderboardApi
import com.xjtu.toolbox.game.board.LeaderboardStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeaderboardIdentityMigrationTest {

    private val jsonHeaders = headersOf("Content-Type", "application/json")

    private fun withIsolatedStores(block: () -> Unit) {
        val prevRoot = keyValueStoreRootOverride
        val prevLegacyProvider = LeaderboardStore.legacyAnonIdProvider
        val prevBoardNow = LeaderboardStore.nowMs
        val dir = Files.createTempDirectory("leaderboard-identity-1621").toFile()
        keyValueStoreRootOverride = dir
        try {
            block()
        } finally {
            LeaderboardApi.install("")
            LeaderboardStore.legacyAnonIdProvider = prevLegacyProvider
            LeaderboardStore.nowMs = prevBoardNow
            keyValueStoreRootOverride = prevRoot
            dir.deleteRecursively()
        }
    }

    @Test
    fun freshDeviceAndBestScoreOnlyUserNeverReadOrWriteFeedbackAnonId() = withIsolatedStores {
        var legacyCalled = false
        LeaderboardStore.legacyAnonIdProvider = {
            legacyCalled = true
            "deadbeef"
        }
        val feedbackStore = keyValueStore(GameSyncContract.FEEDBACK_STORE_NAME)
        feedbackStore.putString(GameSyncContract.FEEDBACK_ANON_ID_KEY, "feed0001")
        // 仅有最高分但从没参与过排行榜的用户，也不应误触发旧版身份迁移
        GameStore.submitScore(GameIds.G2048, 512)

        val uid = LeaderboardStore.uid()
        assertFalse(legacyCalled, "新用户或仅含 best_* 的用户不应读取/迁移 feedback/anon_id")
        assertTrue(uid.matches(Regex("^[0-9a-f]{8}$")), "uid 应为 8 位十六进制匿名串：$uid")
        assertNotEquals("feed0001", uid)
        assertEquals(uid, GameStore.getString(GameSyncContract.KEY_LEADERBOARD_UID))
        assertEquals("feed0001", feedbackStore.getString(GameSyncContract.FEEDBACK_ANON_ID_KEY))
        assertEquals(uid, LeaderboardStore.uid(), "重复读取应保持稳定")
    }

    @Test
    fun legacyUserWithBoardPrefsReadsFeedbackAnonIdDirectlyWithoutCreatingOrUploading() = withIsolatedStores {
        var uploadHits = 0
        LeaderboardApi.install("https://example.test/games", MockEngine {
            uploadHits++
            respond("""{"ok":true}""", HttpStatusCode.OK, jsonHeaders)
        })
        val feedbackStore = keyValueStore(GameSyncContract.FEEDBACK_STORE_NAME)
        // 旧版已有排行榜偏好，但原本没有 feedback/anon_id：不得创建或写入 feedback/anon_id
        LeaderboardStore.remember(GameIds.G2048, "007", silent = true)
        val generatedUid = LeaderboardStore.uid()
        assertNull(feedbackStore.getString(GameSyncContract.FEEDBACK_ANON_ID_KEY), "迁移不得创建原本缺失的 feedback/anon_id")
        assertTrue(generatedUid.matches(Regex("^[0-9a-f]{8}$")))
        assertEquals(0, uploadHits)

        // 重置 board_uid，写入已有 feedback/anon_id，再验证一次性只读迁移
        GameStore.remove(GameSyncContract.KEY_LEADERBOARD_UID)
        GameStore.remove(GameSyncContract.KEY_LEADERBOARD_UID_AT)
        feedbackStore.putString(GameSyncContract.FEEDBACK_ANON_ID_KEY, "legacy01")
        LeaderboardStore.remember(GameIds.HOP, null, silent = false)
        LeaderboardStore.nowMs = { 1000L }

        val migratedUid = LeaderboardStore.uid()
        assertEquals("legacy01", migratedUid)
        assertEquals("legacy01", GameStore.getString(GameSyncContract.KEY_LEADERBOARD_UID))
        assertEquals("1000", GameStore.getString(GameSyncContract.KEY_LEADERBOARD_UID_AT))
        assertEquals("legacy01", feedbackStore.getString(GameSyncContract.FEEDBACK_ANON_ID_KEY))
        assertEquals(0, uploadHits, "迁移不得自动上传本地成绩")

        assertEquals("007", LeaderboardStore.identity(GameIds.G2048)?.name)
        assertEquals(true, LeaderboardStore.identity(GameIds.G2048)?.silent)
        assertNull(LeaderboardStore.identity(GameIds.HOP)?.name)
        assertEquals(false, LeaderboardStore.identity(GameIds.HOP)?.silent)
    }

    @Test
    fun migratedUidFindsOriginalRowAndUpdatesInPlaceWithoutDuplicating() = withIsolatedStores {
        runTest {
            val rows = linkedMapOf<Pair<String, String>, Pair<String, Int>>(
                (GameIds.G2048 to "01234567") to ("旧昵称" to 100),
            )
            LeaderboardApi.install("https://example.test/games", MockEngine { req ->
                if (req.url.encodedPath.endsWith("/board")) {
                    val game = req.url.parameters["game"].orEmpty()
                    val uid = req.url.parameters["uid"].orEmpty()
                    val mine = rows[game to uid]
                    val meJson = if (mine != null) """{"rank":1,"name":"${mine.first}","score":${mine.second}}""" else "null"
                    respond("""{"rows":[{"rank":1,"name":"${mine?.first ?: "x"}","score":${mine?.second ?: 0}}],"total":${rows.size},"me":$meJson}""", HttpStatusCode.OK, jsonHeaders)
                } else {
                    val obj = Json.parseToJsonElement((req.body as TextContent).text).jsonObject
                    val game = obj.getValue("game").jsonPrimitive.content
                    val uid = obj.getValue("uid").jsonPrimitive.content
                    val name = obj.getValue("name").jsonPrimitive.content
                    val score = obj.getValue("score").jsonPrimitive.int
                    val prev = rows[game to uid]
                    rows[game to uid] = name to maxOf(prev?.second ?: 0, score)
                    respond("""{"ok":true}""", HttpStatusCode.OK, jsonHeaders)
                }
            })

            GameStore.putString(GameSyncContract.KEY_LEADERBOARD_UID, "01234567")
            val snapBefore = LeaderboardApi.board(GameIds.G2048, LeaderboardStore.uid())
            assertEquals("旧昵称", snapBefore.me?.name)
            assertEquals(100, snapBefore.me?.score)
            assertEquals(1, snapBefore.total)

            LeaderboardApi.submit(GameIds.G2048, LeaderboardStore.uid(), "新昵称", 150)
            val snapAfter = LeaderboardApi.board(GameIds.G2048, LeaderboardStore.uid())
            assertEquals(1, rows.size, "同一 UID 提交更高分后应只更新原有一行")
            assertEquals(1, snapAfter.total)
            assertEquals("新昵称", snapAfter.me?.name)
            assertEquals(150, snapAfter.me?.score)
        }
    }

    @Test
    fun changeNotifierBumpsGameStoreVersion() = withIsolatedStores {
        val v0 = GameStore.version
        GameStoreChangeNotifier.notifyChanged()
        assertEquals(v0 + 1, GameStore.version)
    }
}
