package com.xjtu.toolbox.inbox

// 正式实现在 feature/notice 的 InboxTitles.kt，要读组件库的隐私开关，这里没有界面依赖，只给开关关着时的样子。
fun InboxItem.shownBody(): String = body
