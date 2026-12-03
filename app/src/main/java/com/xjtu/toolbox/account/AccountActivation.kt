package com.xjtu.toolbox.account

/**
 * 资料类异步结果落盘 / 发布前的归属校验。
 *
 * 调用开始时记下目标账号与 [AccountContext.switchEpoch]，写之前再比一次当前值。
 * 只比账号 ID 不够：切到 B 再切回 A 之后 ID 会「变回去」，但代数已经推进过，
 * 那一趟抓回来的仍是 B 的资料。
 */
internal fun accountActivationUnchanged(
    account: String?,
    epoch: Long,
    currentAccount: String?,
    currentEpoch: Long,
): Boolean = account != null && account == currentAccount && epoch == currentEpoch
