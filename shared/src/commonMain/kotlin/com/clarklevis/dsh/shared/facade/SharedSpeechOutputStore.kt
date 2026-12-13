package com.clarklevis.dsh.shared.facade

import com.clarklevis.dsh.shared.gateway.GatewayRequest
import com.clarklevis.dsh.shared.i18n.UiMessage
import com.clarklevis.dsh.shared.projection.GenuiBlockParser
import com.clarklevis.dsh.shared.projection.MarkdownSegment
import com.clarklevis.dsh.shared.protocol.wireJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random

/** 只接收时间线中可见的用户与助手正文。工具、思考和折叠过程不会进入合成请求。 */
class SpeechReplyGroups {
    private val replies = mutableMapOf<String, List<String>>()
    private var parts = mutableListOf<String>()
    private var last: String? = null

    fun user() {
        last?.let { replies[it] = parts }
        parts = mutableListOf()
        last = null
    }

    fun assistant(id: String, text: String) {
        if (text.isBlank()) return
        parts.add(text)
        last = id
    }

    fun reply(id: String): List<String>? = if (last == id) parts else replies[id]
}

class SpeechOutputTransition(
    val activeId: String?,
    val paused: Boolean,
    val pausePlayer: Boolean,
    val resumePlayer: Boolean,
    val requests: List<GatewayRequest>,
    val stopPlayer: Boolean,
    val pcmBase64: String?,
    val error: UiMessage?,
)

/** 每次最多预取一段。取消或切换气泡后，旧请求与旧播放器回调都不能推进新队列。 */
class SharedSpeechOutputStore {
    private var supported = false
    private var activeId: String? = null
    private var pending: String? = null
    private var playing = false
    private var paused = false
    private var buffered: String? = null
    private val segments = ArrayDeque<String>()
    private val nonce = Random.nextLong().toULong().toString(16)
    private var sequence = 0L

    private fun request(text: String? = null, cancel: String? = null): GatewayRequest {
        val id = "tts-$nonce-${++sequence}"
        val type = if (cancel == null) "speech-synthesize" else "speech-stop"
        if (cancel == null) pending = id
        return GatewayRequest(
            requestType = type,
            responseKind = if (cancel == null) "speech-audio" else "speech-stopped",
            correlationId = id,
            payload = buildJsonObject {
                put("type", type)
                put("requestId", id)
                if (cancel != null) put("targetRequestId", cancel) else put("text", requireNotNull(text))
            }.toString(),
            timeoutMilliseconds = 65_000,
        )
    }

    private fun result(
        requests: List<GatewayRequest> = emptyList(),
        stop: Boolean = false,
        pcm: String? = null,
        error: String? = null,
        pausePlayer: Boolean = false,
        resumePlayer: Boolean = false,
    ) = SpeechOutputTransition(activeId, paused, pausePlayer, resumePlayer, requests, stop, pcm, error?.let { UiMessage(it) })

    fun connectionChanged(available: Boolean): SpeechOutputTransition {
        supported = available
        if (!available) pending = null
        return if (!available) stop() else result()
    }

    fun stop(): SpeechOutputTransition {
        val cancel = pending?.let { request(cancel = it) }
        activeId = null
        paused = false
        pending = null
        playing = false
        buffered = null
        segments.clear()
        return result(listOfNotNull(cancel), stop = true)
    }

    fun toggle(id: String, texts: List<String>): SpeechOutputTransition {
        if (id == activeId) {
            paused = !paused
            if (paused) return result(pausePlayer = playing)
            return if (playing) result(resumePlayer = true) else advance()
        }
        val stopped = stop()
        if (!supported) return result(stop = true, error = "voice.outputDisabled")
        for (text in texts) {
            val parsed = GenuiBlockParser.parse(id, text, isFinal = true)
            val prose = parsed?.filterIsInstance<MarkdownSegment>()?.joinToString("\n") { it.text } ?: text
            splitSpeech(prose, segments)
        }
        if (segments.isEmpty()) return result(stopped.requests, stop = true, error = "voice.noReadableText")
        activeId = id
        return result(stopped.requests + request(segments.removeFirst()), stop = true)
    }

    fun failed(requestId: String?, code: String?): SpeechOutputTransition {
        if (requestId == null || requestId != pending) return result()
        pending = null
        stop()
        val message = when (code) {
            "speech/output-unavailable" -> "voice.outputDisabled"
            "speech/sign-in-required", "speech/api-key-invalid" -> "voice.signInRequired"
            "speech/quota-exceeded", "speech/rate-limited" -> "voice.outputLimited"
            else -> "voice.outputFailed"
        }
        return result(stop = true, error = message)
    }

    fun acceptJson(json: String): SpeechOutputTransition {
        val id = pending ?: return result()
        val frame = runCatching { wireJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return result()
        if (frame.voiceString("requestId") != id) return result()
        if (frame.voiceString("kind") == "error") return failed(id, frame.voiceString("code"))
        if (frame.voiceString("kind") != "speech-audio") return result()
        val pcm = frame.voiceString("pcmBase64")
        if (pcm.isNullOrEmpty() || pcm.length > 5_592_408) return failed(id, null)
        pending = null
        buffered = pcm
        return if (playing) result() else advance()
    }

    fun finished(success: Boolean): SpeechOutputTransition {
        if (!playing) return result()
        if (!success) return result(stop().requests, stop = true, error = "voice.outputFailed")
        playing = false
        return advance()
    }

    private fun advance(): SpeechOutputTransition {
        if (paused) return result()
        val pcm = buffered ?: return if (pending == null) stop() else result()
        buffered = null
        playing = true
        val next = segments.removeFirstOrNull()?.let { request(it) }
        return result(listOfNotNull(next), pcm = pcm)
    }
}

private val markdownLink = Regex("""!?\[([^\]\n]*)\]\([^\n)]*\)""")
private val markup = Regex("""(?m)^\s{0,3}(?:#{1,6}|>|[-+*])\s+|[*_`~]{1,3}""")

private fun splitSpeech(markdown: String, output: ArrayDeque<String>) {
    val text = markdown.replace(markdownLink, "$1").replace(markup, "").trim()
    var start = 0
    while (start < text.length) {
        var end = minOf(text.length, start + 120)
        if (end < text.length) {
            val pause = text.lastIndexOfAny("。！？.!?\n，, ".toCharArray(), end - 1)
            if (pause >= start + 32) end = pause + 1
            if (text[end - 1].isHighSurrogate()) end--
        }
        text.substring(start, end).trim().takeIf(String::isNotEmpty)?.let(output::addLast)
        start = end
    }
}
