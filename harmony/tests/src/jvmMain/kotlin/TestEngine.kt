package com.xjtu.toolbox.core.net

import io.ktor.client.engine.HttpClientEngine

actual fun toolboxEngine(): HttpClientEngine = error("Tests must inject a synthetic HTTP engine")
