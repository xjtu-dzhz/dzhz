package com.xjtu.toolbox.attendance

import android.webkit.PermissionRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal const val FACE_HOST = FaceCheckInPolicy.HOST
internal val faceLoginHosts get() = FaceCheckInPolicy.LOGIN_HOSTS

internal fun faceNavigationAllowed(url: String?): Boolean = FaceCheckInPolicy.isNavigationAllowed(url)

/** 相机的范围比主框架更窄。登录页和同站的其他业务也不能申请。 */
internal fun faceCameraAllowed(origin: String?, page: String?): Boolean =
    FaceCheckInPolicy.isExactFaceOrigin(origin) && FaceCheckInPolicy.isStudentPage(page)

/**
 * 一次网页请求对应一次用户确认。系统权限框打开期间网页可能跳走，迟到的结果不能交给下一次申请。
 * [currentPage] 只在主框架已加载、账号未变且页面仍在前台时返回地址。
 */
internal class FaceCameraRequests(private val currentPage: () -> String?) {
    private var pending: PermissionRequest? = null
    private var waitingForSystem = false
    var confirming by mutableStateOf(false)
        private set
    var used = false
        private set

    private fun trusted(request: PermissionRequest) =
        request.resources.singleOrNull() == PermissionRequest.RESOURCE_VIDEO_CAPTURE &&
            faceCameraAllowed(request.origin?.toString(), currentPage())

    fun request(request: PermissionRequest) {
        if (pending != null || waitingForSystem || !trusted(request)) {
            request.deny()
            return
        }
        pending = request
        confirming = true
    }

    fun confirm(requestAndroidPermission: () -> Unit) {
        val request = pending ?: return
        if (!confirming) return
        if (!trusted(request)) return cancel()
        confirming = false
        waitingForSystem = true
        requestAndroidPermission()
    }

    fun permissionResult(granted: Boolean) {
        if (!waitingForSystem) return
        waitingForSystem = false
        val request = pending ?: return
        pending = null
        if (granted && trusted(request)) {
            used = true
            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else request.deny()
    }

    fun cancel() {
        val request = pending ?: return
        pending = null
        confirming = false
        runCatching { request.deny() }
    }

    /** Chromium 自己撤销时，请求已失效，不能再回调 deny。 */
    fun withdrawn(request: PermissionRequest) {
        if (pending !== request) return
        pending = null
        confirming = false
    }
}
