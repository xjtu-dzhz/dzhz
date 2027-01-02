package com.xjtu.toolbox.auth

import com.xjtu.toolbox.lms.LmsLogin

/** 测试里经站点通道发一次请求：查询可以重登后再发，带正文的只发一次。 */
internal suspend fun CampusSession.requestJwxt(request: CasRequest, interactive: Boolean): String =
    requestSite(LoginType.JWXT, request, interactive)

internal suspend fun CampusSession.requestLms(url: String, json: String?, interactive: Boolean): String =
    requestSite(LoginType.LMS, CasRequest(url, LmsLogin.API_HEADERS, json = json), interactive)

private suspend fun CampusSession.requestSite(type: LoginType, request: CasRequest, interactive: Boolean): String {
    val reads = request.form == null && request.json == null
    // 后台的会话不许改数据，带正文的只能当作用户在操作
    return channel(type, interactive || !reads)
        .send(request, if (reads) SiteCall.READ else SiteCall.SUBMIT).requireSuccess().text
}
