package com.clarklevis.dsh.shared.projection

enum class LocalAlertAction { SKIP, MARK_READ, NOTIFY }

object AgentNotificationPolicy {
    const val masterKey = "agentUserNotification.enabled"
    const val preferenceKey = "agentUserNotification.localEnabled"
    const val defaultEnabled = true
    const val allSessionsKey = "agentUserNotification.allSessions"
    const val defaultAllSessions = true

    fun includesSession(allSessions: Boolean, selected: String?, eventSession: String): Boolean =
        eventSession.isNotBlank() && (allSessions || selected == eventSession)


    // 前台已展示的结果无需补发。仍需回答的请求在切到后台时重新判断。
    fun localAction(enabled: Boolean, inBackground: Boolean, requiresResponse: Boolean): LocalAlertAction =
        when {
            !inBackground && !requiresResponse -> LocalAlertAction.MARK_READ
            !enabled || !inBackground -> LocalAlertAction.SKIP
            else -> LocalAlertAction.NOTIFY
        }
}
