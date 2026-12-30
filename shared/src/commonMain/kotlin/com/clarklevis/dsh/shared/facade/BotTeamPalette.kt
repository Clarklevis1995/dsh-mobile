package com.clarklevis.dsh.shared.facade

/** 卡袋、工牌和团队预览使用同一色号。阴影和文字分开取色，暗色皮面上使用浅色字。 */
class BotTeamPalette(index: Int, val dark: Boolean) {
    private val tone = (if (dark) night else day)[index.mod(day.size)]
    val lightRgb = tone.light
    val baseRgb = tone.base
    val deepRgb = tone.deep
    val inkRgb = tone.ink
    val accentRgb = tone.accent
    val cardRgb = if (dark) 0x363342 else 0xFFFFFF
    val cardInkRgb = if (dark) 0xF2EEF6 else 0x292632

    // 工牌织带与卡袋属于同一色系，照片底纹、织带和操作文字分别取色。
    private val badge = (if (dark) nightBadges else dayBadges)[index.mod(dayBadges.size)]
    val photoTopRgb = badge.top
    val photoBottomRgb = badge.bottom
    val strapRgb = badge.strap
    val strapHighlightRgb = badge.highlight
    val badgeAccentRgb = badge.accent
    val badgeChatRgb = badge.chat

    // 日间卡袋与工牌共用底色，袋面从中线起保持纯色。
    val faceTopRgb = tone.top ?: photoTopRgb
    val faceBottomRgb = tone.bottom ?: photoBottomRgb

    private class Badge(val top: Int, val bottom: Int, val strap: Int, val highlight: Int, val accent: Int, val chat: Int)

    private class Tone(val light: Int, val base: Int, val deep: Int, val ink: Int, val accent: Int,
                       val top: Int? = null, val bottom: Int? = null)

    private companion object {
        val dayBadges = listOf(
            Badge(0xF5F1FF, 0xCBC3FB, 0x8B75DA, 0xAF9AEC, 0x5944AA, 0x5944AA),
            Badge(0xFFF3E8, 0xFFD9B5, 0xF59162, 0xFFB47E, 0xC96733, 0x772F13),
            Badge(0xE4F9F3, 0xADE5D8, 0x4BAD99, 0x6BCCB2, 0x24836C, 0x104D45),
        )
        val nightBadges = listOf(
            Badge(0x51456F, 0x372E56, 0x826BCD, 0xAF9AEC, 0xCDB9FF, 0xDACDFF),
            Badge(0x73482F, 0x492C24, 0xDB7450, 0xFFB47E, 0xFFBC89, 0xFFD1AD),
            Badge(0x24574F, 0x153E39, 0x34977F, 0x6BCCB2, 0x76E0CA, 0xA3F4E0),
        )
        val day = listOf(
            Tone(0xD1C9FF, 0x9C87EB, 0x312170, 0x332571, 0x7760B4),
            Tone(0xFFDBBD, 0xFF9E61, 0x782E14, 0x772F13, 0xB54A1A),
            Tone(0xB3E8DB, 0x4AB89E, 0x0D4A3D, 0x104D45, 0x0A7863),
        )
        val night = listOf(
            Tone(0x715DA8, 0x544187, 0x281D49, 0xF4EFFF, 0xCDB9FF, 0x685595, 0x403263),
            Tone(0xA26440, 0x804329, 0x482119, 0xFFF1E4, 0xFFBC89, 0x905231, 0x592F24),
            Tone(0x367F72, 0x1D6054, 0x0B342E, 0xE1FFF7, 0x76E0CA, 0x28695F, 0x153E39),
        )
    }
}
