package com.clarklevis.dsh.shared.facade

import com.clarklevis.dsh.shared.gateway.GatewayRequest
import com.clarklevis.dsh.shared.gateway.GatewayRequestLanePolicy
import com.clarklevis.dsh.shared.i18n.UiMessage
import com.clarklevis.dsh.shared.protocol.wireJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.random.Random

private const val WAVEFORM_HISTORY_SIZE = 45
private const val WAVEFORM_TRIGGER_LEVEL = 0.08f
private const val SECONDS_PER_MINUTE = 60
private const val SWIPE_DISTANCE = 64f
private const val PREVIEW_INTERVAL_MS = 1_300L
private const val QUIET_RMS = 0.001f
private const val MAX_LEVEL_GAP_MS = 150L
private const val MAX_PREVIEW_INTERVAL_MS = 5_000L

/** 两端只渲染此状态；识别流程、音量归一化与草稿冲突策略只有一份。 */
data class SharedVoiceInputSnapshot(
    val phase: String = "idle",
    val voiceMode: Boolean = false,
    val keyboardVisible: Boolean = false,
    val supported: Boolean = false,
    val connected: Boolean = false,
    val ready: Boolean = false,
    val canPrepare: Boolean = false,
    val preparing: Boolean = false,
    val preparationProgress: Double = 0.0,
    val level: Float = 0f,
    val waveformLevels: List<Float> = List(WAVEFORM_HISTORY_SIZE) { 0f },
    val waveformActive: Boolean = false,
    val alertMessage: UiMessage? = null,
    val recordingSeconds: Double = 0.0,
    val recordingLimitSeconds: Double = VoiceAudioFormat.MAX_DURATION_SECONDS,
    val cancelArmed: Boolean = false,
    val editArmed: Boolean = false,
    val liveTranscript: String = "",
    /** 正常松手后供气泡过渡使用。发送始终只采用整段识别的结果。 */
    val releasePreview: String = "",
    val error: UiMessage? = null,
    val pendingTranscript: String? = null,
) {
    val hint: UiMessage get() = UiMessage("voice.hint")
    val visualActivity: Float get() = if (waveformActive) 1f else 0f
    val active: Boolean get() = phase != "idle"

    // 松手后任务继续在后台执行，蒙层和输入保护只随用户持有录音显示。
    val overlayVisible: Boolean get() = phase in setOf("authorizing", "starting", "recording")
    val inputBlocked: Boolean get() = phase in setOf("authorizing", "starting", "recording")
    val touchPending: Boolean get() = phase == "priming"
    val recording: Boolean get() = phase in setOf("authorizing", "starting", "recording", "stopping")

    /** 蒙层外不显示状态行；为 null 时平台不渲染。 */
    val status: UiMessage? get() =
        when {
            !overlayVisible -> null
            cancelArmed -> UiMessage("voice.status.releaseToCancel")
            editArmed -> UiMessage("voice.status.releaseToEdit")
            phase == "authorizing" -> UiMessage("voice.status.authorizing")
            phase == "starting" -> UiMessage("voice.status.starting")
            phase == "recording" -> UiMessage("voice.status.recording")
            preparing -> UiMessage("voice.status.preparing")
            else -> error
        }
}

data class VoiceHardwareEffect(
    val action: String,
    val recordingId: String = "",
    val discard: Boolean = false,
    val message: UiMessage? = null,
    val delayMilliseconds: Long = 0,
    val previewBytes: Int = 0,
)

data class SharedVoiceInputTransition(
    val snapshot: SharedVoiceInputSnapshot,
    val requests: List<GatewayRequest> = emptyList(),
    val effects: List<VoiceHardwareEffect> = emptyList(),
    val draftUpdate: String? = null,
    /** 仅正常松手后的最终转写携带目标会话。调用方通过原有输入栏提交流程发送。 */
    val submitContext: String? = null,
    /** 与终稿一起交付，避免平台在同一帧收到松手和终稿时丢失预览。 */
    val submitPreview: String = "",
)

/** 平台主线程串行发送 UI/硬件 Intent；一个状态源接收携带录音 ID 的 I/O effect 回调。 */
@Suppress("TooManyFunctions")
class SharedVoiceInputStore {
    private var state = SharedVoiceInputSnapshot()
    private var contextId: String? = null
    private var draft = ""
    private var originalDraft = ""
    private var originalRevision = 0L
    private var draftRevision = 0L
    private val nonce = Random.nextLong().toULong().toString(16)
    private var ordinal = 0L
    private var recordingId: String? = null
    private var catalogId: String? = null
    private var followId: String? = null
    private var preparationId: String? = null
    private var providerId: String? = null
    private var catalogSignInRequired = false
    private var language: String? = null
    private var recordedProvider: String? = null
    private var recordedLanguage: String? = null
    private var startedAt = 0L
    private var phaseStartedAt = 0L
    private var stopWhenCaptureStarts = false
    private var captureReady = false
    private var sendOnRelease = false
    private var holdingWithImages = false
    private var quietSince: Long? = null
    private var lastLevelAt: Long? = null
    private var lastPreviewAt = 0L
    private var previewDirty = false
    private var readingPreview = false
    private var previewId: String? = null
    private var pendingFinal: GatewayRequest? = null
    private var maxAudioBytes = VoiceAudioFormat.MAX_CAPTURE_BYTES
    private var maxDurationSeconds = VoiceAudioFormat.MAX_DURATION_SECONDS

    fun snapshot(): SharedVoiceInputSnapshot = state

    private fun id() = "voice-$nonce-${++ordinal}"

    private fun result(
        requests: List<GatewayRequest> = emptyList(),
        effects: List<VoiceHardwareEffect> = emptyList(),
        draftUpdate: String? = null,
    ) = SharedVoiceInputTransition(state, requests, effects, draftUpdate)

    private fun request(
        type: String,
        requestId: String = id(),
        content: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {
        },
    ): GatewayRequest {
        val response =
            when (type) {
                "speech-subscribe" -> "speech-subscribed"
                "speech-prepare" -> "speech-preparing"
                "speech-cancel" -> "speech-cancelled"
                else -> type
            }
        return GatewayRequest(
            requestType = type,
            responseKind = response,
            correlationId = requestId,
            lanePolicy = when (type) {
                "speech-catalog", "speech-subscribe" -> GatewayRequestLanePolicy.COALESCE_LATEST
                else -> GatewayRequestLanePolicy.REJECT_IF_BUSY
            },
            payload =
                buildJsonObject {
                    put("type", type)
                    put("requestId", requestId)
                    content()
                }.toString(),
        )
    }

    fun open(context: String, currentDraft: String): SharedVoiceInputTransition {
        val cancelled = if (contextId != context && contextId != null) suspendCapture() else result()
        if (contextId != context) {
            state = state.copy(voiceMode = false, pendingTranscript = null, error = null, alertMessage = null)
        }
        contextId = context
        val draftTransition = draftChanged(currentDraft)
        return cancelled.copy(
            snapshot = state,
            effects =
            cancelled.effects + draftTransition.effects +
                if (canWarmCapture()) listOf(VoiceHardwareEffect("warmCapture")) else emptyList()
        )
    }

    // 附件与文字同属一份草稿。识别期间增删附件时，结果只能由用户手动插入。
    fun attachmentsChanged(): SharedVoiceInputTransition {
        if (state.active) draftRevision++
        if (state.releasePreview.isNotEmpty()) state = state.copy(releasePreview = "")
        return result()
    }

    fun draftChanged(value: String): SharedVoiceInputTransition {
        if (draft != value) {
            draft = value
            draftRevision++
        }
        if (value.isNotBlank() && !state.recording && !state.touchPending) return setVoiceMode(false)
        return result()
    }

    /** 输入方式由共享层持有；退出语音态只取消持有中的录音，后台转写仍可回填草稿。 */
    fun setVoiceMode(enabled: Boolean): SharedVoiceInputTransition {
        if (!enabled) {
            sendOnRelease = false
            if (state.releasePreview.isNotEmpty()) state = state.copy(releasePreview = "")
        }
        if (state.voiceMode == enabled) return result()
        val cancelled = if (!enabled && (state.inputBlocked || state.touchPending)) cancel() else result()
        state = state.copy(voiceMode = enabled, keyboardVisible = if (enabled) false else state.keyboardVisible)
        val effects = when {
            !enabled -> listOf(VoiceHardwareEffect("releaseCapture"))
            canWarmCapture() -> listOf(VoiceHardwareEffect("warmCapture"))
            else -> emptyList()
        }
        return cancelled.copy(snapshot = state, effects = cancelled.effects + effects)
    }

    private fun canWarmCapture(): Boolean = contextId != null && state.voiceMode && !state.keyboardVisible && state.ready && !state.active

    fun keyboardChanged(visible: Boolean): SharedVoiceInputTransition {
        state = state.copy(keyboardVisible = visible)
        return if (visible) setVoiceMode(false) else result()
    }

    fun connectionChanged(
        connected: Boolean,
        supported: Boolean,
    ): SharedVoiceInputTransition {
        if (!connected || !supported) {
            val cancelled = suspendCapture()
            catalogId = null
            catalogSignInRequired = false
            followId = null
            state =
                state.copy(
                    connected = connected,
                    supported = supported,
                    ready = false,
                    canPrepare = false,
                    preparing = false,
                )
            return cancelled.copy(snapshot = state, requests = emptyList())
        }
        if (state.connected && state.supported && followId != null) return result()
        state = state.copy(connected = true, supported = true, ready = false, canPrepare = false, preparing = false)
        catalogId = id()
        followId = id()
        return result(
            listOf(
                request("speech-catalog", requireNotNull(catalogId)),
                request("speech-subscribe", requireNotNull(followId)),
            ),
        )
    }

    private fun beginCapture(
        phase: String,
        nowMilliseconds: Long,
    ) {
        stopWhenCaptureStarts = false
        captureReady = false
        recordingId = id()
        holdingWithImages = false
        sendOnRelease = false
        quietSince = null
        lastLevelAt = null
        lastPreviewAt = nowMilliseconds
        resetPreview()
        phaseStartedAt = nowMilliseconds
        originalDraft = draft
        originalRevision = draftRevision
        recordedProvider = providerId
        recordedLanguage = language
        state =
            state.copy(
                phase = phase,
                error = null,
                alertMessage = null,
                waveformLevels = List(WAVEFORM_HISTORY_SIZE) { 0f },
                level = 0f,
                waveformActive = false,
                recordingSeconds = 0.0,
                cancelArmed = false,
                editArmed = false,
                liveTranscript = "",
                pendingTranscript = null,
            )
    }

    /** 已授权时从真实 down 启动预采集；未确认长按前不显示蒙层、不发送音频。 */
    fun touchDown(
        nowMilliseconds: Long,
        microphoneGranted: Boolean,
    ): SharedVoiceInputTransition {
        if (!state.voiceMode ||
            !microphoneGranted ||
            state.active ||
            state.keyboardVisible ||
            !state.connected ||
            !state.supported ||
            !state.ready
        ) {
            return result()
        }
        beginCapture("priming", nowMilliseconds)
        return result(effects = listOf(VoiceHardwareEffect("startTicker"), VoiceHardwareEffect("start", requireNotNull(recordingId))))
    }

    /** 短按或原生手势失败只丢弃预采集，不影响已经确认的长按或后台转写。 */
    fun touchFinished(): SharedVoiceInputTransition = if (state.touchPending) cancel() else result()

    fun shortImagePress(): SharedVoiceInputTransition =
        if (state.active) result() else result(
            effects = listOf(VoiceHardwareEffect("showToast", message = UiMessage("voice.tooShort"))),
        )

    /** 图片旁的长按属于一次性录音，保留文字编辑器和已有的说明、引用。 */
    fun pressWithImages(nowMilliseconds: Long): SharedVoiceInputTransition {
        if (state.active) return result()
        state = state.copy(keyboardVisible = false)
        return startHold(nowMilliseconds, withImages = true)
    }

    fun press(nowMilliseconds: Long): SharedVoiceInputTransition =
        if (state.voiceMode) startHold(nowMilliseconds, withImages = false) else result()

    private fun startHold(nowMilliseconds: Long, withImages: Boolean): SharedVoiceInputTransition {
        if (state.touchPending) {
            state = state.copy(phase = if (captureReady) "recording" else "starting")
            phaseStartedAt = nowMilliseconds
            return result(effects = listOf(VoiceHardwareEffect("hapticStart")))
        }
        if (state.active || state.keyboardVisible) return result()
        val unavailableMessage =
            when {
                !state.connected -> UiMessage("voice.unavailable.notConnected")
                !state.supported -> UiMessage("voice.unavailable.unsupported")
                !state.ready && state.preparing -> UiMessage("voice.unavailable.preparing")
                !state.ready && catalogSignInRequired -> UiMessage("voice.signInRequired")
                !state.ready -> UiMessage("voice.unavailable.notReady")
                else -> null
            }
        if (unavailableMessage != null) {
            state = state.copy(alertMessage = unavailableMessage, error = null)
            return result()
        }
        beginCapture("authorizing", nowMilliseconds)
        holdingWithImages = withImages
        return result(
            effects =
                listOf(
                    VoiceHardwareEffect("startTicker"),
                    VoiceHardwareEffect("hapticStart"),
                    VoiceHardwareEffect("permission", requireNotNull(recordingId)),
                ),
        )
    }

    fun permissionResult(
        id: String,
        granted: Boolean,
        nowMilliseconds: Long,
    ): SharedVoiceInputTransition {
        if (id != recordingId || state.phase != "authorizing") return result()
        if (!granted) return fail(UiMessage("voice.permissionDenied"))
        phaseStartedAt = nowMilliseconds
        state = state.copy(phase = "starting")
        return result(effects = listOf(VoiceHardwareEffect("start", id)))
    }

    fun captureStarted(
        id: String,
        nowMilliseconds: Long,
    ): SharedVoiceInputTransition {
        if (id == recordingId && state.phase == "stopping" && stopWhenCaptureStarts) {
            stopWhenCaptureStarts = false
            phaseStartedAt = nowMilliseconds
            return result(effects = listOf(stopCapture(id)))
        }
        if (id == recordingId && state.touchPending) {
            captureReady = true
            startedAt = nowMilliseconds
            return result()
        }
        if (id == recordingId && state.phase == "recording") return result()
        if (id != recordingId || state.phase != "starting") {
            return result(effects = listOf(VoiceHardwareEffect("stop", id, true)))
        }
        startedAt = nowMilliseconds
        phaseStartedAt = nowMilliseconds
        captureReady = true
        state = state.copy(phase = "recording")
        return result()
    }

    fun captureFailed(
        id: String,
        message: UiMessage,
    ): SharedVoiceInputTransition =
        when {
            id != recordingId -> result()
            state.touchPending -> cancel()
            else -> fail(message)
        }

    fun level(
        id: String,
        rms: Float,
        nowMilliseconds: Long,
    ): SharedVoiceInputTransition {
        if (id != recordingId || state.phase !in setOf("priming", "recording")) return result()
        // 只抵扣已经连续采集到的静音。回调缺失、过期或尾音恢复时仍保留完整收尾窗口。
        val continuous = lastLevelAt?.let { nowMilliseconds - it in 0..MAX_LEVEL_GAP_MS } == true
        quietSince = when {
            rms !in 0f..QUIET_RMS -> null
            continuous -> quietSince ?: nowMilliseconds
            else -> nowMilliseconds
        }
        lastLevelAt = nowMilliseconds
        val normalized =
            if (rms.isFinite()) {
                (
                    (
                        20.0 *
                            ln(
                                rms.coerceIn(0.0001f, 1f).toDouble(),
                            ) / ln(10.0) + 55.0
                    ) / 55.0
                ).coerceIn(0.0, 1.0).toFloat()
            } else {
                0f
            }
        // 波形阈值只控制动画。低音量、停顿后的新音频和慢请求期间的尾音都标记为待预览。
        if (rms.isFinite() && rms > 0f) previewDirty = true
        val weight = if (normalized > state.level) 0.55f else 0.18f
        val smoothed = state.level + (normalized - state.level) * weight
        // 首次有效声音后保持波形到本次录音结束；停顿只降低振幅，不再退回自由粒子。
        state =
            state.copy(
                level = smoothed,
                waveformLevels = state.waveformLevels.drop(1) + smoothed,
                waveformActive = state.waveformActive || normalized > WAVEFORM_TRIGGER_LEVEL,
            )
        return result()
    }

    fun pointerMoved(verticalDistance: Float) = drag(0f, verticalDistance)

    fun drag(horizontal: Float, vertical: Float): SharedVoiceInputTransition {
        if (!state.overlayVisible) return result()
        // 斜向上滑时优先取消；回到原位可撤销选择。
        val cancel = vertical < -SWIPE_DISTANCE && -vertical >= abs(horizontal)
        val edit = !cancel && abs(horizontal) >= SWIPE_DISTANCE
        if (cancel == state.cancelArmed && edit == state.editArmed) return result()
        state = state.copy(cancelArmed = cancel, editArmed = edit)
        return result(effects = if (cancel || edit) listOf(VoiceHardwareEffect("hapticCancel")) else emptyList())
    }

    fun release(nowMilliseconds: Long): SharedVoiceInputTransition {
        if (state.phase !in setOf("authorizing", "starting", "recording")) return result()
        val preview = state.liveTranscript
        val finished = finishHold(nowMilliseconds)
        sendOnRelease = state.phase == "stopping" && !state.editArmed &&
            (holdingWithImages || (state.voiceMode && originalDraft.isEmpty()))
        if (sendOnRelease && originalRevision == draftRevision && !state.keyboardVisible && preview.isNotEmpty()) {
            state = state.copy(releasePreview = preview)
        }
        return finished.copy(snapshot = state, effects = listOf(VoiceHardwareEffect("hapticRelease")) + finished.effects)
    }

    // 自动达到录音上限也结束录音，但不伪造一次用户松手的触感。
    private fun finishHold(nowMilliseconds: Long): SharedVoiceInputTransition {
        if (state.phase == "authorizing" || state.cancelArmed) return cancel()
        resetPreview()
        state = state.copy(liveTranscript = "")
        val stopPreview = cancelPreview()
        if (state.phase == "starting") {
            stopWhenCaptureStarts = true
            state = state.copy(phase = "stopping", level = 0f, waveformActive = false)
            phaseStartedAt = nowMilliseconds
            return result(requests = stopPreview)
        }
        if (state.phase != "recording") return result()
        state = state.copy(phase = "stopping", level = 0f, waveformActive = false)
        phaseStartedAt = nowMilliseconds
        return result(requests = stopPreview, effects = listOf(stopCapture(requireNotNull(recordingId))))
    }

    private fun stopCapture(id: String): VoiceHardwareEffect {
        val tail = VoiceInputInteraction.CAPTURE_TAIL_MILLISECONDS
        val last = lastLevelAt
        val quiet = quietSince
        val captured = if (last != null && quiet != null && phaseStartedAt - last in 0..MAX_LEVEL_GAP_MS) {
            (last - quiet).coerceIn(0L, tail)
        } else 0L
        return VoiceHardwareEffect("stop", id, delayMilliseconds = tail - captured)
    }

    fun transcriptionPlan(id: String, preview: Boolean): VoiceTranscriptionPlan? {
        if (id != recordingId) return null
        if (preview && (!readingPreview || state.phase != "recording")) return null
        if (!preview && state.phase != "stopping") return null
        return VoiceTranscriptionPlan(id, if (preview) id() else id, preview, allowedPcmBytes(), recordedProvider, recordedLanguage)
    }

    fun captureFinished(id: String, pcmBase64: String, nowMilliseconds: Long): SharedVoiceInputTransition =
        acceptEncoded(id, pcmBase64, false, nowMilliseconds)

    fun previewCaptured(id: String, pcmBase64: String): SharedVoiceInputTransition =
        acceptEncoded(id, pcmBase64, true, 0L)

    private fun acceptEncoded(id: String, encoded: String, preview: Boolean, now: Long): SharedVoiceInputTransition {
        val plan = transcriptionPlan(id, preview) ?: return result()
        val pcm = runCatching { Base64.decode(encoded) }.getOrNull()
        return transcriptionReady(if (pcm == null) plan.invalid() else plan.prepare(pcm), now)
    }

    /** 后台处理期间可能已经松手、取消、断线或切换会话。只有当前录音可以提交。 */
    fun transcriptionReady(prepared: PreparedVoiceTranscription, nowMilliseconds: Long): SharedVoiceInputTransition {
        val plan = prepared.plan
        if (plan.recordingId != recordingId) return result()
        if (plan.preview) {
            if (!readingPreview || state.phase != "recording") return result()
            readingPreview = false
            if (state.cancelArmed || prepared.request == null || plan.limit > allowedPcmBytes()) return result()
            previewId = plan.requestId
            return result(listOf(prepared.request))
        }
        if (state.phase != "stopping") return result()
        if (prepared.pcmBytes < 0) return fail(UiMessage("voice.recordingInvalid"))
        if (prepared.pcmBytes == 0) return noSpeech()
        val finalRequest = prepared.request ?: return fail(UiMessage("voice.recordingLimitTooSmall"))
        if (plan.limit > allowedPcmBytes()) return fail(UiMessage("voice.recordingLimitTooSmall"))
        phaseStartedAt = nowMilliseconds
        state =
            state.copy(
                phase = "transcribing",
                recordingSeconds =
                    prepared.pcmBytes / VoiceAudioFormat.BYTES_PER_SECOND.toDouble(),
            )
        // 每个连接只允许一个转写请求。取消回执可能先于预览任务退出，等原请求结束再发整段。
        if (previewId != null) pendingFinal = finalRequest
        return result(requests = if (pendingFinal == null) listOf(finalRequest) else emptyList(),
            effects = listOf(VoiceHardwareEffect("releaseCapture")))
    }

    private fun allowedPcmBytes() = minOf(
        maxAudioBytes - VoiceAudioFormat.WAV_HEADER_BYTES,
        (maxDurationSeconds * VoiceAudioFormat.BYTES_PER_SECOND).toInt(),
    ).coerceAtLeast(0) / 2 * 2

    private fun cancelPreview() = listOfNotNull(previewId?.let { target ->
        request("speech-cancel") { put("targetRequestId", target) }
    })

    private fun resetPreview() {
        readingPreview = false
        previewDirty = false
    }

    private fun finishPreview(text: String?): SharedVoiceInputTransition {
        previewId = null
        // 每次回包都是完整假设，允许改写开头、缩短文本或纠正标点。空回包和超时保留上次有效预览。
        if (state.phase == "recording" && !text.isNullOrBlank()) {
            state = state.copy(liveTranscript = text.trim())
        }
        val finalRequest = pendingFinal
        pendingFinal = null
        return result(requests = listOfNotNull(finalRequest))
    }

    fun tick(nowMilliseconds: Long): SharedVoiceInputTransition {
        // 弱网时避免预览长时间遮挡历史，识别和自动发送仍正常继续。
        if (state.releasePreview.isNotEmpty() && nowMilliseconds - phaseStartedAt >= 3000L) {
            state = state.copy(releasePreview = "")
        }
        if (state.phase == "recording") {
            state =
                state.copy(
                    recordingSeconds = ((nowMilliseconds - startedAt).coerceAtLeast(0) / 1000.0),
                )
            if (state.recordingSeconds >= state.recordingLimitSeconds) {
                val finished = finishHold(nowMilliseconds)
                if (finished.snapshot.phase != "stopping") return finished
                val seconds = ceil(state.recordingLimitSeconds).toInt()
                val limit = "${seconds / SECONDS_PER_MINUTE}:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"
                return finished.copy(
                    effects = finished.effects +
                        VoiceHardwareEffect("showToast", message = UiMessage("voice.limitReached", listOf(limit)))
                )
            }
            // 长录音逐渐降低整段上传频率。最多一个在途请求和一个待更新标记，不排队重放中间快照。
            val interval = ((nowMilliseconds - startedAt) / 10).coerceIn(PREVIEW_INTERVAL_MS, MAX_PREVIEW_INTERVAL_MS)
            if (previewDirty && !state.cancelArmed && !readingPreview && previewId == null &&
                nowMilliseconds - lastPreviewAt >= interval) {
                lastPreviewAt = nowMilliseconds
                readingPreview = true
                previewDirty = false
                return result(effects = listOf(VoiceHardwareEffect("preview", requireNotNull(recordingId),
                    previewBytes = allowedPcmBytes())))
            }
        }
        if (previewId != null && nowMilliseconds - lastPreviewAt >= PREVIEW_TIMEOUT_MS + 500) {
            val stop = if (state.phase == "recording") cancelPreview() else emptyList()
            val finished = finishPreview(null)
            return finished.copy(requests = stop + finished.requests)
        }
        val timeout = if (state.phase == "transcribing") 180_000 else 30_000
        if (state.active && state.phase != "recording" &&
            nowMilliseconds - phaseStartedAt >= timeout
        ) {
            return fail(UiMessage("voice.timeout"))
        }
        return result()
    }

    fun prepare(): SharedVoiceInputTransition {
        val provider = providerId ?: return result()
        if (!state.canPrepare || state.preparing) return result()
        preparationId = id()
        state = state.copy(preparing = true, error = null)
        return result(listOf(request("speech-prepare", requireNotNull(preparationId)) { put("providerId", provider) }))
    }

    fun acceptJson(json: String): SharedVoiceInputTransition {
        val frame = runCatching { wireJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return result()
        return when (frame.voiceString("kind")) {
            "speech-catalog", "speech-state" -> acceptCatalog(frame)
            "speech-transcript" -> acceptTranscript(frame)
            "error" -> acceptError(frame.voiceString("requestId"), frame.voiceString("message")?.let { UiMessage.raw(it) })
            else -> result()
        }
    }

    private fun acceptCatalog(frame: JsonObject): SharedVoiceInputTransition {
        val requestId = frame.voiceString("requestId")
        if (requestId == null || requestId !in listOf(catalogId, followId)) return result()
        catalogId = null
        val catalog = VoiceCatalogState.parse(frame)
        catalogSignInRequired = catalog.error?.key == "voice.signInRequired"
        providerId = catalog.providerId
        language = catalog.language
        maxAudioBytes = catalog.maxAudioBytes ?: maxAudioBytes
        maxDurationSeconds = catalog.maxDurationSeconds ?: maxDurationSeconds
        state =
            state.copy(
                ready = catalog.ready,
                canPrepare = catalog.canPrepare,
                preparing = catalog.preparing,
                preparationProgress = catalog.progress,
                recordingLimitSeconds = minOf(
                    maxDurationSeconds,
                    (maxAudioBytes - VoiceAudioFormat.WAV_HEADER_BYTES) / VoiceAudioFormat.BYTES_PER_SECOND.toDouble()
                ),
                error = catalog.error
            )
        return if (!catalog.available && state.active) {
            fail(UiMessage("voice.serviceClosed"))
        } else {
            result(
                effects =
                if (canWarmCapture()) {
                    listOf(VoiceHardwareEffect("warmCapture"))
                } else {
                    emptyList()
                }
            )
        }
    }

    private fun acceptTranscript(frame: JsonObject): SharedVoiceInputTransition {
        val requestId = frame.voiceString("requestId") ?: return result()
        if (requestId == previewId) return finishPreview(frame.voiceString("text"))
        if (requestId != recordingId || state.phase != "transcribing" || pendingFinal != null) return result()
        val text = frame.voiceString("text")?.trim().orEmpty()
        recordingId = null // 终态帧已结束远程任务，无需再向主机发送取消。
        if (text.isEmpty()) return noSpeech()
        val update = if (originalRevision == draftRevision) appendToDraft(originalDraft, text) else null
        val target = contextId?.takeIf { sendOnRelease && update != null && !state.keyboardVisible }
        val preview = if (target != null) state.releasePreview else ""
        val edit = state.editArmed && update != null
        sendOnRelease = false
        state =
            state.copy(
                phase = "idle",
                // 松手直接发送后仍可继续按住说话。侧滑编辑、回填草稿和图片旁的一次性录音保留文字编辑器。
                voiceMode = target != null && state.voiceMode && !holdingWithImages,
                level = 0f,
                waveformActive = false,
                cancelArmed = false,
                editArmed = false,
                releasePreview = "",
                pendingTranscript = text.takeIf { update == null },
            )
        if (update != null && target == null) draftChanged(update)
        return SharedVoiceInputTransition(
            snapshot = state,
            effects = listOfNotNull(VoiceHardwareEffect("stopTicker"), VoiceHardwareEffect("releaseCapture"),
                if (edit) VoiceHardwareEffect("focusEditor") else null),
            draftUpdate = update,
            submitContext = target,
            submitPreview = preview,
        )
    }

    private fun acceptError(
        requestId: String?,
        message: UiMessage?,
    ): SharedVoiceInputTransition {
        if (requestId == null) return result()
        if (requestId == previewId) return finishPreview(null)
        if (requestId == recordingId) {
            recordingId = null
            return fail(message ?: UiMessage("voice.recognitionFailed"))
        }
        if (requestId == catalogId) {
            // 初始查询与订阅独立完成。查询失败后，订阅的首个完整快照仍然有效。
            catalogId = null
            state = state.copy(error = message ?: UiMessage("voice.serviceUnavailable"))
            return result()
        }
        if (requestId == followId || requestId == preparationId) {
            state = state.copy(error = message ?: UiMessage("voice.serviceUnavailable"), preparing = false)
            if (requestId != preparationId) {
                state = state.copy(ready = false, canPrepare = false)
                catalogId = null
                followId = null
                if (state.active) return fail(message ?: UiMessage("voice.serviceUnavailable"))
            }
            preparationId = null
        }
        return result()
    }

    private fun appendToDraft(
        current: String,
        transcript: String,
    ): String = if (current.isBlank()) transcript else "$current\n$transcript"

    fun insertPending(): SharedVoiceInputTransition {
        val text = state.pendingTranscript ?: return result()
        val update = appendToDraft(draft, text)
        draftChanged(update)
        state = state.copy(voiceMode = false, pendingTranscript = null)
        return result(effects = listOf(VoiceHardwareEffect("releaseCapture")), draftUpdate = update)
    }

    fun dismissAlert(): SharedVoiceInputTransition {
        state = state.copy(alertMessage = null, error = null)
        return result()
    }

    fun dismissFeedback(): SharedVoiceInputTransition {
        state = state.copy(error = null, pendingTranscript = null, alertMessage = null)
        return result()
    }

    fun requestFailed(
        requestId: String,
        message: UiMessage,
    ): SharedVoiceInputTransition = acceptError(requestId, message)

    fun cancel(): SharedVoiceInputTransition {
        val token = recordingId
        val requests =
            if (previewId != null) {
                if (state.phase == "recording") cancelPreview() else emptyList()
            } else if (token != null && state.phase == "transcribing" &&
                state.connected
            ) {
                listOf(request("speech-cancel") { put("targetRequestId", token) })
            } else {
                emptyList()
            }
        recordingId = null
        resetPreview()
        previewId = null
        pendingFinal = null
        sendOnRelease = false
        stopWhenCaptureStarts = false
        captureReady = false
        state = state.copy(phase = "idle", level = 0f, waveformActive = false, cancelArmed = false,
            editArmed = false, liveTranscript = "", releasePreview = "")
        val effects =
            listOfNotNull(
                token?.let { VoiceHardwareEffect("stop", it, true) },
                VoiceHardwareEffect("stopTicker"),
            )
        return result(requests, effects)
    }

    fun resumeCapture(): SharedVoiceInputTransition =
        result(effects = if (canWarmCapture()) listOf(VoiceHardwareEffect("warmCapture")) else emptyList())

    fun suspendCapture(): SharedVoiceInputTransition {
        val cancelled = cancel()
        return cancelled.copy(effects = cancelled.effects + VoiceHardwareEffect("releaseCapture"))
    }

    fun leave(): SharedVoiceInputTransition {
        val cancelled = suspendCapture()
        state = state.copy(voiceMode = false)
        contextId = null
        // 语音可用性属于网关连接，切换输入栏只释放本地录音。断线时由 connectionChanged 清理订阅。
        return cancelled.copy(snapshot = state)
    }

    private fun noSpeech(): SharedVoiceInputTransition {
        val cancelled = cancel()
        state = state.copy(error = null, alertMessage = null, pendingTranscript = null)
        return cancelled.copy(
            snapshot = state,
            effects = cancelled.effects + VoiceHardwareEffect("showToast", message = UiMessage("voice.noSpeech")),
        )
    }

    private fun fail(message: UiMessage): SharedVoiceInputTransition {
        val cancelled = cancel()
        state = state.copy(error = message, alertMessage = message)
        return cancelled.copy(snapshot = state)
    }
}
