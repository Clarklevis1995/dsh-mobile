package com.clarklevis.dsh.shared.gateway

/** 分支锚点只能来自当前会话的持久消息。流式回复定稿后仍用原行 ID，真实序号在 sourceEventId 中。 */
object SessionFork {
    fun sequence(sessionId: String, itemId: String, sourceEventId: String?): Int? {
        val eventId = sourceEventId ?: itemId
        val prefix = "$sessionId-"
        if (sessionId.isBlank() || !eventId.startsWith(prefix)) return null
        val tail = eventId.substring(prefix.length)
        return tail.toIntOrNull()?.takeIf { it >= 0 && it.toString() == tail }
    }

    fun childId(sourceId: String, returnedId: String?): String? =
        returnedId?.takeIf { it.isNotBlank() && it == it.trim() && it != sourceId }

    /** 与桌面端使用相同的标题编号，保留已有的全角或半角括号。 */
    fun nextTitle(source: String, existing: List<String>): String {
        val title = source.trim()
        val match = suffix.find(title)
        val base = match?.let { title.substring(0, it.range.first) } ?: "$title "
        val wide = match?.value?.startsWith('（') == true
        var index = match?.value?.drop(1)?.dropLast(1)?.toIntOrNull()?.toLong() ?: 0L
        val used = existing.toSet()
        while (true) {
            index++
            val candidate = if (wide) "$base（$index）" else "$base($index)"
            if (candidate !in used) return candidate
        }
    }

    private val suffix = Regex("""(?:\([0-9]+\)|（[0-9]+）)$""")
}
