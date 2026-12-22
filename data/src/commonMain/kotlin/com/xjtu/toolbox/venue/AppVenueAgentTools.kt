package com.xjtu.toolbox.venue

import com.xjtu.toolbox.agent.loginFailureReply
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.ensureSite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 直连场馆站的三端共用；[interactive] 同 `AgentToolRegistry.allowInteractiveLogin`，后台调用不弹短信验证。 */
fun venueAgentTools(sessionManager: SessionManager, interactive: Boolean = false): VenueAgentTools = VenueAgentTools(
    source = {
        withContext(Dispatchers.IO) {
            AppVenueSource(sessionManager.ensureSite(LoginType.VENUE, silent = !interactive, userInitiated = interactive))
        }
    },
    loginFailure = { loginFailureReply(LoginType.VENUE, it) },
)
