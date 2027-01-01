package com.xjtu.toolbox.auth

/** 一网通办会话、个人资料和服务目录使用的身份及终端字段。 */
object YwtbHeaders {
    const val ID_TOKEN = "x-id-token"
    const val SUBJECT = "x-user-name"
    const val TERMINAL = "x-terminal-info"
    const val DEVICE = "x-device-info"
}

/** 移动交大首页，服务目录的请求要写它作来源。 */
const val SUPERAPP_ORIGIN = "https://superapp.xjtu.edu.cn"

/** 一网通办的服务目录，用 POST 读。 */
const val YWTB_SERVICE_LIST_URL = "https://ywtb.xjtu.edu.cn/portal-api/v1/service/list"
