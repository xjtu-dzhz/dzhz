# :shared:http

数据层（`:shared:data`）用的 OkHttp / jsoup API 的多平台别名层。

## 结构

| 位置 | 内容 |
|---|---|
| `commonMain/.../http/*.kt` | 与 OkHttp 5.5.0 同形的 `expect` 声明（包 `com.xjtu.toolbox.http`），以及因默认参数、Companion 成员而改成顶层函数的适配点（对照表在 `Http.kt` 顶部） |
| `commonMain/.../html/Html.kt` | 与 jsoup 1.23.2 同形的 `expect` 声明（包 `com.xjtu.toolbox.html`），适配点对照表在文件顶部 |
| `jvmSharedMain` | JVM 与 Android 的 `actual typealias`，直接指回 `okhttp3.*`、`org.jsoup.*`：编译后字节码就是调原库，行为与改造前一致 |
| `commonMain/.../http/mini/` | 迷你 OkHttp：iOS 上的实现。全部逻辑在 common，JVM 上也能编译，供对照测试 |
| `iosMain/.../http/` | iOS 的 `actual typealias` 指向 `mini`，以及 NSURLSession 单跳传输 `NSURLSessionTransport` |
| `iosMain/.../html/` | iOS 的 `actual typealias` 指向 Ksoup |
| `jvmTest/.../http/mini/` | 对照测试：同一场景分别用真 OkHttp 与「迷你实现 + OkHttp 单跳传输」各跑一遍，逐跳比对服务器收到的请求与最终响应 |

## 启用

本模块代码已写好但从未编译，当前不在构建里（`settings.gradle.kts` 里的 `include(":shared:http")` 是注释掉的）。iOS 要用进程内数据层时：

1. 打开 `settings.gradle.kts` 里的 `include(":shared:http")`；
2. `build-logic` 的 `KmpJvmAndroidConventionPlugin` 改回 `ios = true`（本模块与 `:shared:data` 都用这个约定插件）；
3. 编译并跑通 `:shared:http:jvmTest`（对照测试）与 iOS klib 编译，修掉编译问题；
4. 再做 `:shared:data` 的迁移：换 import、建 jvm/android 中间源集、清理 `java.*`。

## 约束

- 被 `actual typealias` 实现的 `expect` 类，成员不能有默认参数；OkHttp 成员带默认参数的，改成顶层 `expect fun` 适配（`Response.header(name)`、`FormBodyBuilder()`、`MultipartBodyBuilder()` 等）。
- 需要编译参数 `-Xexpect-actual-classes`（Beta）。
- 数据层要用别名层里还没有的 OkHttp API 时：在 `commonMain` 补声明，`jvmSharedMain` 补 typealias 或转调，`mini` 补实现（可先 `TODO()`），并在 `jvmTest` 补一条对照场景。

## 迷你 OkHttp 的来源

`mini/` 下的 `HttpUrl`、`Cookie`、`Headers`、`MediaType`、请求体、跳转与拦截器链移植自 OkHttp `parent-5.5.0`（Apache-2.0，见各文件头与 `THIRD_PARTY_NOTICES.md`）。同步上游时以该 tag 为基线比对。

与 OkHttp 的有意差异：

- 主机名只支持 ASCII（非 ASCII 返回 null）；IPv6 只转小写，不压缩。
- Cookie 的公共后缀校验简化为：Domain 比请求主机短且不含点即拒绝。
- 不做重试、认证质询（401/407/408/421/503）、连接池、缓存、代理。
- 不主动加 `Accept-Encoding: gzip`：NSURLSession 自行协商并解压，传输层随后去掉 `Content-Encoding` 与 `Content-Length`。
- NSURLSession 会把多条 `Set-Cookie` 合成一条，传输层拆回多条。
- iOS 上没有独立的连接 / 写超时：`readTimeout` 作空闲超时，`callTimeout` 靠限时等待加取消。
- 协议固定报 `HTTP_1_1`；没有 `handshake`；FormBody 只支持 UTF-8。
- 在主线程调用 `execute()` 直接抛 `IllegalStateException`（对应 Android 的 `NetworkOnMainThreadException`）。
