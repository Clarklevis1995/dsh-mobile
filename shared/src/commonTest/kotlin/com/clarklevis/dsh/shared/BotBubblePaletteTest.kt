package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.BotBubblePalette
import com.clarklevis.dsh.shared.facade.BotApprovalColors
import com.clarklevis.dsh.shared.facade.BotChat
import com.clarklevis.dsh.shared.facade.BotTeamPalette
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BotBubblePaletteTest {
    @Test
    fun approvalButtonsUseDeeperShadesOfEachBubbleWithReadableText() {
        val bots = listOf(BotChat("chief", "Chief")) + (0..4).map { BotChat("bot-$it", "Agent $it") }
        val palette = BotBubblePalette(bots, "chief")
        for (dark in listOf(false, true)) {
            val colors = (bots.map { it.id } + listOf(null)).map { id ->
                val bubble = palette.rgb(id, dark)
                val buttons = BotApprovalColors(bubble, dark)
                assertTrue(luminance(buttons.confirmFillRgb) < luminance(buttons.rejectFillRgb))
                assertTrue(luminance(buttons.rejectFillRgb) < luminance(bubble))
                assertTrue(contrast(buttons.confirmFillRgb, buttons.confirmTextRgb) >= 4.5)
                assertTrue(contrast(buttons.rejectFillRgb, buttons.rejectTextRgb) >= 4.5)
                assertEquals(dark, buttons.confirmOutlineRgb != null)
                buttons.confirmFillRgb
            }
            assertEquals(colors.size, colors.distinct().size)
        }
    }

    @Test
    fun dayPocketUsesMatchingBadgeTintsAndEngravedLettering() {
        val inks = listOf(0x332571, 0x772F13, 0x104D45)
        inks.forEachIndexed { index, ink ->
            val tone = BotTeamPalette(index, false)
            assertEquals(ink, tone.inkRgb)
            assertEquals(tone.photoTopRgb, tone.faceTopRgb)
            assertEquals(tone.photoBottomRgb, tone.faceBottomRgb)
        }
    }

    @Test
    fun teamLabelsStayLegibleAcrossBothEndsOfEachPocketGradient() {
        for (dark in listOf(false, true)) {
            val tones = (0..2).map { BotTeamPalette(it, dark) }
            assertEquals(3, tones.map { it.baseRgb }.distinct().size)
            assertEquals(3, tones.map { it.strapRgb }.distinct().size)
            for (tone in tones) {
                assertTrue(contrast(tone.badgeChatRgb, tone.cardRgb) >= 4.5)
                assertTrue(contrast(tone.inkRgb, tone.faceTopRgb) >= 4.5)
                assertTrue(contrast(tone.inkRgb, tone.faceBottomRgb) >= 4.5)
                assertTrue(contrast(tone.cardInkRgb, tone.cardRgb) >= 4.5)
                if (dark) assertTrue(contrast(tone.accentRgb, 0x292733) >= 4.5)
            }
        }
    }

    private fun contrast(first: Int, second: Int): Double {
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun luminance(rgb: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((rgb shr shift) and 255) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    @Test
    fun darkModeUsesTheFigmaPaletteInTheSameMemberOrder() {
        val members = (0..4).map { BotChat("bot-$it", "Agent $it") }
        val palette = BotBubblePalette(members.reversed() + BotChat("chief", "Chief"), "chief")

        assertEquals(0x352D3D, palette.rgb("chief", dark = true))
        assertEquals(listOf(0x2C3D34, 0x402F3A, 0x40382E, 0x2A3A43, 0x42322F),
            members.map { palette.rgb(it.id, dark = true) })
        assertEquals(0xF3EFF6, palette.rgb("chief"))
    }

    @Test
    fun botColorsFollowStableIdsAndExcludeRooms() {
        val roster = listOf(BotChat("writer", "助手"), BotChat("chief", "Chief"), BotChat("research", "助手"))
        val original = BotBubblePalette(roster, "chief")
        val reordered = BotBubblePalette(listOf(BotChat("a-room", "群聊", room = true)) + roster.reversed(), "chief")

        assertEquals(3, roster.map { original.rgb(it.id) }.toSet().size)
        for (bot in roster) {
            assertEquals(original.rgb(bot.id), reordered.rgb(bot.id))
        }
        assertEquals(original.rgb(null), reordered.rgb("a-room"))
    }

    @Test
    fun mainBotColorMovesWithTheRole() {
        val roster = listOf(BotChat("chief", "Chief"), BotChat("research", "研究员"))
        val previous = BotBubblePalette(roster, "chief")
        val changed = BotBubblePalette(roster, "research")

        assertEquals(previous.rgb("chief"), changed.rgb("research"))
        assertNotEquals(changed.rgb("chief"), changed.rgb("research"))
    }
}
