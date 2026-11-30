package com.xjtu.toolbox.growth

import okhttp3.RequestBody
import okio.BufferedSink

/** 连接恢复之外，OkHttp 的 503/421 follow-up 也不得重放学校写操作。 */
internal fun RequestBody.growthOneShot(): RequestBody = GrowthOneShotBody(this)

internal class GrowthOneShotBody(internal val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
    override fun isOneShot() = true
}
