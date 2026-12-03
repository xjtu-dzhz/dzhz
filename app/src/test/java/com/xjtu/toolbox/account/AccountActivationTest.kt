package com.xjtu.toolbox.account

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountActivationTest {
    @Test
    fun `same account and epoch still owns the result`() {
        assertTrue(accountActivationUnchanged("20260001", 7, "20260001", 7))
    }

    @Test
    fun `switching away rejects the result`() {
        assertFalse(accountActivationUnchanged("20260001", 7, "20260002", 8))
    }

    @Test
    fun `switching away and back is rejected by the epoch`() {
        // A→B→A：账号 ID 回到 A，但代数已经推进过两格，那一趟抓的还是 B 的资料。
        assertFalse(accountActivationUnchanged("20260001", 7, "20260001", 9))
    }

    @Test
    fun `anonymous state owns nothing`() {
        assertFalse(accountActivationUnchanged(null, 7, null, 7))
    }
}
