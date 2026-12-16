package com.xjtu.toolbox.http

// URL、媒体类型、响应头。签名逐个对过 OkHttp 5.5.0（parent-5.5.0）。

expect class HttpUrl {
    val scheme: String
    val username: String
    val password: String
    val host: String
    val port: Int
    val pathSegments: List<String>
    val encodedPath: String
    val query: String?
    val encodedQuery: String?
    val fragment: String?
    val isHttps: Boolean
    val queryParameterNames: Set<String>
    fun queryParameter(name: String): String?
    fun queryParameterValues(name: String): List<String?>
    fun resolve(link: String): HttpUrl?
    fun newBuilder(): Builder

    class Builder() {
        fun scheme(scheme: String): Builder
        fun host(host: String): Builder
        fun port(port: Int): Builder
        fun addPathSegment(pathSegment: String): Builder
        fun addPathSegments(pathSegments: String): Builder
        fun query(query: String?): Builder
        fun addQueryParameter(name: String, value: String?): Builder
        fun setQueryParameter(name: String, value: String?): Builder
        fun fragment(fragment: String?): Builder
        fun build(): HttpUrl
    }
}

// charset(defaultValue = null) 带默认参数且返回 java.nio.charset.Charset，没有声明。
expect class MediaType {
    val type: String
    val subtype: String
    fun parameter(name: String): String?
}

expect class Headers {
    val size: Int
    operator fun get(name: String): String?
    fun names(): Set<String>
    fun values(name: String): List<String>
    fun name(index: Int): String
    fun value(index: Int): String
}
