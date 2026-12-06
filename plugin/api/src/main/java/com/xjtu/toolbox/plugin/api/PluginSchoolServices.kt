package com.xjtu.toolbox.plugin.api

/**
 * Optional school-service bridge, first available in host versionCode 105 (API v2).
 * The PluginContext may also implement this interface. No credentials cross this boundary.
 * Session tokens describe one account activation and expire on account changes or plugin disable.
 */
interface PluginSchoolServices {
    /** Background thread only. Returns {"ok":true,"token":"..."} or {"ok":false,"error":"..."}. */
    fun schoolSession(): String

    /** Memory-only check, safe on the UI thread. Does not authenticate or perform IO. */
    fun isSchoolSessionCurrent(token: String): Boolean

    /**
     * Background thread only. Read-only growth portal POST, with dataJson encoded as data=<JSON>.
     * Only directory endpoints are accepted. Returns {"ok":true,"body":"<school JSON>"}.
     * Login and MFA are handled by the host. Interrupting the caller cancels the operation.
     */
    fun requestSchoolPortal(token: String, path: String, dataJson: String): String

    /**
     * Background thread only. Rechecks the current school's directory by application ID, then
     * opens the host's native business page (or its school portal page for an unknown service).
     * Does not submit a business application. Returns {"ok":true} when navigation is dispatched.
     */
    fun openSchoolService(token: String, applicationId: String): String

    /** UI thread only. Opens the host account page after an explicit user action. */
    fun openSchoolAccounts(): Boolean
}
