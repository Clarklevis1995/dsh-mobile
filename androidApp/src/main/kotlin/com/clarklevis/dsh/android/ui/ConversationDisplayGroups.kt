package com.clarklevis.dsh.android.ui

import com.clarklevis.dsh.android.localization.appText
import com.clarklevis.dsh.shared.gateway.SessionFork
import com.clarklevis.dsh.shared.protocol.GatewayImageAttachment
import com.clarklevis.dsh.shared.projection.ConversationItem
import com.clarklevis.dsh.shared.projection.ConversationItemKind
import com.clarklevis.dsh.shared.projection.GenuiBlockParser
import com.clarklevis.dsh.shared.projection.GenuiSegment
import com.clarklevis.dsh.shared.projection.MarkdownSegment
import kotlin.math.roundToInt

internal sealed interface ConversationDisplayEntry {
    val id: String
    val contentType: ConversationDisplayContentType

    data class Message(val item: ConversationItem) : ConversationDisplayEntry {
        override val id: String = item.id
        override val contentType: ConversationDisplayContentType = when (item.kind) {
            ConversationItemKind.USER -> ConversationDisplayContentType.USER
            ConversationItemKind.ASSISTANT -> ConversationDisplayContentType.ASSISTANT
            ConversationItemKind.STATUS -> ConversationDisplayContentType.STATUS
            else -> ConversationDisplayContentType.SYSTEM
        }
    }

    data class TimeSeparator(val messageId: String, val epochSeconds: Double) : ConversationDisplayEntry {
        override val id: String = "time-$messageId"
        override val contentType = ConversationDisplayContentType.TIME_SEPARATOR
    }

    data class Process(val group: ConversationProcessGroup) : ConversationDisplayEntry {
        override val id: String = group.id
        override val contentType: ConversationDisplayContentType =
            ConversationDisplayContentType.PROCESS
    }
}

internal enum class ConversationDisplayContentType {
    TIME_SEPARATOR,
    USER,
    ASSISTANT,
    ASSISTANT_HEADER,
    ASSISTANT_MARKDOWN,
    ASSISTANT_GENUI,
    ASSISTANT_FOOTER,
    PROCESS,
    STATUS,
    SYSTEM
}

internal sealed interface ConversationTimelineEntry {
    val id: String
    val contentType: ConversationDisplayContentType
    val images: List<GatewayImageAttachment>

    data class Display(val entry: ConversationDisplayEntry) : ConversationTimelineEntry {
        override val id: String = entry.id
        override val contentType: ConversationDisplayContentType = entry.contentType
        override val images: List<GatewayImageAttachment> =
            (entry as? ConversationDisplayEntry.Message)?.item?.images.orEmpty()
    }

    data class AssistantHeader(val item: ConversationItem) : ConversationTimelineEntry {
        override val id: String = "assistant:${item.id}:header"
        override val contentType = ConversationDisplayContentType.ASSISTANT_HEADER
        override val images = item.images
    }

    data class AssistantMarkdown(
        val messageId: String,
        val blockIndex: Int,
        val markdown: String,
        val knownFiles: List<com.clarklevis.dsh.shared.protocol.PresentedFile> = emptyList(),
        val copyMarkdown: String = markdown,
        val chunkIndex: Int = 0
    ) : ConversationTimelineEntry {
        override val id: String = if (chunkIndex == 0) {
            "assistant:$messageId:markdown:$blockIndex"
        } else {
            "assistant:$messageId:markdown:$blockIndex:$chunkIndex"
        }
        override val contentType = ConversationDisplayContentType.ASSISTANT_MARKDOWN
        override val images = emptyList<GatewayImageAttachment>()
    }

    data class AssistantGenui(
        val segment: GenuiSegment,
        val knownFiles: List<com.clarklevis.dsh.shared.protocol.PresentedFile> = emptyList(),
        val copyMarkdown: String,
        val sourceSessionId: String? = null,
        val isSearchContext: Boolean = false
    ) : ConversationTimelineEntry {
        override val id: String = segment.id
        override val contentType = ConversationDisplayContentType.ASSISTANT_GENUI
        override val images = emptyList<GatewayImageAttachment>()
    }

    data class AssistantFooter(
        val messageId: String,
        val text: String,
        val files: List<com.clarklevis.dsh.shared.protocol.PresentedFile> = emptyList(),
        val speech: List<String>? = null,
        val forkSequence: Int? = null
    ) : ConversationTimelineEntry {
        override val id: String = "assistant:$messageId:footer"
        override val contentType = ConversationDisplayContentType.ASSISTANT_FOOTER
        override val images = emptyList<GatewayImageAttachment>()
    }
}

internal fun makeConversationTimelineEntries(
    entries: List<ConversationDisplayEntry>,
    activeStreamingAssistantMessageId: String? = null,
    sourceSessionId: String? = null,
    isSearchContext: Boolean = false
): List<ConversationTimelineEntry> = buildList {
    val speech = com.clarklevis.dsh.shared.facade.SpeechReplyGroups()
    entries.filterIsInstance<ConversationDisplayEntry.Message>().forEach { (item) ->
        when (item.kind) {
            ConversationItemKind.USER -> speech.user()
            ConversationItemKind.ASSISTANT -> speech.assistant(item.id, item.text)
            else -> Unit
        }
    }
    entries.forEach { entry ->
        val item = (entry as? ConversationDisplayEntry.Message)?.item
        if (
            item?.kind != ConversationItemKind.ASSISTANT ||
            (item.text.isEmpty() && item.files.isEmpty())
        ) {
            add(ConversationTimelineEntry.Display(entry))
            return@forEach
        }

        if (item.images.isNotEmpty()) {
            add(ConversationTimelineEntry.AssistantHeader(item))
        }
        val segments = item.segments
        if (segments == null) {
            splitMarkdownForLazyLayout(item.text).forEachIndexed { index, markdown ->
                add(
                    ConversationTimelineEntry.AssistantMarkdown(
                        messageId = item.id,
                        blockIndex = index,
                        markdown = markdown,
                        knownFiles = item.knownFiles,
                        copyMarkdown = item.text
                    )
                )
            }
        } else {
            segments.forEachIndexed { segmentIndex, segment ->
                when (segment) {
                    is MarkdownSegment -> {
                        splitMarkdownForLazyLayout(segment.text).forEachIndexed { chunkIndex, markdown ->
                            add(
                                ConversationTimelineEntry.AssistantMarkdown(
                                    messageId = item.id,
                                    blockIndex = segmentIndex,
                                    chunkIndex = chunkIndex,
                                    markdown = markdown,
                                    knownFiles = item.knownFiles,
                                    copyMarkdown = item.text
                                )
                            )
                        }
                    }
                    is GenuiSegment -> add(
                        ConversationTimelineEntry.AssistantGenui(
                            segment = segment,
                            knownFiles = item.knownFiles,
                            copyMarkdown = item.text,
                            sourceSessionId = sourceSessionId,
                            isSearchContext = isSearchContext
                        )
                    )
                }
            }
        }
        if (item.id != activeStreamingAssistantMessageId || item.files.isNotEmpty()) {
            val reply = speech.reply(item.id)
            val sequence = if (reply != null && !isSearchContext && sourceSessionId != null &&
                !item.isError && item.id != activeStreamingAssistantMessageId
            ) SessionFork.sequence(sourceSessionId, item.id, item.sourceEventId) else null
            add(ConversationTimelineEntry.AssistantFooter(item.id, item.text, item.files, reply, sequence))
        }
    }
}

/**
 * 最终回复会保留原来的 stream ID 以维持 LazyColumn 行稳定，因此不能只凭 ID 判断仍在流式输出。
 * 当前轮次的流式回复必须位于最近一条用户消息之后，并且会话仍处于运行状态。
 */
internal fun activeStreamingAssistantMessageId(
    items: List<ConversationItem>,
    isSessionRunning: Boolean
): String? {
    if (!isSessionRunning) return null
    val latestUserIndex = items.indexOfLast { it.kind == ConversationItemKind.USER }
    return items.asSequence()
        .drop(latestUserIndex + 1)
        .filter { it.kind == ConversationItemKind.ASSISTANT && it.id.startsWith("stream-") }
        .lastOrNull()
        ?.id
}

/**
 * 只在 Markdown 块边界拆分，围栏代码、表格和列表项自身不会被截断。这样 LazyColumn
 * 无需在用户气泡出现的同一帧测量整篇长回复。
 */
internal fun splitMarkdownForLazyLayout(
    markdown: String,
    targetCharacters: Int = 320
): List<String> = markdownLayoutBlocksCache.getOrPut(markdown, targetCharacters)

/** 流式尾部和历史分页只重分块有变化的正文，缓存同时受字符数和条目数约束。 */
internal class MarkdownLayoutBlocksCache(
    private val maxSourceCharacters: Int = 512_000,
    private val maxEntries: Int = 256,
    private val split: (String, Int) -> List<String> = ::splitMarkdownBlocks
) {
    private data class Key(val markdown: String, val targetCharacters: Int)

    private val values = LinkedHashMap<Key, List<String>>(16, 0.75f, true)
    private var sourceCharacters = 0
    private var generation = 0L

    @Synchronized
    fun clear() {
        values.clear()
        sourceCharacters = 0
        generation += 1
    }

    fun getOrPut(markdown: String, targetCharacters: Int): List<String> {
        val key = Key(markdown, targetCharacters)
        val ticket = synchronized(this) {
            values[key]?.let { return it }
            generation
        }
        // 分块在锁外进行，后台处理长回答时不能挡住主线程命中已有正文。
        val blocks = split(markdown, targetCharacters)
        // 单条超预算时直接返回，不能让长回答挤掉已预热的整个滚动窗口。
        if (markdown.length > maxSourceCharacters) return blocks
        return synchronized(this) {
            values[key]?.let { return it }
            // 内存回收前开始的计算可以完成展示，但不能回填已清空的缓存。
            if (ticket != generation) return blocks
            values[key] = blocks
            sourceCharacters += markdown.length
            val iterator = values.entries.iterator()
            while ((sourceCharacters > maxSourceCharacters || values.size > maxEntries) && iterator.hasNext()) {
                sourceCharacters -= iterator.next().key.markdown.length
                iterator.remove()
            }
            blocks
        }
    }
}

internal val markdownLayoutBlocksCache = MarkdownLayoutBlocksCache()

private fun splitMarkdownBlocks(
    markdown: String,
    targetCharacters: Int
): List<String> {
    if (markdown.length <= targetCharacters) return listOf(markdown)

    val logicalBlocks = mutableListOf<String>()
    val currentBlock = StringBuilder()
    var fenceMarker: String? = null

    fun flushBlock() {
        currentBlock.toString().trimEnd().takeIf(String::isNotEmpty)?.let(logicalBlocks::add)
        currentBlock.clear()
    }

    markdown.lineSequence().forEach { line ->
        val trimmed = line.trimStart()
        val openingFence = when {
            trimmed.startsWith("```") -> "```"
            trimmed.startsWith("~~~") -> "~~~"
            else -> null
        }
        if (openingFence != null) {
            fenceMarker = if (fenceMarker == null) openingFence else {
                fenceMarker.takeUnless { marker -> marker == openingFence }
            }
        }

        if (line.isBlank() && fenceMarker == null) {
            flushBlock()
        } else {
            if (currentBlock.isNotEmpty()) currentBlock.append('\n')
            currentBlock.append(line)
        }
    }
    flushBlock()

    if (logicalBlocks.size <= 1) return listOf(markdown)
    val chunks = mutableListOf<String>()
    val chunk = StringBuilder()
    logicalBlocks.forEach { block ->
        val separatorSize = if (chunk.isEmpty()) 0 else 2
        if (chunk.isNotEmpty() && chunk.length + separatorSize + block.length > targetCharacters) {
            chunks += chunk.toString()
            chunk.clear()
        }
        if (chunk.isNotEmpty()) chunk.append("\n\n")
        chunk.append(block)
    }
    if (chunk.isNotEmpty()) chunks += chunk.toString()
    return chunks.ifEmpty { listOf(markdown) }
}

internal data class ConversationProcessGroup(
    val id: String,
    val items: List<ConversationItem>
) {
    val command: ConversationItem? = items.firstOrNull()?.takeIf {
        it.kind == ConversationItemKind.STATUS
    }

    private val detailItems: List<ConversationItem> = if (command == null) items else items.drop(1)

    val contexts: List<ConversationItem> = detailItems.filter { it.kind == ConversationItemKind.CONTEXT }

    val reasoningText: String = detailItems.asSequence()
        .filter { it.kind == ConversationItemKind.REASONING }
        .map(ConversationItem::text)
        .filter(String::isNotEmpty)
        .joinToString("\n\n")

    val tools: List<ConversationProcessTool> = pairProcessTools(detailItems)

    val commandHasDetailedText: Boolean
        get() = command?.text?.let { it.contains('\n') || it.length > COMMAND_PREVIEW_LIMIT } == true

    val isExpandable: Boolean
        get() = command == null || commandHasDetailedText || detailItems.isNotEmpty()

    val durationSeconds: Double
        get() = when {
            items.size < 2 -> 0.0
            else -> (items.last().epochSeconds - items.first().epochSeconds).coerceAtLeast(0.0)
        }

    val title: String
        get() {
            command?.let {
                val preview = it.text.commandSingleLinePreview()
                return if (preview.isEmpty()) it.title else "${it.title} · $preview"
            }
            if (contexts.isNotEmpty() && tools.isEmpty() && reasoningText.isEmpty()) {
                return if (contexts.size == 1) appText("上下文") else appText("%1\$s 项上下文", contexts.size)
            }
            val base = when {
                durationSeconds >= 60.0 -> {
                    val totalSeconds = durationSeconds.toInt()
                    appText("耗时 %1\$s 分钟 %2\$s 秒", totalSeconds / 60, totalSeconds % 60)
                }
                durationSeconds >= 1.0 -> appText("耗时 %1\$s 秒", durationSeconds.roundToInt())
                else -> appText("思考过程")
            }
            val details = buildList {
                if (contexts.isNotEmpty()) add(appText("%1\$s 项上下文", contexts.size))
                if (tools.isNotEmpty()) add(appText("%1\$s 次工具调用", tools.size))
            }
            return if (details.isEmpty()) base else "$base · ${details.joinToString(" · ")}"
        }

    private companion object {
        const val COMMAND_PREVIEW_LIMIT = 96
    }
}

internal data class ConversationProcessTool(
    val id: String,
    val call: ConversationItem?,
    val result: ConversationItem?
)

internal fun makeConversationDisplayEntries(
    items: List<ConversationItem>,
    imageReferences: Map<String, GatewayImageAttachment> = emptyMap()
): List<ConversationDisplayEntry> {
    val result = mutableListOf<ConversationDisplayEntry>()
    val processItems = mutableListOf<ConversationItem>()
    var previousMessageTime: Double? = null
    // 只在同一轮的正文确实展示相同附件时去重，普通链接与代码示例不算图片。
    val bodyImagesByItem = mutableMapOf<String, Set<String>>()
    val bodyImages = mutableSetOf<String>()
    val pendingImageIds = mutableListOf<String>()
    fun finishTurn() {
        val ids = bodyImages.toSet()
        pendingImageIds.forEach { bodyImagesByItem[it] = ids }
        pendingImageIds.clear()
        bodyImages.clear()
    }
    items.forEach { item ->
        if (item.kind == ConversationItemKind.USER) finishTurn()
        if (item.kind == ConversationItemKind.GENERATED_IMAGES) pendingImageIds += item.id
        if (item.kind == ConversationItemKind.ASSISTANT && ("![" in item.text || "<img" in item.text.lowercase())) {
            val markdownText = item.segments?.joinToString("\n\n") { segment ->
                when (segment) {
                    is MarkdownSegment -> segment.text
                    is GenuiSegment -> GenuiBlockParser.fallbackMarkdown(segment, item.text)
                }
            } ?: item.text
            val document = markdownInteractionParser.parse(markdownText)
            DshMarkdownImagePlugin().beforeRender(document)
            document.accept(object : org.commonmark.node.AbstractVisitor() {
                override fun visit(image: org.commonmark.node.Image) {
                    val path = com.clarklevis.dsh.shared.facade.ConversationFileReferences.filePath(image.destination)
                    imageReferences[path]?.let { bodyImages += it.attachmentId }
                }
            })
        }
    }
    finishTurn()

    fun flushProcess() {
        val first = processItems.firstOrNull() ?: return
        result += ConversationDisplayEntry.Process(
            ConversationProcessGroup(
                id = if (first.kind == ConversationItemKind.STATUS) first.id else "process-${first.id}",
                items = processItems.toList()
            )
        )
        processItems.clear()
    }

    items.forEach { item ->
        when (item.kind) {
            ConversationItemKind.CONTEXT,
            ConversationItemKind.REASONING,
            ConversationItemKind.TOOL,
            ConversationItemKind.JSON_TOOL,
            ConversationItemKind.TOOL_RESULT -> processItems += item

            ConversationItemKind.STATUS -> {
                flushProcess()
                processItems += item
            }

            ConversationItemKind.GENERATED_IMAGES -> {
                val images = item.images.filter { it.attachmentId !in bodyImagesByItem[item.id].orEmpty() }
                if (images.isNotEmpty()) {
                    flushProcess()
                    result += ConversationDisplayEntry.Message(item.copy(images = images))
                }
            }

            ConversationItemKind.USER,
            ConversationItemKind.ASSISTANT,
            ConversationItemKind.SYSTEM -> {
                flushProcess()
                // 首条正式消息显示时间，后续只在间隔超过半小时后显示；工具和状态事件不参与比较。
                if (item.kind != ConversationItemKind.SYSTEM && item.epochSeconds.isFinite() && item.epochSeconds > 0) {
                    val previous = previousMessageTime
                    if (previous == null || item.epochSeconds - previous > 30 * 60) {
                        result += ConversationDisplayEntry.TimeSeparator(item.id, item.epochSeconds)
                    }
                    previousMessageTime = item.epochSeconds
                }
                result += ConversationDisplayEntry.Message(item)
            }
        }
    }
    flushProcess()
    return result
}

private fun String.commandSingleLinePreview(): String =
    lineSequence().joinToString(" ") { it.trim() }
        .replace(Regex("\\s+"), " ")
        .trim()

private fun pairProcessTools(
    items: List<ConversationItem>
): List<ConversationProcessTool> {
    val tools = mutableListOf<ConversationProcessTool>()
    items.forEach { item ->
        when (item.kind) {
            ConversationItemKind.TOOL,
            ConversationItemKind.JSON_TOOL -> tools += ConversationProcessTool(
                id = item.id,
                call = item,
                result = null
            )

            ConversationItemKind.TOOL_RESULT -> {
                val pendingIndex = tools.indexOfFirst { it.result == null }
                if (pendingIndex >= 0) {
                    val pending = tools[pendingIndex]
                    tools[pendingIndex] = pending.copy(result = item)
                } else {
                    tools += ConversationProcessTool(
                        id = item.id,
                        call = null,
                        result = item
                    )
                }
            }

            else -> Unit
        }
    }
    return tools
}
