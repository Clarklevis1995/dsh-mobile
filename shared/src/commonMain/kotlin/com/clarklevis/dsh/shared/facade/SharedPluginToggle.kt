package com.clarklevis.dsh.shared.facade

/**
 * 开关请求断线或超时后只核对新目录，不重发写请求。
 * Bundle 名和条目 ID 属于两个命名空间，不能相互确认。
 */
class SharedPluginToggle(requestId: String, name: String, entryId: String?, private val enabled: Boolean) {
    var requestId: String? = requestId
        private set
    val isEntry = entryId != null
    private val targetId = entryId ?: name

    fun interrupt() {
        requestId = null
    }

    fun accepts(responseId: String?): Boolean = responseId != null && requestId == responseId

    fun matchesRow(id: String, entry: Boolean): Boolean =
        requestId == null && id == targetId && entry == isEntry

    fun confirmed(actual: Boolean): Boolean = requestId == null && actual == enabled
}
