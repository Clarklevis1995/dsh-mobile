package com.clarklevis.dsh.shared.facade

import com.clarklevis.dsh.shared.gateway.GatewayRequest
import com.clarklevis.dsh.shared.gateway.GatewayRequestLanePolicy
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64

internal const val PREVIEW_TIMEOUT_MS = 8_000L

/** 只携带本次请求的不可变参数。后台线程不访问 Store，也不持有会话或草稿。 */
class VoiceTranscriptionPlan internal constructor(
    internal val recordingId: String,
    internal val requestId: String,
    internal val preview: Boolean,
    internal val limit: Int,
    private val providerId: String?,
    private val language: String?,
) {
    fun prepare(pcm: ByteArray): PreparedVoiceTranscription = prepareWith(pcm) { Base64.encode(it) }

    internal fun prepareWith(pcm: ByteArray, encode: (ByteArray) -> String): PreparedVoiceTranscription {
        if (pcm.size > VoiceAudioFormat.MAX_CAPTURE_BYTES || pcm.size % 2 != 0) return invalid()
        val size = minOf(pcm.size, limit)
        if (size < VoiceAudioFormat.MIN_PCM_BYTES ||
            (preview && (pcm.size > limit || size < VoiceAudioFormat.BYTES_PER_SECOND / 4))
        ) return PreparedVoiceTranscription(this, pcm.size, null)

        // 仅到达录音上限且硬件多回调了采样窗口时才需要裁剪。
        val samples = if (size == pcm.size) pcm else pcm.copyOf(size)
        val audio = encode(VoiceAudioFormat.recognitionWav(samples, limit))
        val type = "speech-transcribe"
        val metadata = buildJsonObject {
            put("type", type)
            put("requestId", requestId)
            providerId?.let { put("providerId", it) }
            language?.let { put("language", it) }
        }
        // 仅内部生成的标准 Base64 无需逐字符转义，其余字段均由 JSON 序列化器处理。
        val payload = metadata.toString().dropLast(1) + ",\"audioBase64\":\"" + audio + "\"}"
        val request = GatewayRequest(
            requestType = type,
            responseKind = "speech-transcript",
            correlationId = requestId,
            lanePolicy = GatewayRequestLanePolicy.REJECT_IF_BUSY,
            payload = payload,
            timeoutMilliseconds = if (preview) PREVIEW_TIMEOUT_MS else 185_000L,
        )
        return PreparedVoiceTranscription(this, size, request)
    }

    internal fun invalid() = PreparedVoiceTranscription(this, -1, null)
}

class PreparedVoiceTranscription internal constructor(
    internal val plan: VoiceTranscriptionPlan,
    internal val pcmBytes: Int,
    val request: GatewayRequest?,
)
