package com.xjtu.toolbox.campus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

private fun iconDirectory(accountId: String) =
    Path(iosCachesDirectory(), "official_service_icons", iosAccountHash(accountId))

private fun emptyIcons(directory: Path) {
    if (!SystemFileSystem.exists(directory)) return
    SystemFileSystem.list(directory).forEach { SystemFileSystem.delete(it, mustExist = false) }
}

/** 删除账号时清掉它的服务图标。 */
suspend fun clearIosServiceIcons(accountId: String) = withContext(Dispatchers.IO) {
    val directory = iconDirectory(accountId)
    emptyIcons(directory)
    SystemFileSystem.delete(directory, mustExist = false)
}
