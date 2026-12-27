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
