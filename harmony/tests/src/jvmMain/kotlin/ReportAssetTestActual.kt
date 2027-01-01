package com.xjtu.toolbox.termreport

private object ReportAssets

internal actual fun reportAsset(name: String): String =
    checkNotNull(ReportAssets::class.java.classLoader.getResourceAsStream("termreport/$name")) { name }
        .use { it.readBytes().decodeToString() }
