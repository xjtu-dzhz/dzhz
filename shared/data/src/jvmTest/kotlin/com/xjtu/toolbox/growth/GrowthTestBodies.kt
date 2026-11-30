package com.xjtu.toolbox.growth

import okhttp3.RequestBody

internal fun RequestBody?.growthTestBody(): RequestBody? = (this as? GrowthOneShotBody)?.delegate ?: this
