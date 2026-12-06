package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.account.AccountActivation
import com.xjtu.toolbox.growth.GrowthApplication
import com.xjtu.toolbox.growth.GrowthBusinessType
import com.xjtu.toolbox.nav.AppRoute
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PluginSchoolGatewayTest {
    private class Fixture {
        var activation: AccountActivation? = AccountActivation("synthetic-account", 1)
        var enabled = true
        var main = false
        var requests = 0
        var opens = 0
        var accountsOpened = 0
        var requestBody = """{"code":"0","data":[]}"""
        var afterRequest: () -> Unit = {}
        val gateway = PluginSchoolGateway(
            capture = { activation },
            current = { it == activation },
            active = { enabled },
            mainThread = { main },
            request = { _, _, _ -> requests++; afterRequest(); requestBody },
            open = { _, _ -> opens++; afterRequest(); true },
            accounts = { accountsOpened++; true },
        )
        fun token(): String = json(gateway.schoolSession()).getValue("token").jsonPrimitive.content
    }

    @Test fun sessionTokensAreOpaqueAndRotateWhenTheSameAccountIsReactivated() {
        val f = Fixture()
        val first = f.token()
        assertFalse(first.contains("synthetic-account"))
        assertEquals(first, f.token())
        f.activation = AccountActivation("synthetic-account", 2)
        assertFalse(f.gateway.isSchoolSessionCurrent(first))
        assertNotEquals(first, f.token())
    }

    @Test fun signedOutAndMainThreadCallsDoNotStartRequests() {
        val f = Fixture()
        f.activation = null
        assertEquals("not_logged_in", error(f.gateway.schoolSession()))
        f.main = true
        assertEquals("main_thread", error(f.gateway.schoolSession()))
        assertEquals("main_thread", error(f.gateway.requestSchoolPortal("token", "modules/xszm/getFzxx.do", "{}")))
        assertEquals(0, f.requests)
    }

    @Test fun onlyTheThreeReadOnlyEndpointsAndTheirDocumentedArgumentsAreAccepted() {
        val f = Fixture()
        val token = f.token()
        listOf(
            "https://attacker.example/" to "{}",
            "../getFzxx.do" to "{}",
            "modules/xszm/scyy.do" to """{"YYID":"id"}""",
            "modules/xszm/getFzxx.do" to """{"extra":true}""",
            "modules/xszm/getFxYy.do" to """{"FZDM":null}""",
            "modules/xszm/getFxYy.do" to """{"FZDM":1}""",
            "modules/xszm/getFxYy.do" to """{"FZDM":""}""",
            "modules/xszm/getCyfw.do?redirect=x" to "{}",
        ).forEach { (path, body) ->
            assertEquals("not_allowed", error(f.gateway.requestSchoolPortal(token, path, body)))
        }
        assertEquals(0, f.requests)
        assertTrue(json(f.gateway.requestSchoolPortal(token, "modules/xszm/getFxYy.do", """{"FZDM":"SCYY"}"""))
            .getValue("ok").jsonPrimitive.boolean)
        assertEquals(1, f.requests)
    }

    @Test fun switchingAccountsDiscardsTheResponseAndPreventsFurtherRequests() {
        val f = Fixture()
        val token = f.token()
        f.afterRequest = { f.activation = AccountActivation("another-account", 2) }
        val reply = f.gateway.requestSchoolPortal(token, "modules/xszm/getFzxx.do", "{}")
        assertEquals("account_changed", error(reply))
        assertFalse(reply.contains(f.requestBody))
        assertEquals("account_changed", error(f.gateway.requestSchoolPortal(token, "modules/xszm/getFzxx.do", "{}")))
        assertEquals(1, f.requests)
    }

    @Test fun disablingThePluginDiscardsTheResponseAndRevokesNavigation() {
        val f = Fixture()
        val token = f.token()
        f.afterRequest = { f.enabled = false }
        assertEquals("plugin_unavailable", error(f.gateway.requestSchoolPortal(token, "modules/xszm/getFzxx.do", "{}")))
        assertEquals("plugin_unavailable", error(f.gateway.openSchoolService(token, "id")))
        assertEquals(0, f.opens)
        assertFalse(f.gateway.isSchoolSessionCurrent(token))
    }

    @Test fun onlyAnExplicitForegroundActionOpensAccounts() {
        val f = Fixture()
        assertFalse(f.gateway.openSchoolAccounts())
        f.main = true
        assertTrue(f.gateway.openSchoolAccounts())
        assertEquals(1, f.accountsOpened)
        f.enabled = false
        assertFalse(f.gateway.openSchoolAccounts())
    }

    @Test fun missingOrInvalidTokensCannotOpenBusinessServices() {
        val f = Fixture()
        assertEquals("account_changed", error(f.gateway.openSchoolService("invented", "id")))
        assertEquals(0, f.opens)
        val token = f.token()
        assertEquals("not_allowed", error(f.gateway.openSchoolService(token, "")))
        assertEquals(0, f.opens)
    }

    @Test fun everyKnownBusinessUsesItsExistingNativeRoute() {
        fun app(key: String) = GrowthApplication("school-id", "服务", "/sys/$key/*default/index.do", false)
        assertEquals(AppRoute.HolidayRegistration, pluginGrowthServiceRoute(app("jjrlfxapp")))
        assertEquals(AppRoute.OffCampusHousing, pluginGrowthServiceRoute(app("xwzsappxjtu")))
        GrowthBusinessType.entries.forEach {
            assertEquals(AppRoute.GrowthBusiness(it.appName), pluginGrowthServiceRoute(app(it.appName)))
        }
        assertEquals(AppRoute.GrowthBusiness("publicspace"),
            pluginGrowthServiceRoute(GrowthApplication("space", "公共空间", "https://tuanwei.xjtu.edu.cn/apply", false)))
    }

    @Test fun unknownOrExternalPathsUseTheVerifiedPortalLaunchInsteadOfOpeningTheSuppliedUrl() {
        val application = GrowthApplication("school-id", "新增服务", "https://attacker.example/sys/jbxxapp/index.do", false)
        assertEquals(AppRoute.Browser(application.launchUrl, bare = true), pluginGrowthServiceRoute(application))
    }

    companion object {
        private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject
        private fun error(raw: String) = json(raw).getValue("error").jsonPrimitive.content
    }
}
