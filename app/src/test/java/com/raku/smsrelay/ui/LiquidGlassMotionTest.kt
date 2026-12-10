package com.raku.smsrelay.ui

import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassMotionTest {
    @Test
    fun `font scale maps all Fossify font tiers monotonically`() {
        val small = LiquidGlassTokens.fontScaleFor(FONT_SIZE_SMALL)
        val medium = LiquidGlassTokens.fontScaleFor(FONT_SIZE_MEDIUM)
        val large = LiquidGlassTokens.fontScaleFor(FONT_SIZE_LARGE)
        val extraLarge = LiquidGlassTokens.fontScaleFor(FONT_SIZE_EXTRA_LARGE)
        assertEquals(1.00f, medium, 0.0001f)
        assertTrue(small < medium && medium < large && large < extraLarge)
    }
    @Test
    fun `smooth spring has zero overshoot and settles at one`() {
        val spring = AppleSpringInterpolator(
            durationSec = LiquidGlassMotion.SPRING_SMOOTH_SEC,
            bounce = LiquidGlassMotion.BOUNCE_SMOOTH,
        )
        assertEquals(0f, spring.getInterpolation(0f), 0.0001f)
        assertEquals(1f, spring.getInterpolation(1f), 0.0001f)
        for (step in 1 until 100) {
            val value = spring.getInterpolation(step / 100f)
            assertTrue("Smooth spring must not overshoot at step $step: $value", value in 0f..1.0001f)
        }
    }

    @Test
    fun `snappy and switch springs overshoot and converge`() {
        val snappy = AppleSpringInterpolator(
            durationSec = LiquidGlassMotion.SPRING_SNAPPY_RELEASE_SEC,
            bounce = LiquidGlassMotion.BOUNCE_SNAPPY_PROMINENT,
        )
        val switchSpring = AppleSpringInterpolator(
            durationSec = LiquidGlassMotion.SPRING_SWITCH_SEC,
            bounce = LiquidGlassMotion.BOUNCE_BOUNCY,
        )
        val snappySamples = (0..100).map { snappy.getInterpolation(it / 100f) }
        val switchSamples = (0..100).map { switchSpring.getInterpolation(it / 100f) }

        assertTrue("Snappy spring should overshoot > 1.0", snappySamples.max() > 1.0f)
        assertTrue("Switch spring should overshoot > 1.02", switchSamples.max() > 1.02f)
        assertEquals(1f, snappySamples.last(), 0.0001f)
        assertEquals(1f, switchSamples.last(), 0.0001f)
    }

    @Test
    fun `light and dark palettes provide distinct semantic values`() {
        val light = LiquidGlassTokens.paletteFor(isDark = false)
        val dark = LiquidGlassTokens.paletteFor(isDark = true)
        assertEquals(0xFF007AFF.toInt(), light.systemBlue)
        assertEquals(0xFF0A84FF.toInt(), dark.systemBlue)
        assertEquals(0xFF1F8237.toInt(), light.sentSmsBubble)
        assertEquals(0xFF21883C.toInt(), dark.sentSmsBubble)
        assertEquals(0xFFE9E9EB.toInt(), light.receivedBubble)
        assertEquals(0xFF262629.toInt(), dark.receivedBubble)
    }
}
