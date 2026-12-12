package com.xjtu.toolbox.officialservices

/**
 * 内置兜底清单：接口拉不到（断网、一网通办没上线清单接口）时也能用的那批官方入口。
 *
 * 只收学校长期稳定的官方站点——域名和路径都是多年不变的门户级地址，不收具体业务
 * 流程（那些会挪来挪去，正本在一网通办的服务清单里）。前台能从接口拉到在线清单时
 * 以接口为准，这份只在没网时顶上。
 */
val OFFICIAL_SERVICES_SEED: List<OfficialCategory> = listOf(
    OfficialCategory("常用入口", listOf(
        OfficialService(id = "ywtb", name = "一网通办", url = "https://ywtb.xjtu.edu.cn/", department = "师生综合服务大厅"),
        OfficialService(id = "superapp", name = "移动交大", url = "https://superapp.xjtu.edu.cn/", department = "信息门户"),
        OfficialService(id = "jwxt", name = "教务系统", url = "https://jwxt.xjtu.edu.cn/", department = "教务处"),
        OfficialService(id = "jwapp", name = "移动教务", url = "https://jwapp.xjtu.edu.cn/", department = "教务处"),
        OfficialService(id = "lms", name = "思源学堂", url = "https://lms.xjtu.edu.cn/", department = "教务处"),
        OfficialService(id = "lib", name = "图书馆", url = "https://lib.xjtu.edu.cn/", department = "图书馆"),
    )),
    OfficialCategory("校园生活", listOf(
        OfficialService(id = "ncard", name = "校园卡", url = "https://ncard.xjtu.edu.cn/", department = "信息化"),
        OfficialService(id = "dzpz", name = "电子凭证平台", url = "https://dzpz.xjtu.edu.cn/", department = "信息化"),
        OfficialService(id = "xjtu", name = "学校主页", url = "https://www.xjtu.edu.cn/", department = "学校"),
        OfficialService(id = "news", name = "交大新闻网", url = "https://news.xjtu.edu.cn/", department = "党委宣传部"),
    )),
)
