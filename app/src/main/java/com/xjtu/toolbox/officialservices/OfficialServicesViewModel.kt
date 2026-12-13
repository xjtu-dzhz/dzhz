package com.xjtu.toolbox.officialservices

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.data.DataCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「官方服务」的数据层，与 6.3.0「移动交大」同一套：先出缓存再刷新；
 * 拉清单走 [OfficialServicesApi.fetchRaw]（`executeWithReAuth`，令牌失效自动重登一网通办）。
 */
internal class OfficialServicesViewModel(
    site: SiteSession,
    /** 每次取用现建一个：DataCache 的目录在构造时绑定当前账号，独立宿主里切号后也不会写错账号的缓存。 */
    private val cache: () -> DataCache,
) : ViewModel() {
    private val api = OfficialServicesApi(site)

    /** null = 还没有任何数据（缓存也没有）。 */
    var categories by mutableStateOf<List<OfficialCategory>?>(null); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var toast by mutableStateOf<String?>(null)

    private val expired = Channel<Unit>(Channel.CONFLATED)
    val authExpired = expired.receiveAsFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                cache().getStale(OfficialServicesApi.CACHE_KEY)?.let { runCatching { OfficialServicesApi.parse(it) }.getOrNull() }
            }?.takeIf { it.isNotEmpty() }?.let { categories = it }
            refresh()
        }
    }

    /** 有数据时下拉刷新失败只提示一句，页面照旧；没数据时整页报错。 */
    fun refresh() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            refreshing = categories != null
            error = null
            runCatching {
                withContext(Dispatchers.IO) {
                    val raw = api.fetchRaw()
                    OfficialServicesApi.parse(raw).also { if (it.isNotEmpty()) cache().put(OfficialServicesApi.CACHE_KEY, raw) }
                }
            }.onSuccess { categories = it }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is AuthExpiredException) expired.trySend(Unit)
                val message = e.message?.takeIf { it.isNotBlank() } ?: "服务列表加载失败"
                if (categories == null) error = message else toast = "刷新失败：$message"
            }
            refreshing = false
        }
    }
}
