package com.xjtu.toolbox.main

import com.xjtu.toolbox.nav.AppRoute

internal fun AppRoute.hasDemoContent(): Boolean =
    this == AppRoute.Schedule || this == AppRoute.SchoolCourse || this == AppRoute.CampusCard || this == AppRoute.JwappScore
