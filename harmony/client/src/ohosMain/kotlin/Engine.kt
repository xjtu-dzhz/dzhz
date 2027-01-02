package com.xjtu.toolbox.core.net

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.curl.Curl

// The OHOS curl KLIB bundles OpenSSL. Use the device trust store, not the
// build machine's OpenSSL path. Fail closed if the trust store is absent.
// Note: Ktor CurlClientEngineConfig does not expose CURLOPT_FRESH_CONNECT /
// CURLOPT_FORBID_REUSE; SiteCall.SUBMIT uses a dedicated single-use HttpClient
// (closed in finally) plus `Connection: close` in CasKtorBindings to guarantee
// zero pooled keep-alive reuse across libcurl.
actual fun toolboxEngine(): HttpClientEngine = Curl.create {
    sslVerify = true
    caInfo = "/system/etc/ssl/certs/cacert.pem"
}
