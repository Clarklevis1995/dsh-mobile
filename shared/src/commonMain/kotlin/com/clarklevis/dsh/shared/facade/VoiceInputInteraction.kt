package com.clarklevis.dsh.shared.facade

/** 两端共用的按住说话交互参数；平台只执行手势计时和蒙层动画。 */
object VoiceInputInteraction {
    // 专用语音区域使用相同的短按识别窗口；文字输入区域不安装录音手势。
    const val LONG_PRESS_MILLISECONDS = 80L
    const val IMAGE_LONG_PRESS_MILLISECONDS = 300L
    const val OVERLAY_HEIGHT_FRACTION = 0.4
    const val OVERLAY_FADE_IN_MILLISECONDS = 160

    // 入场上移距离：Android 使用 dp，iOS 使用 pt。
    const val OVERLAY_ENTER_OFFSET = 18
    const val OVERLAY_FADE_OUT_MILLISECONDS = 280
    const val BUBBLE_SEND_MILLISECONDS = 340
    const val BUBBLE_LAYOUT_TIMEOUT_MILLISECONDS = 450L

    fun bubbleProgress(fraction: Double): Double {
        val remaining = 1.0 - fraction.coerceIn(0.0, 1.0)
        return 1.0 - remaining * remaining * remaining
    }

    // 预览居中，终稿左对齐。缩短两份文字重叠的时间，玻璃背景则渐变到气泡落位为止。
    fun bubblePreviewAlpha(fraction: Double): Double = ((0.80 - fraction) / 0.16).coerceIn(0.0, 1.0)
    fun bubbleReveal(fraction: Double): Double = ((fraction - 0.55) / 0.32).coerceIn(0.0, 1.0)

    const val CAPTURE_TAIL_MILLISECONDS = 200L
    const val CAPTURE_WINDOW_MILLISECONDS = 20L

}

/** 每个录音预览持有一个显示时钟。只消费最新文稿，不排队播放过期的识别结果。 */
class VoicePreviewPacer {
    private var nextAt = 0L

    fun advance(shown: Int, total: Int, nowMs: Long): Int {
        if (total <= shown) return total
        if (nowMs < nextAt) return shown
        // 每帧最多一个字素。积压时逐步从 64ms 加速至 32ms，停顿和掉帧不累积可用额度。
        val interval = 64L - (total - shown - 8).coerceIn(0, 32)
        nextAt = nowMs + interval
        return shown + 1
    }
}

/** 普通工作区等待网关回显，个人助理先插入本地行。只匹配本次提交后新增的用户消息。 */
class VoiceSendTarget private constructor(
    val requestId: String,
    private val sessionId: String?,
    private val body: String,
    private val existing: Set<String>,
    val layoutTimeoutMs: Long,
) {
    constructor(requestId: String, previous: SharedBotSnapshot, text: String) : this(
        requestId, previous.selectedChatId, text.trim(),
        previous.messages.filter { it.kind == "user" }.mapTo(mutableSetOf()) { it.id },
        VoiceInputInteraction.BUBBLE_LAYOUT_TIMEOUT_MILLISECONDS,
    )

    constructor(requestId: String, sessionId: String?, text: String, previousUserIds: List<String>) :
        this(requestId, sessionId, text.trim(), previousUserIds.toSet(), 3000L)

    fun matchesUserRow(sessionId: String?, id: String, text: String): Boolean =
        (this.sessionId == null || this.sessionId == sessionId) && id !in existing && text.trim() == body

    fun messageId(snapshot: SharedBotSnapshot): String? {
        if (snapshot.selectedChatId != sessionId) return null
        val local = snapshot.messages.lastOrNull { it.id == requestId }
        if (local != null) return local.id.takeUnless { local.delivery == "unknown" }
        return snapshot.messages.lastOrNull { it.kind == "user" && it.delivery == null &&
            matchesUserRow(snapshot.selectedChatId, it.id, it.text) }?.id
    }
}
