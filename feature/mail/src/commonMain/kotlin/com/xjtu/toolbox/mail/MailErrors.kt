package com.xjtu.toolbox.mail

import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.mail.l10n.MailStrings
import io.github.xjtudzhz.email.client.MailException

/** 给用户看的一句话。服务器原文和库里的英文消息不直接显示。 */
internal fun mailError(error: Throwable, action: String): String {
    val strings = MailStrings.current
    return when (error) {
        is MailException.Authentication -> strings.errorPassword
        is MailException.Network -> strings.errorNetwork
        is MailException.Tls -> strings.errorTls
        is MailException.NotFound -> strings.errorGone
        is MailException.Rejected -> strings.errorRejected(action)
        is MailException.Protocol -> strings.errorProtocol(action)
        else -> FriendlyError.of(error, action)
    }
}
