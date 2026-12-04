package com.xjtu.toolbox.agent

/**
 * 个人级字段值的遮挡登记（#721）。小岱工具每次返回手机号、宿舍这类个人级明文时，
 * 工具层把「明文 → 遮挡」这对记录进来；会话写盘（[AgentSessionPersistence] 的调用方）
 * 先过 [mask]，存档里就只剩遮挡后的样子。
 *
 * 只在内存里，明文本身从不落盘；上限 256 对，登记满了丢弃最早的。
 * 工具执行与会话写盘都发生在主线程的同一套协程里，不加锁。
 */
object StudentInfoMasking {

    private const val MAX_PAIRS = 256
    private val pairs = mutableListOf<Pair<String, String>>()

    /** 工具层在返回个人级明文前后各记一次：record(raw, masked)。空值与过长的（>64 字符）不记。 */
    fun record(raw: String, masked: String) {
        val r = raw.trim()
        if (r.isEmpty() || r.length > 64 || r == masked) return
        pairs.removeAll { it.first == r }
        pairs.add(r to masked)
        if (pairs.size > MAX_PAIRS) pairs.removeAt(0)
    }

    /** 把文本里出现过的个人级明文换成遮挡值；没有登记过就原样返回。 */
    fun mask(text: String): String {
        if (pairs.isEmpty() || text.isEmpty()) return text
        var out = text
        for ((raw, masked) in pairs) out = out.replace(raw, masked)
        return out
    }
}
