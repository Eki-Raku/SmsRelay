package com.raku.smsrelay.ui

import android.graphics.Color
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class RelayMotionTest {
    private fun luminance(color: Int): Double {
        val r = ((color shr 16) and 0xFF) / 255.0
        val g = ((color shr 8) and 0xFF) / 255.0
        val b = (color and 0xFF) / 255.0
        fun channel(v: Double): Double = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    private fun contrastRatio(fg: Int, bg: Int): Double {
        val l1 = luminance(fg)
        val l2 = luminance(bg)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    private fun assertContrastAA(label: String, fg: Int, bg: Int) {
        val ratio = contrastRatio(fg, bg)
        assertTrue("$label contrast ratio must be >= 4.5:1 (was $ratio)", ratio >= 4.5)
    }

    @Test
    fun `font scale maps all Fossify font tiers monotonically`() {
        val small = RelayTokens.fontScaleFor(FONT_SIZE_SMALL)
        val medium = RelayTokens.fontScaleFor(FONT_SIZE_MEDIUM)
        val large = RelayTokens.fontScaleFor(FONT_SIZE_LARGE)
        val extraLarge = RelayTokens.fontScaleFor(FONT_SIZE_EXTRA_LARGE)
        assertEquals(1.00f, medium, 0.0001f)
        assertTrue(small < medium && medium < large && large < extraLarge)
    }

    @Test
    fun `tap feedback is faster than dialogs and sheets`() {
        assertTrue(RelayMotion.PRESS_DURATION_MS in 1 until RelayMotion.DIALOG_ENTER_MS)
        assertTrue(RelayMotion.DIALOG_EXIT_MS < RelayMotion.DIALOG_ENTER_MS)
        assertTrue(RelayMotion.SHEET_ENTER_MS in RelayMotion.DIALOG_ENTER_MS..300L)
        assertTrue(RelayMotion.SCALE_PILL_PRESS in 0.95f..1f)
    }

    @Test
    fun `light and dark palettes match cool blue M3 KmsTheme tokens and dimensions`() {
        val light = RelayTokens.paletteFor(isDark = false)
        val dark = RelayTokens.paletteFor(isDark = true)

        assertEquals(0xFF2848EE.toInt(), light.primary)
        assertEquals(Color.WHITE, light.onPrimary)
        assertEquals(0xFFF6F8FF.toInt(), light.surface)
        assertEquals(0xFFEAF0FC.toInt(), light.surfaceContainer)
        assertEquals(0xFFE2E8FF.toInt(), light.surfaceContainerHigh)
        assertEquals(0xFFCFD7E8.toInt(), light.surfaceContainerHighest)
        assertEquals(0xFFDFE4EF.toInt(), light.outlineVariant)

        assertEquals(0xFF8CA6FF.toInt(), dark.primary)
        assertEquals(0xFF091854.toInt(), dark.onPrimary)
        assertEquals(0xFF0E1118.toInt(), dark.surface)
        assertEquals(0xFF171B26.toInt(), dark.surfaceContainerLowest)
        assertEquals(0xFF141822.toInt(), dark.surfaceContainerLow)
        assertEquals(0xFF1D2230.toInt(), dark.surfaceContainer)
        assertEquals(0xFF252B3C.toInt(), dark.surfaceContainerHigh)
        assertEquals(0xFF30384E.toInt(), dark.surfaceContainerHighest)
        assertEquals(0xFF2C3448.toInt(), dark.outlineVariant)

        assertEquals(48f, RelayTokens.MIN_TOUCH_TARGET_DP, 0.01f)
        assertEquals(48f, RelayTokens.BUTTON_LARGE_HEIGHT_DP, 0.01f)
        assertEquals(22f, RelayTokens.RADIUS_GROUP_CARD_DP, 0.01f)
        assertEquals(28f, RelayTokens.RADIUS_ALERT_DP, 0.01f)
        assertEquals(28f, RelayTokens.RADIUS_SHEET_DP, 0.01f)
        assertEquals(16f, RelayTokens.RADIUS_FAB_DP, 0.01f)
        assertEquals(52f, RelayTokens.SWITCH_WIDTH_DP, 0.01f)
        assertEquals(32f, RelayTokens.SWITCH_HEIGHT_DP, 0.01f)
        assertEquals(18f, RelayTokens.CHECKBOX_MD_DP, 0.01f)
        assertEquals(64f, RelayTokens.NAV_BAR_HEIGHT_DP, 0.01f)
    }

    @Test
    fun `light and dark palettes pass WCAG AA contrast on primary text and bubble pairs`() {
        listOf(false, true).forEach { isDark ->
            val mode = if (isDark) "dark" else "light"
            val p = RelayTokens.paletteFor(isDark)
            assertContrastAA("$mode onPrimary/primary", p.onPrimary, p.primary)
            assertContrastAA("$mode onPrimary/alertSolidBlue", p.onPrimary, p.alertSolidBlue)
            assertContrastAA("$mode label/surface", p.label, p.surface)
            assertContrastAA("$mode label/card", p.label, p.groupContainer)
            assertContrastAA("$mode label/surfaceContainer", p.label, p.surfaceContainer)
            assertContrastAA("$mode label/surfaceContainerHigh", p.label, p.surfaceContainerHigh)
            assertContrastAA("$mode onSurfaceVariant/surface", p.onSurfaceVariant, p.surface)
            assertContrastAA("$mode onSurfaceVariant/card", p.onSurfaceVariant, p.groupContainer)
            assertContrastAA("$mode onPrimaryContainer/primaryContainer", p.onPrimaryContainer, p.primaryContainer)
            assertContrastAA(
                "$mode onSecondaryContainer/secondaryContainer",
                p.onSecondaryContainer,
                p.secondaryContainer,
            )
            assertContrastAA("$mode onErrorContainer/errorContainer", p.onErrorContainer, p.errorContainer)
            assertContrastAA("$mode errorPillText/errorPillBackground", p.errorPillText, p.errorPillBackground)
            assertContrastAA("$mode onSentBubble/sentSmsBubble", p.onSentBubble, p.sentSmsBubble)
            assertContrastAA("$mode WHITE/sentSmsBubble", Color.WHITE, p.sentSmsBubble)
            assertContrastAA("$mode onReceivedBubble/receivedBubble", p.onReceivedBubble, p.receivedBubble)
            assertContrastAA("$mode primary/receivedBubble", p.primary, p.receivedBubble)
            assertContrastAA("$mode field hint", p.hintColor, p.surfaceContainerLowest)
            assertContrastAA("$mode success/card", p.success, p.groupContainer)
            assertContrastAA("$mode warning/card", p.warning, p.groupContainer)
            assertContrastAA("$mode destructiveText/card", p.destructiveText, p.groupContainer)
        }
    }
}
