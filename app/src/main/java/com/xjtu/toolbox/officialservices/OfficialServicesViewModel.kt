package com.xjtu.toolbox.officialservices

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.network.cancellingCalls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 「官方服务」的数据层。设计底线：**页面永远先有内容、永远不等登录**。
 *
 * - 进来先读缓存（`getStale`），没有缓存就直接显示内置清单（[OFFICIAL_SERVICES_SEED]）；
 * - 在线清单只在后台静默拉：[OfficialServicesApi.fetchOrNull] 自带短超时、只读不登录，
 *   拿不到就返回 null，这里再套一层 [FETCH_TIMEOUT_MS] 硬上限，超时即放弃；
 * - 拉不到**不抛错、不弹窗、不踢页面**：只在还用着内置清单时显示一行轻提示，下拉刷新可重试。
 *
 * 上一版就是死在这三条上：拉清单走 `executeWithReAuth`（401 拉起完整交互式登录，几十秒）、
 * 失败当会话失效把页面踢回上一页、点服务同步等登录态续期——用户看到的就是「获取不到 + 卡死」。
 */
internal class OfficialServicesViewModel(
    private val site: SiteSession?,
    /** 每次取用现建一个：DataCache 的目录在构造时绑定当前账号，独立宿主里切号后也不会写错账号的缓存。 */
    private val cache: () -> DataCache,
) : ViewModel() {

    /** 在线清单（接口或缓存）；null = 还没拿到。 */
    var categories by mutableStateOf<List<OfficialCategory>?>(null); private set
    var refreshing by mutableStateOf(false); private set

    /** 在线清单拉不到、正在用内置清单时的那行轻提示。 */
    var note by mutableStateOf<String?>(null); private set

    private var job: Job? = null

    init {
        viewModelScope.launch {
            // 先出缓存：没有网也能马上看到上次拉到的清单
            val cached = withContext(Dispatchers.IO) {
                cache().getStale(OfficialServicesApi.CACHE_KEY)?.let {
                    runCatching { OfficialServicesApi.parse(it) }.getOrNull()
                }
            }?.takeIf { it.isNotEmpty() }
            if (cached != null) categories = cached
            refresh()
        }
    }

    /**
     * 拉一轮在线清单。有没有网、登不登录都不影响到达：
     * 拿不到就保持现状（缓存或内置清单），最多在页尾补一句轻提示。
     */
    fun refresh() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            refreshing = true
            try {
                // cancellingCalls：20 秒到点要能真的掐断底层同步请求（底层是同步 execute，
                // 普通 withTimeout 掐不断它）；否则上限只是表面数字
                val online = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                    cancellingCalls {
                        site?.let { OfficialServicesApi(it).fetchOrNull() }
                    }
                }
                if (online != null && online.categories.isNotEmpty()) {
                    categories = online.categories
                    note = null
                    withContext(Dispatchers.IO) {
                        runCatching { cache().put(OfficialServicesApi.CACHE_KEY, online.raw) }
                    }
                } else if (categories == null) {
                    note = "在线清单暂不可用，先显示内置清单；联网后下拉可更新"
                }
            } finally {
                refreshing = false
            }
        }
    }

    private companion object {
        /** 拉清单的整体硬上限：超过就当这次没拉到，页面立即回到缓存/内置清单。 */
        const val FETCH_TIMEOUT_MS = 20_000L
    }
}