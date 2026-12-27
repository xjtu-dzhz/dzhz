package com.xjtu.toolbox.agent

import com.xjtu.toolbox.core.net.toolboxEngine
import com.xjtu.toolbox.util.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.HttpStatement
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.parseUrl
import io.ktor.utils.io.readLineStrict
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import kotlinx.serialization.json.*
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** 用户配置的几个远程 MCP 服务，合成一组工具。协议与审批规则由各宿主共享。 */
class McpAgentTools(
    servers: List<McpServer>,
    confirm: suspend (endpoint: String, tool: String, arguments: String) -> Boolean,
    private val active: () -> Boolean = { true },
    client: HttpClient = mcpClient(),
) : AgentTools {
    /** 名字当参数用，重名的后面加编号。 */
    private val services: Map<String, McpService> = buildMap {
        servers.forEach { server ->
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) server.label else "${server.label} ($it)" }.first { it !in this }
            put(name, McpService(server, confirm, active, client))
        }
    }

    override val toolDefinitions = """[
      {"type":"function","function":{"name":"mcp_list_tools","description":"列出用户配置的远程 MCP 服务的工具及参数结构。","parameters":{"type":"object","properties":{}}}},
      {"type":"function","function":{"name":"mcp_call_tool","description":"调用远程 MCP 工具，名称和参数以 mcp_list_tools 的返回为准。每次调用都要用户在界面上确认。","parameters":{"type":"object","properties":{"name":{"type":"string"},"arguments":{"type":"object"},"server":{"type":"string","description":"工具所在的服务，即清单里的 server。只有一个服务时不用填。"}},"required":["name","arguments"]}}}
    ]"""

    @OptIn(ExperimentalUuidApi::class)
    private val discoveryScope = Uuid.random().toString()
    override fun discoveryScopeOf(toolName: String): String = discoveryScope
    override fun rateLimitKeyOf(toolName: String) = "mcp"
    override fun isExternalSource(toolName: String): Boolean = true

    override suspend fun execute(name: String, argsJson: String): String {
        check(active()) { "MCP 配置不可用或账号已切换" }
        return when (name) {
            "mcp_list_tools" -> listAll().toString()
            "mcp_call_tool" -> {
                val args = AppJson.parseToJsonElement(argsJson).jsonObject
                val tool = args["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val arguments = args["arguments"] as? JsonObject ?: error("arguments 必须是对象")
                serviceFor(args["server"]?.jsonPrimitive?.contentOrNull, tool).call(tool, arguments)
            }
            else -> ToolReply.notFound("tool", name)
        }
    }

    /** 一个服务连不上不影响别的：那一个只列出原因。 */
    private suspend fun listAll(): JsonArray {
        services.values.singleOrNull()?.let { return JsonArray(it.listTools()) }
        return coroutineScope {
            services.map { (label, service) ->
                async {
                    try {
                        service.listTools().map { JsonObject(it.jsonObject + ("server" to JsonPrimitive(label))) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        listOf(buildJsonObject { put("server", label); put("error", e.message ?: "连接失败") })
                    }
                }
            }.awaitAll()
        }.flatten().let(::JsonArray)
    }

    private fun serviceFor(server: String?, tool: String): McpService {
        services.values.singleOrNull()?.let { return it }
        if (!server.isNullOrBlank()) return requireNotNull(services[server]) { "没有名为「$server」的服务，可用：${services.keys.joinToString("、")}" }
        return requireNotNull(services.values.filter { tool in it.available }.singleOrNull()) {
            "请用 server 指明工具所在的服务，可用：${services.keys.joinToString("、")}"
        }
    }

    companion object {
        /** 设置页的「测试连接」：连得上就返回一句结果，连不上抛出原因。 */
        suspend fun test(server: McpServer, active: () -> Boolean = { true }): String =
            "连接成功，可用工具 ${McpService(server, { _, _, _ -> false }, active, mcpClient()).listTools().size} 个"
    }
}

/** 一个 Streamable HTTP MCP 服务的连接。 */
private class McpService(
    private val server: McpServer,
    private val confirm: suspend (endpoint: String, tool: String, arguments: String) -> Boolean,
    private val active: () -> Boolean,
    private val client: HttpClient,
) {
    private val mutex = Mutex()
    private var session: String? = null
    private var protocol = "2025-06-18"
    private var initialized = false
    private var nextId = 0
    var available = emptySet<String>()
        private set

    suspend fun call(tool: String, arguments: JsonObject): String {
        if (tool !in available) listTools()
        require(tool in available) { "远程服务不存在此工具，请先重新查询清单" }
        require(arguments.toString().length <= 32_768) { "工具参数过长" }
        if (!confirm(server.endpoint, tool, arguments.toString())) {
            return "用户拒绝了远程工具调用；未执行。不要自行重试。"
        }
        requireActive()
        return mutex.withLock {
            requireActive()
            initialize()
            rpc("tools/call", buildJsonObject {
                put("name", tool)
                put("arguments", arguments)
            }).toString()
        }
    }

    suspend fun listTools(): List<JsonElement> = mutex.withLock {
        initialize()
        val tools = mutableListOf<JsonElement>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val result = rpc("tools/list", buildJsonObject { cursor?.let { put("cursor", it) } })
            tools += result["tools"]?.jsonArray.orEmpty()
            require(tools.size <= 512) { "远程工具数量超过限制" }
            cursor = result["nextCursor"]?.jsonPrimitive?.contentOrNull
            if (cursor != null) require(cursors.add(cursor)) { "远程工具分页游标重复" }
        } while (cursor != null)
        available = tools.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.toSet()
        tools
    }

    private suspend fun initialize() {
        requireActive()
        if (initialized) return
        val result = rpc("initialize", buildJsonObject {
            put("protocolVersion", protocol)
            put("capabilities", buildJsonObject {})
            put("clientInfo", buildJsonObject { put("name", "xjtu-toolbox"); put("version", "1.0") })
        })
        val negotiated = result["protocolVersion"]?.jsonPrimitive?.content.orEmpty()
        require(negotiated in setOf("2025-06-18", "2025-03-26")) { "服务使用暂不支持的 MCP 协议版本" }
        protocol = negotiated
        require(result["capabilities"]?.jsonObject?.containsKey("tools") == true) { "此 MCP 服务未提供工具能力" }
        send(buildJsonObject { put("jsonrpc", "2.0"); put("method", "notifications/initialized") }, null)
        initialized = true
    }

    private suspend fun rpc(method: String, params: JsonObject): JsonObject {
        val id = ++nextId
        val response = send(buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
        }, id) ?: error("MCP 没有返回结果")
        if (response.containsKey("error")) {
            val code = response["error"]?.jsonObject?.get("code")?.jsonPrimitive?.content.orEmpty()
            error("MCP 请求失败（$code），请检查服务配置")
        }
        return response["result"] as? JsonObject ?: error("MCP 返回的结果格式不正确")
    }

    private suspend fun send(payload: JsonObject, id: Int?): JsonObject? {
        requireActive()
        com.xjtu.toolbox.auth.checkSessionGuard()
        val raw = validatedEndpoint()
        // 边收边读：收到自己的结果就返回，不等事件流关闭；超过上限立即断开，不先把整份响应存进内存
        return try {
            preparePayload(raw, payload).execute { response ->
                recordResponseStatus(response)
                if (id == null) return@execute null
                val type = response.headers[HttpHeaders.ContentType].orEmpty()
                if (isEventStream(type)) readEventStreamReply(response, id) else readJsonReply(response, id)
            }
        } catch (_: IOException) {
            // 底层异常里带着完整地址，地址参数可能有密钥；这句话会显示出来，也会交给模型
            throw IOException("MCP 连接失败，请检查网络与服务地址")
        }
    }

    private fun validatedEndpoint(): String {
        val raw = server.endpoint.trim()
        val parsed = parseUrl(raw) ?: error("MCP 地址无效")
        val schemeOk = isAllowedScheme(parsed)
        val authorityOk = parsed.host.isNotBlank() && parsed.user.isNullOrEmpty() &&
            parsed.password.isNullOrEmpty() && parsed.fragment.isEmpty()
        require(schemeOk && authorityOk) { "MCP 地址需要 HTTPS，本机回环地址可使用 HTTP" }
        return raw
    }

    private fun isAllowedScheme(parsed: Url): Boolean =
        parsed.protocol == URLProtocol.HTTPS ||
            (parsed.protocol == URLProtocol.HTTP && parsed.host in LOOPBACK_HOSTS)

    private suspend fun preparePayload(raw: String, payload: JsonObject): HttpStatement = client.preparePost {
        url(raw)
        method = HttpMethod.Post
        header(HttpHeaders.Accept, "application/json, text/event-stream")
        if (server.token.isNotBlank()) header(HttpHeaders.Authorization, "Bearer ${server.token.trim()}")
        session?.let { header("Mcp-Session-Id", it) }
        if (payload["method"]?.jsonPrimitive?.content != "initialize") header("MCP-Protocol-Version", protocol)
        contentType(ContentType.Application.Json)
        setBody(payload.toString())
    }

    private fun recordResponseStatus(response: HttpResponse) {
        if (response.status.value == 404 && session != null) {
            initialized = false
            session = null
        }
        require(response.status.isSuccess()) { statusErrorMessage(response.status.value) }
        response.headers["Mcp-Session-Id"]?.let {
            require(it.length <= 1024 && it.all { c -> c.code in 33..126 }) { "MCP 会话标识无效" }
            session = it
        }
    }

    private fun statusErrorMessage(code: Int): String = when (code) {
        401, 403 -> "MCP 鉴权失败，请检查令牌或服务授权"
        404 -> "MCP 地址或会话失效，请重新连接（不会自动重试写入）"
        else -> "MCP HTTP $code"
    }

    private fun isEventStream(contentType: String): Boolean =
        contentType.substringBefore(';').trim().equals(ContentType.Text.EventStream.toString(), ignoreCase = true)

    private suspend fun readEventStreamReply(response: HttpResponse, id: Int): JsonObject {
        val channel = response.bodyAsChannel()
        val data = StringBuilder()
        var read = 0L
        while (true) {
            val line = channel.readLineStrict(1_048_576L) ?: break
            read += line.length
            require(read <= MAX_RESPONSE_BYTES) { "MCP 响应过长" }
            if (line.isEmpty() && data.isNotEmpty()) {
                val event = AppJson.parseToJsonElement(data.toString()).jsonObject
                data.clear()
                if (isMatchingRpcReply(event, id)) return event
            } else if (line.startsWith("data:")) {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
            }
        }
        error("MCP 事件流中缺少请求结果")
    }

    private fun isMatchingRpcReply(event: JsonObject, id: Int): Boolean =
        event["id"]?.jsonPrimitive?.intOrNull == id && ("result" in event || "error" in event)

    private suspend fun readJsonReply(response: HttpResponse, id: Int): JsonObject {
        val bytes = response.bodyAsChannel().readRemaining(MAX_RESPONSE_BYTES + 1L).readByteArray()
        require(bytes.size <= MAX_RESPONSE_BYTES) { "MCP 响应过长" }
        val json = AppJson.parseToJsonElement(bytes.decodeToString()).jsonObject
        require(json["id"]?.jsonPrimitive?.intOrNull == id) { "MCP 响应编号不匹配" }
        return json
    }

    private fun requireActive() {
        check(active()) { "MCP 配置不可用或账号已切换" }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 2_097_152
        val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")
    }
}

private fun mcpClient(): HttpClient = HttpClient(toolboxEngine()) {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 35_000
        requestTimeoutMillis = 45_000
    }
}
