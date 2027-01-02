package com.xjtu.toolbox.auth

import com.xjtu.toolbox.inbox.SchoolInboxEndpoint
import com.xjtu.toolbox.qrlogin.CasQrLogin
import com.xjtu.toolbox.webvpn.WebVpnCodec
import com.xjtu.toolbox.webvpn.WebVpnUrl
import com.xjtu.toolbox.ywtb.YwtbProfile
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.Url

/** 在学术域钩子之上补充一网通办的资料、服务目录和收件箱，以及扫码确认接口（仅用户主动触发时放行）。 */
internal object CampusLifeSiteHooks : AcademicSiteHooks {
    private val ywtbPages = SchoolInboxEndpoint.entries.mapTo(mutableSetOf(YwtbProfile.URL, YWTB_SERVICE_LIST_URL)) { it.url }
    private val ywtbReferrers = setOf("$SUPERAPP_ORIGIN/", YwtbProfile.headers["Referer"])

    override fun acceptsSite(type: LoginType, url: Url): Boolean =
        AcademicDomainsSiteHooks.acceptsSite(type, url) || type == LoginType.YWTB && url.toString() in ywtbPages

    override fun canPostSite(type: LoginType, url: Url): Boolean =
        AcademicDomainsSiteHooks.canPostSite(type, url) ||
            type == LoginType.YWTB && url.toString() == YWTB_SERVICE_LIST_URL

    override fun acceptsExtraCas(type: LoginType, url: Url, post: Boolean): Boolean =
        type == LoginType.YWTB && CasQrLogin.acceptsRequest(url.toString(), post)

    override fun filterRedirectHeaders(
        type: LoginType,
        source: Url,
        wireSource: Url,
        headers: Headers,
        vpn: WebVpnCodec,
    ): Headers? = AcademicDomainsSiteHooks.filterRedirectHeaders(type, source, wireSource, headers, vpn)

    override fun filterHeader(type: LoginType, name: String, value: String, vpn: WebVpnCodec): String? {
        AcademicDomainsSiteHooks.filterHeader(type, name, value, vpn)?.let { return it }
        if (type != LoginType.YWTB) return null
        if (name.equals(HttpHeaders.Origin, true) && (value == CasQrLogin.ORIGIN || value == SUPERAPP_ORIGIN)) {
            return WebVpnUrl.GATEWAY_ORIGIN
        }
        // 这两页只作来源，不会去请求；和安卓一样换成网关里的地址
        if (name.equals(HttpHeaders.Referrer, true) && value in ywtbReferrers) return vpn.toVpnUrl(value)
        return value.takeIf { CasQrLogin.isClientHeader(name, value) }
    }
}

/** 校园生活域（校园卡、餐券、场馆、学工、图书馆、体育体测）挂载到 [CampusSession] 的站点工厂。 */
internal object CampusLifeDomainsExtension : CampusSiteExtension {
    override fun gatewayScope(type: LoginType): GatewayScope? = AcademicDomainsExtension.gatewayScope(type) ?: when (type) {
        LoginType.CAMPUS_CARD, LoginType.COUPON, LoginType.FITNESS -> GatewayScope(type) { CampusLifeOrigins(type, it) }
        LoginType.SS -> GatewayScope(type, ::SsOrigins)
        else -> null
    }

    override fun createLogin(
        type: LoginType,
        client: CasClient,
        visitor: String,
        rsaKey: String?,
        identity: XJTULogin.AccountType,
    ): XJTULogin? = AcademicDomainsExtension.createLogin(type, client, visitor, rsaKey, identity) ?: when (type) {
        LoginType.CAMPUS_CARD -> CampusCardLogin(client, visitor)
        LoginType.COUPON -> CouponLogin(client, visitor, rsaKey)
        LoginType.SS -> SsLogin(client, visitor, rsaKey)
        LoginType.FITNESS -> KtorFitnessLogin(client, visitor, rsaKey)
        else -> null
    }
}

