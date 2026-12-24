package com.xjtu.toolbox.core.net.webdav

import com.xjtu.toolbox.core.net.toolboxEngine
import com.xjtu.toolbox.util.LogRedact
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.*
import io.ktor.http.content.ByteArrayContent
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readRemaining
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

/** WebDAV 同步配置；[toString] 会脱敏密码字段。 */
data class WebDavConfig(
    val serverUrl: String,
    val remoteDir: String = "dzhz-backup",
    val username: String = "",
    val password: String = "",
    val fileName: String = WebDavUrlPolicy.DEFAULT_FILE_NAME,
) {
    override fun toString(): String {
        val masked = if (password.isEmpty()) "<empty>" else "***"
        return "WebDavConfig(serverUrl=$serverUrl, remoteDir=$remoteDir, username=$username, password=$masked, fileName=$fileName)"
    }
}

/** 远端备份文件元数据。 */
data class RemoteBackupMeta(
    val exists: Boolean,
    val fileName: String,
    val sizeBytes: Long? = null,
    val lastModified: String? = null,
    val etag: String? = null,
)

/** 构造关闭重定向且带统一超时的 WebDAV 专用 Ktor 客户端。 */
fun createWebDavHttpClient(engine: HttpClientEngine = toolboxEngine()): HttpClient =
    HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 60_000
            socketTimeoutMillis = 30_000
        }
    }

/** 极简 KMP WebDAV 客户端：探测、元数据、逐级建目录上传与流式有界下载。 */
class WebDavClient(
    private val clientProvider: () -> HttpClient = { createWebDavHttpClient() },
    private val ownsClient: Boolean = true,
) {
    companion object {
        const val DEFAULT_MAX_DOWNLOAD_BYTES: Long = 64L * 1024 * 1024
        private const val CHUNK_BYTES: Long = 16L * 1024
        private const val REDIRECT_MSG = "服务端返回重定向，已拦截以防凭据泄露"
        private const val NET_FAIL_MSG = "WebDAV 网络请求失败"
        private val PROPFIND = HttpMethod.parse("PROPFIND")
        private val MKCOL = HttpMethod.parse("MKCOL")
        private val AUTH_HDR_RE = Regex("""(?i)authorization\s*[:=]\s*[^\r\n,;]+""")
        private val AUTH_SCHEME_RE = Regex("""(?i)\b(?:basic|bearer)\s+\S+""")

        fun createHttpClient(engine: HttpClientEngine = toolboxEngine()): HttpClient = createWebDavHttpClient(engine)
    }

    private data class Target(
        val base: ValidatedWebDavUrl,
        val remoteDir: String,
        val fileName: String,
        val username: String,
        val password: String,
    )

    /** 探测目录可达性与鉴权状态，并读取目标备份文件元数据。 */
    suspend fun testConnection(config: WebDavConfig): Result<RemoteBackupMeta> =
        withClient(config) { client, t ->
            val url = WebDavUrlPolicy.buildDirUrl(t.base, t.remoteDir)
            val checkFile = client.prepareRequest(url) {
                method = PROPFIND
                header(HttpHeaders.Depth, "0")
                applyAuth(t)
            }.execute { resp ->
                guardStatus(resp.status)
                when (resp.status) {
                    HttpStatusCode.NotFound -> false
                    HttpStatusCode.MethodNotAllowed, HttpStatusCode.NotImplemented -> true
                    else -> if (resp.status.isSuccess()) true else error("WebDAV 连接失败（HTTP ${resp.status.value}）")
                }
            }
            if (checkFile) fetchMeta(client, t) else RemoteBackupMeta(exists = false, fileName = t.fileName)
        }

    /** 发送 HEAD 读取目标备份文件元数据；404 返回 `exists = false`。 */
    suspend fun fetchMetadata(config: WebDavConfig): Result<RemoteBackupMeta> =
        withClient(config) { client, t -> fetchMeta(client, t) }

    /** 逐级创建远端目录（MKCOL）并上传 zip 备份（PUT）。 */
    suspend fun upload(config: WebDavConfig, bytes: ByteArray): Result<RemoteBackupMeta> =
        withClient(config) { client, t ->
            ensureDir(client, t)
            val url = WebDavUrlPolicy.buildFileUrl(t.base, t.remoteDir, t.fileName)
            client.prepareRequest(url) {
                method = HttpMethod.Put
                applyAuth(t)
                setBody(ByteArrayContent(bytes, ContentType.Application.Zip))
            }.execute { resp ->
                guardStatus(resp.status)
                if (!resp.status.isSuccess()) error("上传备份失败（HTTP ${resp.status.value}）")
                readMeta(t.fileName, resp.headers, bytes.size.toLong())
            }
        }

    /** 流式有界下载远端备份文件，超限立即中止避免 OOM。 */
    suspend fun download(config: WebDavConfig, maxBytes: Long = DEFAULT_MAX_DOWNLOAD_BYTES): Result<ByteArray> {
        if (maxBytes <= 0L) return badArg("下载上限必须大于 0")
        return withClient(config) { client, t ->
            val url = WebDavUrlPolicy.buildFileUrl(t.base, t.remoteDir, t.fileName)
            client.prepareRequest(url) {
                method = HttpMethod.Get
                applyAuth(t)
            }.execute { resp ->
                guardStatus(resp.status)
                if (resp.status == HttpStatusCode.NotFound) error("远端备份文件不存在（HTTP 404）")
                if (!resp.status.isSuccess()) error("下载备份失败（HTTP ${resp.status.value}）")
                val declared = resp.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                if (declared != null && declared > maxBytes) error("远端备份超过大小上限")
                readBounded(resp.bodyAsChannel(), maxBytes)
            }
        }
    }

    private fun validateConfig(c: WebDavConfig): Result<Target> {
        val base = WebDavUrlPolicy.validateServerUrl(c.serverUrl).getOrElse { return Result.failure(it) }
        if (base.policy == UrlTransportPolicy.INSECURE_PUBLIC_HTTP) return badArg("非局域网地址必须使用 HTTPS")
        val dir = WebDavUrlPolicy.normalizeRemoteDir(c.remoteDir).getOrElse { return Result.failure(it) }
        val file = WebDavUrlPolicy.normalizeFileName(c.fileName).getOrElse { return Result.failure(it) }
        if (c.username.any { it == ':' || it.isISOControl() }) return badArg("用户名包含非法字符")
        if (c.password.any { it.isISOControl() }) return badArg("密码包含非法字符")
        return Result.success(Target(base, dir, file, c.username, c.password))
    }

    private suspend fun <T> withClient(config: WebDavConfig, block: suspend (HttpClient, Target) -> T): Result<T> {
        val t = validateConfig(config).getOrElse { return Result.failure(it) }
        return try {
            val client = clientProvider()
            val value = try {
                block(client, t)
            } finally {
                if (ownsClient) client.close()
            }
            Result.success(value)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(IllegalStateException(errorMessage(failure, t)))
        }
    }

    private suspend fun fetchMeta(client: HttpClient, t: Target): RemoteBackupMeta {
        val url = WebDavUrlPolicy.buildFileUrl(t.base, t.remoteDir, t.fileName)
        return client.prepareRequest(url) {
            method = HttpMethod.Head
            applyAuth(t)
        }.execute { resp ->
            guardStatus(resp.status)
            when {
                resp.status == HttpStatusCode.NotFound -> RemoteBackupMeta(exists = false, fileName = t.fileName)
                resp.status.isSuccess() -> readMeta(t.fileName, resp.headers)
                else -> error("获取备份信息失败（HTTP ${resp.status.value}）")
            }
        }
    }

    private suspend fun ensureDir(client: HttpClient, t: Target) {
        if (t.remoteDir.isEmpty()) return
        val parts = mutableListOf<String>()
        for (segment in t.remoteDir.split('/')) {
            parts.add(segment)
            val url = WebDavUrlPolicy.buildDirUrl(t.base, parts.joinToString("/"))
            client.prepareRequest(url) {
                method = MKCOL
                applyAuth(t)
            }.execute { resp ->
                guardStatus(resp.status)
                when {
                    resp.status.isSuccess() || resp.status == HttpStatusCode.MethodNotAllowed -> Unit
                    resp.status == HttpStatusCode.Conflict -> error("创建远端目录失败：上级目录不存在（HTTP 409）")
                    else -> error("创建远端目录失败（HTTP ${resp.status.value}）")
                }
            }
        }
    }

    private suspend fun readBounded(channel: ByteReadChannel, maxBytes: Long): ByteArray {
        val out = Buffer()
        while (true) {
            currentCoroutineContext().ensureActive()
            val rem = maxBytes - out.size
            val limit = when {
                rem >= CHUNK_BYTES -> CHUNK_BYTES
                rem <= 0L -> 1L
                else -> rem + 1L
            }
            if (out.transferFrom(channel.readRemaining(limit)) == 0L) break
            if (out.size > maxBytes) error("远端备份超过大小上限")
        }
        return out.readByteArray()
    }

    private fun readMeta(fileName: String, headers: Headers, fixedSize: Long? = null): RemoteBackupMeta =
        RemoteBackupMeta(
            exists = true,
            fileName = fileName,
            sizeBytes = fixedSize ?: headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf { it >= 0L },
            lastModified = headers[HttpHeaders.LastModified]?.takeIf { it.isNotBlank() },
            etag = headers[HttpHeaders.ETag]?.takeIf { it.isNotBlank() },
        )

    private fun HttpRequestBuilder.applyAuth(t: Target) {
        if (t.username.isNotEmpty() || t.password.isNotEmpty()) basicAuth(t.username, t.password)
    }

    private fun guardStatus(status: HttpStatusCode) {
        if (status.value in 300..399) error(REDIRECT_MSG)
        if (status.value == 401 || status.value == 403) error("WebDAV 鉴权失败（HTTP ${status.value}）")
    }

    private fun errorMessage(failure: Exception, t: Target): String = when (failure) {
        is HttpRequestTimeoutException -> "WebDAV 请求超时"
        is ConnectTimeoutException -> "WebDAV 连接超时"
        is SocketTimeoutException -> "WebDAV 读写超时"
        else -> sanitize(failure.message, t)
    }

    private fun sanitize(raw: String?, t: Target): String {
        if (raw.isNullOrBlank()) return NET_FAIL_MSG
        var s = raw.replace(AUTH_HDR_RE, "Authorization: <redacted>").replace(AUTH_SCHEME_RE, "<redacted>")
        if (t.password.isNotEmpty()) s = s.replace(t.password, "***")
        if (t.username.isNotEmpty() || t.password.isNotEmpty()) {
            s = s.replace(Base64.encode("${t.username}:${t.password}".encodeToByteArray()), "***")
        }
        return LogRedact.redact(s).trim().ifEmpty { NET_FAIL_MSG }
    }

    private fun badArg(msg: String): Result<Nothing> = Result.failure(IllegalArgumentException(msg))
}
