package com.xjtu.toolbox.mail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.xjtu.toolbox.core.net.createToolboxClient
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

/** 取信里的网络图片。单独一个客户端，不带任何登录状态；离开这封信就关掉。 */
@Composable
internal fun rememberRemoteImages(): suspend (String) -> ByteArray? {
    val images = remember { RemoteImages() }
    DisposableEffect(images) { onDispose(images::close) }
    return images::load
}

private class RemoteImages {
    private var client: HttpClient? = null

    suspend fun load(url: String): ByteArray? {
        if (!isWebUrl(url)) return null
        val http = client ?: createToolboxClient().also { client = it }
        return http.prepareGet(url).execute { response ->
            if (!response.status.isSuccess()) return@execute null
            response.bodyAsChannel().readRemaining(MAX_IMAGE_BYTES + 1).readByteArray().takeIf { it.size <= MAX_IMAGE_BYTES }
        }
    }

    fun close() {
        client?.close()
        client = null
    }
}
