package com.clarklevis.dsh.shared.facade

import kotlin.math.roundToInt

/** 基于完整成员名册分配色号，让同一成员在私聊和群聊中使用相同底色。 */
class BotBubblePalette(chats: List<BotChat>, private val mainBotId: String?) {
    private val memberIndices = chats
        .filter { !it.room && it.id != mainBotId }
        .map { it.id }
        .distinct()
        .sorted()
        .mapIndexed { index, id -> id to (index % MEMBER_COLORS.size) }
        .toMap()

    fun rgb(botId: String?, dark: Boolean = false): Int {
        if (botId != null && botId == mainBotId) return if (dark) 0x352D3D else 0xF3EFF6
        val index = memberIndices[botId] ?: return if (dark) 0x302E35 else 0xF0EFED
        return (if (dark) NIGHT_MEMBER_COLORS else MEMBER_COLORS)[index]
    }

    private companion object {
        val MEMBER_COLORS = listOf(
            0xE7EFE7, // 灰鼠尾草绿
            0xF3E7EA, // 灰玫瑰粉
            0xF3ECDF, // 灰沙米色
            0xE4ECEF, // 雾蓝灰
            0xF2E7E1, // 灰陶杏
        )
        val NIGHT_MEMBER_COLORS = listOf(0x2C3D34, 0x402F3A, 0x40382E, 0x2A3A43, 0x42322F)
    }
}

/** 审批操作沿用气泡色相，主按钮比次按钮更深。 */
class BotApprovalColors(bubbleRgb: Int, dark: Boolean) {
    val rejectFillRgb: Int = if (dark) shade(bubbleRgb, 0.78, 0.86) else shade(bubbleRgb, 0.90, 1.35)
    val confirmFillRgb: Int = if (dark) shade(bubbleRgb, 0.53, 1.13) else shade(bubbleRgb, 0.43, 3.75)
    val rejectTextRgb: Int = if (dark) 0xF2EEF6 else 0x252332
    val confirmTextRgb: Int = 0xFFFFFF
    val confirmOutlineRgb: Int? = if (dark) shade(bubbleRgb, 1.58, 1.65) else null

    private fun shade(rgb: Int, depth: Double, chroma: Double): Int {
        val red = (rgb shr 16) and 255
        val green = (rgb shr 8) and 255
        val blue = rgb and 255
        val midpoint = (minOf(red, green, blue) + maxOf(red, green, blue)) / 2.0
        // 等比例调整各通道与明度中心的距离，保留色相。
        fun channel(value: Int) = (midpoint * depth + (value - midpoint) * chroma).roundToInt().coerceIn(0, 255)
        return (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
    }
}
