package com.xjtu.toolbox.platform

import com.xjtu.toolbox.account.AccountStore
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Linux 凭据保护：加解密、主密钥的几种情况、与键值存储的配合。钥匙环用假实现。 */
class SecretServiceProtectorJvmTest {

    private lateinit var root: File

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("xjtu-secret-service-test").toFile()
        dataRootOverride = root
    }

    @AfterTest
    fun tearDown() {
        dataRootOverride = null
        root.deleteRecursively()
    }

    private class FakeKeyring(@Volatile var answer: KeyLookup = KeyLookup.Absent) : MasterKeyring {
        val lookups = AtomicInteger()
        val stores = AtomicInteger()

        override fun lookup(): KeyLookup {
            lookups.incrementAndGet()
            return answer
        }

        override fun store(value: String) {
            stores.incrementAndGet()
            answer = KeyLookup.Found(value)
        }
    }

    private fun found(fill: Byte = 7) = KeyLookup.Found(Base64.getEncoder().encodeToString(ByteArray(32) { fill }))

    private fun protector(keyring: MasterKeyring) = SecretServiceProtector(keyring, { root })

    private fun raw(name: String = "github_community") = jvmFileKeyValueStore(File(root, "$name.properties"))

    private fun session(protector: SecretProtector?, name: String = "github_community") =
        ProtectedKeyValueStore(raw(name), protector, unreadableAsMissing = true)

    private val locked = KeyLookup.Unavailable("锁着")
    private val noService = KeyLookup.NoService("没有服务")

    // ── 加解密 ──

    @Test
    fun `往返一致，两次密文不同，改一个字节或换密钥解不开`() {
        val plain = "hunter2-密码-🔐".encodeToByteArray()
        val one = protector(FakeKeyring(found()))
        val sealed = one.protect(plain)

        assertContentEquals(plain, one.unprotect(sealed))
        assertFalse(sealed.contentEquals(one.protect(plain)))
        assertEquals(12 + plain.size + 16, sealed.size)
        sealed.indices.forEach { i ->
            val tampered = sealed.copyOf().also { it[i] = (it[i] + 1).toByte() }
            assertFailsWith<SecretProtectionException> { one.unprotect(tampered) }
        }
        assertFailsWith<SecretProtectionException> { one.unprotect(ByteArray(5)) }
        assertFailsWith<SecretProtectionException> { protector(FakeKeyring(found(8))).unprotect(sealed) }
    }

    @Test
    fun `主密钥一个进程只取一次`() {
        val keyring = FakeKeyring(found())
        val one = protector(keyring)
        repeat(20) { one.unprotect(one.protect(byteArrayOf(1))) }
        one.orNull()
        assertEquals(1, keyring.lookups.get())
    }

    // ── 新建 ──

    @Test
    fun `确认不存在才新建，存完读回校验`() {
        val keyring = FakeKeyring()
        val sealed = protector(keyring).protect(byteArrayOf(1, 2))
        assertEquals(1, keyring.stores.get())
        assertContentEquals(byteArrayOf(1, 2), protector(keyring).unprotect(sealed))
        assertEquals(1, keyring.stores.get())
    }

    @Test
    fun `存进去读不回来就不用`() {
        val keyring = object : MasterKeyring {
            override fun lookup() = KeyLookup.Absent
            override fun store(value: String) = Unit
        }
        assertNull(protector(keyring).orNull())
    }

    @Test
    fun `两个同时首启的进程得到同一把`() {
        val keyring = FakeKeyring()
        val barrier = CyclicBarrier(2)
        val sealed = arrayOfNulls<ByteArray>(2)
        (0..1).map { i ->
            thread {
                barrier.await()
                sealed[i] = protector(keyring).protect(byteArrayOf(i.toByte()))
            }
        }.forEach { it.join() }

        assertEquals(1, keyring.stores.get())
        val reader = protector(keyring)
        sealed.forEachIndexed { i, bytes -> assertContentEquals(byteArrayOf(i.toByte()), reader.unprotect(bytes!!)) }
    }

    @Test
    fun `存入没有结果时，别的进程不抢着新建`() {
        val keyring = object : MasterKeyring {
            var stores = 0
            override fun lookup() = KeyLookup.Absent
            override fun store(value: String) {
                stores++
                throw SecretProtectionException("超时")
            }
        }
        val first = protector(keyring)
        assertNull(first.orNull())
        assertNull(SecretServiceProtector(keyring, { root }, lockWaitNanos = 200_000_000L).orNull())
        assertEquals(1, keyring.stores)
        // 保持可达，锁才一直在
        assertEquals(SecretServiceProtector.ID, first.id)
    }

    @Test
    fun `建密钥途中出意外也不放锁`() {
        val keyring = object : MasterKeyring {
            var stores = 0
            override fun lookup() = KeyLookup.Absent
            override fun store(value: String) {
                stores++
                throw IllegalStateException("意外")
            }
        }
        val first = protector(keyring)
        assertFailsWith<IllegalStateException> { first.orNull() }
        assertNull(SecretServiceProtector(keyring, { root }, lockWaitNanos = 200_000_000L).orNull())
        assertEquals(1, keyring.stores)
        assertEquals(SecretServiceProtector.ID, first.id)
    }

    @Test
    fun `只读模式不新建`() {
        val keyring = FakeKeyring()
        assertNull(SecretServiceProtector(keyring, { root }, allowsWrites = { false }).orNull())
        assertEquals(0, keyring.stores.get())
    }

    @Test
    fun `锁着、没有服务、密钥格式不对都不新建`() {
        listOf(locked, noService, KeyLookup.Found("not-a-key")).forEach { answer ->
            val keyring = FakeKeyring(answer)
            assertNull(protector(keyring).orNull())
            assertEquals(0, keyring.stores.get(), "$answer")
        }
    }

    // ── 与键值存储配合 ──

    @Test
    fun `没有服务也没有密文：按明文读写`() {
        val store = session(protector(FakeKeyring(noService)).orNull())
        store.putString("token", "plain-token")
        assertEquals("plain-token", raw().getString("token"))
        assertEquals("plain-token", store.getString("token"))
    }

    @Test
    fun `旧明文在服务可用时转成密文且读得到`() {
        raw().putString("token", "legacy-token")
        val store = session(protector(FakeKeyring(found())).orNull())
        store.migratePlaintext()
        assertFalse("legacy-token" in File(root, "github_community.properties").readText())
        assertEquals("legacy-token", store.getString("token"))
    }

    @Test
    fun `取不到密钥时不覆盖已有密文，恢复后旧会话仍在`() {
        session(protector(FakeKeyring(found())).orNull()).putString("token", "old-session")
        val sealed = raw().getString("token")

        listOf(locked, noService).forEach { answer ->
            val protector = assertNotNull(protector(FakeKeyring(answer)).orNull(), "盘上有密文时不能退回明文")
            val store = session(protector)
            assertNull(store.getString("token"))
            assertFailsWith<SecretProtectionException> { store.putString("token", "fresh") }
            assertFailsWith<SecretProtectionException> { store.putString("login", "octocat") }
            assertEquals(sealed, raw().getString("token"))
        }
        assertEquals("old-session", session(protector(FakeKeyring(found())).orNull()).getString("token"))
    }

    @Test
    fun `密文在打开之后才出现也不会被明文盖掉`() {
        val plaintext = session(protector(FakeKeyring(locked)).orNull())
        session(protector(FakeKeyring(found()))).putString("token", "old-session")
        assertFailsWith<SecretProtectionException> { plaintext.putString("token", "fresh") }
        assertEquals("old-session", session(protector(FakeKeyring(found()))).getString("token"))
    }

    @Test
    fun `取不到密钥时仍能退出登录和清空`() {
        session(protector(FakeKeyring(found()))).apply {
            putString("token", "old-session")
            putString("login", "octocat")
        }
        val store = session(protector(FakeKeyring(locked)).orNull())
        store.remove("token")
        assertFalse(store.contains("token"))
        store.putString("login", null)
        assertTrue(store.keys().isEmpty())
        store.clear()
    }

    @Test
    fun `取不到密钥时删账号不覆盖账号表`() {
        val disk = raw(AccountStore.FILE_NAME)
        ProtectedKeyValueStore(disk, protector(FakeKeyring(found())), setOf("accounts")).putString("accounts", "[]")
        val sealed = disk.getString("accounts")

        // 这里没有钥匙环，账号表读不出来
        val store = AccountStore()
        store.setActive("1")
        store.remove("1")
        assertNull(store.activeAccountId())
        assertEquals(sealed, disk.getString("accounts"))
    }

    @Test
    fun `密钥确认丢失后重新登录能覆盖旧密文`() {
        session(protector(FakeKeyring(found()))).putString("token", "old-session")
        val store = session(protector(FakeKeyring()).orNull())
        assertNull(store.getString("token"))
        store.putString("token", "fresh")
        assertEquals("fresh", store.getString("token"))
    }

    @Test
    fun `没有保护器时别的保护器的密文仍可覆盖`() {
        session(XorSecretProtector(id = "dpapi")).putString("token", "from-windows")
        session(null).putString("token", "fresh")
        assertEquals("fresh", raw().getString("token"))
    }

    // ── 真实服务：只在 CI 的钥匙环环境里跑 ──

    @Test
    fun `真实 Secret Service 往返`() {
        if (System.getenv("XJTU_SECRET_SERVICE_LIVE") == null) return
        val first = protector(LibsecretKeyring())
        val sealed = assertNotNull(first.orNull()).protect("live".encodeToByteArray())
        assertTrue(LibsecretKeyring().lookup() is KeyLookup.Found)
        assertContentEquals("live".encodeToByteArray(), protector(LibsecretKeyring()).unprotect(sealed))
    }

    @Test
    fun `真实钥匙环锁着时是暂时不可用`() {
        if (System.getenv("XJTU_SECRET_SERVICE_LOCKED") == null) return
        val result = LibsecretKeyring(timeoutSeconds = 5).lookup()
        assertTrue(result is KeyLookup.Unavailable, "$result")
    }

    @Test
    fun `没有会话总线时立即判为没有服务`() {
        val result = LibsecretKeyring(env = { null }).lookup()
        assertTrue(result is KeyLookup.NoService, "$result")
    }
}
