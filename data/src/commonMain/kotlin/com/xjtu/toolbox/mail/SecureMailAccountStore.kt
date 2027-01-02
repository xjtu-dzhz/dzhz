package com.xjtu.toolbox.mail

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.secureKeyValueStore
import com.xjtu.toolbox.platform.wipeSecureStore

/** 邮箱地址和专用密码，按盒子账号分开，加密保存在本机，不进存档和同步。 */
class SecureMailAccountStore(accountId: String) : MailAccountStore {
    private val store = secureKeyValueStore(storeName(accountId))

    override fun load(): MailAccount? {
        val address = store.getString(ADDRESS) ?: return null
        val password = store.getString(PASSWORD) ?: return null
        return MailAccount(address, password)
    }

    override fun save(account: MailAccount) {
        store.putStringDurably(ADDRESS, account.address)
        store.putStringDurably(PASSWORD, account.password)
    }

    override fun clear() {
        store.putStringDurably(PASSWORD, null)
        store.putStringDurably(ADDRESS, null)
    }

    companion object {
        private const val ADDRESS = "address"
        private const val PASSWORD = "password"

        private fun storeName(accountId: String) = "school_mail" + AccountContext.suffixFor(accountId.ifEmpty { null })

        /** 删除盒子账号时调用。 */
        fun erase(accountId: String) = wipeSecureStore(storeName(accountId))
    }
}
