package com.xjtu.toolbox.http

// 请求、响应、请求体、响应体、表单。签名逐个对过 OkHttp 5.5.0（parent-5.5.0）。
// 凡是 OkHttp 里带默认参数的成员，都不能留在 expect 类里（typealias 对不上），改成 HttpAdapters.kt 里的顶层函数。

expect class Request {
    val url: HttpUrl
    val method: String
    val headers: Headers
    val body: RequestBody?
    val isHttps: Boolean
    fun header(name: String): String?
    fun headers(name: String): List<String>
    fun newBuilder(): Builder

    open class Builder() {
        open fun url(url: HttpUrl): Builder
        open fun url(url: String): Builder
        open fun header(name: String, value: String): Builder
        open fun addHeader(name: String, value: String): Builder
        open fun removeHeader(name: String): Builder
        open fun get(): Builder
        open fun head(): Builder
        open fun post(body: RequestBody): Builder
        open fun put(body: RequestBody): Builder
        open fun patch(body: RequestBody): Builder
        open fun method(method: String, body: RequestBody?): Builder
        open fun build(): Request
    }
}

expect class Response : AutoCloseable {
    val request: Request
    val protocol: Protocol
    val message: String
    val code: Int
    val headers: Headers
    val body: ResponseBody
    val priorResponse: Response?
    val isSuccessful: Boolean
    val isRedirect: Boolean
    fun headers(name: String): List<String>
    fun peekBody(byteCount: Long): ResponseBody
    fun newBuilder(): Builder

    // AutoCloseable.close() 在 OkHttp 里是 open 的，显式写出来才对得上 modality。
    override fun close()

    // 拦截器里「短路返回一个假响应」要用。
    open class Builder() {
        open fun request(request: Request): Builder
        open fun protocol(protocol: Protocol): Builder
        open fun code(code: Int): Builder
        open fun message(message: String): Builder
        open fun header(name: String, value: String): Builder
        open fun addHeader(name: String, value: String): Builder
        open fun body(body: ResponseBody): Builder
        open fun build(): Response
    }
}

expect enum class Protocol {
    HTTP_1_0,
    HTTP_1_1,
    SPDY_3,
    HTTP_2,
    H2_PRIOR_KNOWLEDGE,
    QUIC,
    HTTP_3,
}

expect abstract class RequestBody() {
    abstract fun contentType(): MediaType?
    open fun contentLength(): Long
    abstract fun writeTo(sink: BufferedSink)
    open fun isOneShot(): Boolean
}

// byteStream() / charStream() 没有声明：InputStream / Reader 只有 JVM 有，改走 source()。
expect abstract class ResponseBody : AutoCloseable {
    abstract fun contentType(): MediaType?
    abstract fun contentLength(): Long
    abstract fun source(): BufferedSource
    fun bytes(): ByteArray
    fun string(): String
    override fun close()
}

expect class FormBody : RequestBody {
    class Builder {
        fun add(name: String, value: String): Builder
        fun addEncoded(name: String, value: String): Builder
        fun build(): FormBody
    }
}

expect class MultipartBody : RequestBody {
    class Builder {
        fun setType(type: MediaType): Builder
        fun addPart(body: RequestBody): Builder
        fun addFormDataPart(name: String, value: String): Builder
        fun addFormDataPart(name: String, filename: String?, body: RequestBody): Builder
        fun build(): MultipartBody
    }
}
