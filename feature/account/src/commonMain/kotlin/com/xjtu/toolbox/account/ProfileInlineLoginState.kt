package com.xjtu.toolbox.account

/** 统一身份认证登录表单的状态：手机的「我的」页、桌面和网页的登录页共用（见 [LoginCard]）。 */
data class ProfileInlineLoginState(
    val username: String,
    val onUsernameChange: (String) -> Unit,
    val password: String,
    val onPasswordChange: (String) -> Unit,
    val isBusy: Boolean,
    val error: String? = null,
    val progress: (() -> Float)? = null,
    val busyText: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val buttonLabel: String? = null,
    val localHint: String? = null,
    val onSubmit: () -> Unit,
)
