package com.clarklevis.dsh.shared.projection

/** 持续活动只跟踪本机最近一次发起的对话。普通通知范围、打开会话和远端事件均不能授予资格。 */
class AgentActivitySubscription {
    private var current: Pair<String, String>? = null

    fun accept(gatewayId: String, sessionId: String, pendingRequestId: String?, confirmedRequestId: String?): Boolean {
        if (pendingRequestId.isNullOrBlank() || confirmedRequestId != pendingRequestId) return false
        if (gatewayId.isBlank() || sessionId.isBlank()) return false
        current = gatewayId to sessionId
        return true
    }

    fun restore(gatewayId: String, sessionId: String, appInitiated: Boolean) {
        if (appInitiated && current == null && gatewayId.isNotBlank() && sessionId.isNotBlank()) {
            current = gatewayId to sessionId
        }
    }

    fun includes(gatewayId: String, sessionId: String): Boolean =
        current?.first == gatewayId && current?.second == sessionId

    fun finish(gatewayId: String, sessionId: String) {
        if (includes(gatewayId, sessionId)) current = null
    }
}
