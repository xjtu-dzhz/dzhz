package com.xjtu.toolbox.officialservices

import com.xjtu.toolbox.util.decodeUrlComponentOrNull

/**
 * 校外从移动交大网页打开只能校内访问的服务（#1207）。
 *
 * 网页点开这类服务前先问学校的 `networkCheck`，答「不在校内」就弹窗拦下。[NETWORK_CHECK_JS] 让它答「在校内」，
 * 网页随即打开校内地址，再由 [gatewayUrl] 换成网关地址，与「官方服务」宫格走同一条路。
 *
 * @param groups 最近一次取到的服务目录，哪些服务只能校内访问以学校的标记为准
 * @param offCampus 点开服务时是否在校外
 */
class CampusOnlyServices(groups: List<OfficialServiceGroup>, private val offCampus: () -> Boolean) {
    private val services = groups.flatMap { it.services }
        .flatMap { listOf(it) + it.children }
        .filter { it.campusOnly && it.url.isNotEmpty() }
        .map { WebAddress.parse(it.url).behindCas() }

    /** 没有这类服务（多半是目录还没取到）时不改 `networkCheck`：去掉弹窗却换不了地址，只会打开一张空白页。 */
    val isEmpty: Boolean get() = services.isEmpty()

    /** 移动交大的网页 [from] 要打开 [url]：只能校内访问的服务返回网关地址，其余返回 null，照常打开。 */
    fun gatewayUrl(from: String?, url: String, toVpnUrl: (String) -> String): String? {
        if (from == null || !isSuperapp(from) || !offCampus()) return null
        val target = WebAddress.parse(url).behindCas()
        if (services.none { it.covers(target) }) return null
        return runCatching { toVpnUrl(target.raw) }.getOrNull()
    }

    companion object {
        fun isSuperapp(url: String): Boolean =
            url == OfficialServicesQuery.ORIGIN || url.startsWith(OfficialServicesQuery.ORIGIN + "/")

        /** 点开服务之前执行过就有效；重复执行不会重复包装。只改这一个接口的答复，请求照常发出。 */
        const val NETWORK_CHECK_JS = """(function(){if(location.origin!=='${OfficialServicesQuery.ORIGIN}'||window.__xtbCampus)return;window.__xtbCampus=true;
var P=XMLHttpRequest.prototype,open=P.open;
var text=Object.getOwnPropertyDescriptor(P,'responseText').get,body=Object.getOwnPropertyDescriptor(P,'response').get;
function inside(v){if(typeof v!=='string')return v&&v.code===0?Object.assign({},v,{data:true}):v;
try{var d=JSON.parse(v);return d&&d.code===0?JSON.stringify(Object.assign(d,{data:true})):v;}catch(e){return v;}}
function answer(x,name,get){Object.defineProperty(x,name,{configurable:true,get:function(){var v=get.call(x);return x.readyState===4?inside(v):v;}});}
P.open=function(method,url){if(/\/service\/networkCheck(\?|$)/.test(String(url))){answer(this,'responseText',text);answer(this,'response',body);}
return open.apply(this,arguments);};})()"""
    }
}

/** 比对服务地址用：网页打开前会补上令牌参数、改写转义，不能直接比字符串。 */
private class WebAddress(val raw: String, private val page: String, private val route: String, private val params: Map<String, String>) {
    /** 网页会把部分服务包成统一认证的登录地址，真正要去的在 `service` 里。 */
    fun behindCas(): WebAddress = params["service"]?.takeIf { page in CAS_PAGES }?.let(::parse) ?: this

    /** [other] 是不是打开了这个服务：地址相同，且带着这个服务自己的参数（同一地址靠参数区分不同的服务）。 */
    fun covers(other: WebAddress): Boolean = page == other.page && route == other.route &&
        params.all { (name, value) -> TOKEN in value || other.params[name] == value }

    companion object {
        private const val TOKEN = "{idToken}"
        private val CAS_PAGES = setOf("https://login.xjtu.edu.cn/cas/login", "https://cas.xjtu.edu.cn/cas/login")

        fun parse(url: String): WebAddress {
            // `#` 后面也可能带参数：单页应用的路由没有 `?` 时，网页把令牌补在那里
            val (page, query) = split(url.substringBefore('#'))
            val (route, routeQuery) = split(url.substringAfter('#', ""))
            return WebAddress(url, normalize(page), route, query + routeQuery)
        }

        private fun split(part: String): Pair<String, Map<String, String>> =
            decode(part.substringBefore('?')).trimEnd('/') to part.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }

        /** 浏览器交来的地址主机名是小写、不带默认端口，目录里的不一定。 */
        private fun normalize(page: String): String {
            val path = page.indexOf('/', page.indexOf("://") + 3).let { if (it < 0) page.length else it }
            val origin = page.take(path).lowercase()
            return origin.removeSuffix(if (origin.startsWith("http://")) ":80" else ":443") + page.drop(path)
        }

        private fun decode(text: String): String = decodeUrlComponentOrNull(text) ?: text
    }
}
