package com.clarklevis.dsh.shared.facade

import com.clarklevis.dsh.shared.projection.ConversationSegment
import com.clarklevis.dsh.shared.projection.GenuiBlockParser
import com.clarklevis.dsh.shared.projection.GenuiSegment
import com.clarklevis.dsh.shared.projection.GenuiSegmentState
import com.clarklevis.dsh.shared.projection.MarkdownSegment

data class BotReplyFooter(val timeMs: Long?, val actionText: String, val bubbleSegmentIndex: Int? = null)

data class BotReplyDecoration(
    val joinsPrevious: Boolean = false,
    val joinsNext: Boolean = false,
    val footer: BotReplyFooter? = null,
)

private data class ReplyTurn(val sessionId: String, val turn: Long, val author: String)

private fun BotChatMessage.bubbleText(segment: ConversationSegment): String? =
    when (segment) {
        is MarkdownSegment -> segment.text
        is GenuiSegment -> if (segment.state == GenuiSegmentState.INVALID) {
            GenuiBlockParser.fallbackMarkdown(segment, text)
        } else null
    }?.trim()?.takeIf(String::isNotEmpty)

/** 轮次决定操作归属，相邻的同轮回复共享气泡接缝。 */
internal fun botReplyDecorations(
    messages: List<BotChatMessage>,
    chat: BotChat?,
    work: BotLiveWork?,
): Map<String, BotReplyDecoration> {
    val turns = linkedMapOf<ReplyTurn, MutableList<BotChatMessage>>()
    fun author(message: BotChatMessage) = message.botId ?: chat?.id?.takeUnless { chat.room }
    fun isReply(message: BotChatMessage) = !message.streaming && !message.id.startsWith("stream:") &&
        (message.kind == "bot" || message.kind == "post" ||
            (message.kind == "view" && message.errorCallouts.isEmpty()) || message.confirmation != null)
    fun turnKey(message: BotChatMessage): ReplyTurn? {
        val turn = message.turn ?: return null
        val author = author(message) ?: return null
        return ReplyTurn(message.sessionId, turn, author).takeIf { message.sessionId.isNotEmpty() }
    }

    return buildMap {
        fun addFooter(rows: List<BotChatMessage>) {
            val last = rows.last()
            val time = rows.lastOrNull { it.timeMs != null }?.timeMs
            if (last.kind != "view" && last.confirmation == null && work != null &&
                time != null && work.turnStartedAtMs?.let { time >= it } == true &&
                last.sessionId == (chat?.sessionId ?: chat?.id) && (work.botId == null || work.botId == author(last))) return
            val (host, segmentIndex) = rows.asReversed().firstNotNullOfOrNull { message ->
                val segments = message.genuiSegments
                val bubbleIndex = segments.indexOfLast { message.bubbleText(it) != null }
                if (segments.isEmpty() || bubbleIndex >= 0 || message.images.isNotEmpty()) {
                    message to bubbleIndex.takeIf { it >= 0 }
                } else null
            } ?: return
            val text = rows.filter { it.kind == "bot" || it.kind == "post" }
                .map { message ->
                    val segments = message.genuiSegments
                    if (segments.isEmpty()) message.text
                    else segments.mapNotNull { message.bubbleText(it) }.joinToString("\n\n")
                }.filter(String::isNotBlank).joinToString("\n\n")
            val shownTime = time.takeIf { rows.size == 1 }
            if (shownTime != null || text.isNotEmpty()) {
                val decoration = get(host.id) ?: BotReplyDecoration()
                put(host.id, decoration.copy(footer = BotReplyFooter(shownTime, text, segmentIndex)))
            }
        }

        val keys = messages.map { if (isReply(it)) turnKey(it) else null }
        messages.forEachIndexed { index, message ->
            if (!isReply(message)) return@forEachIndexed
            val key = keys[index]
            if (key == null) {
                addFooter(listOf(message))
            } else {
                val joinsPrevious = key == keys.getOrNull(index - 1)
                val joinsNext = key == keys.getOrNull(index + 1)
                if (joinsPrevious || joinsNext) put(message.id, BotReplyDecoration(joinsPrevious, joinsNext))
                turns.getOrPut(key) { mutableListOf() } += message
            }
        }
        turns.values.forEach(::addFooter)
    }
}
