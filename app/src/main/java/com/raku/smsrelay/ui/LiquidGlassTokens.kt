package com.raku.smsrelay.ui

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL

data class LiquidGlassPalette(
    val isDark: Boolean,
    @param:ColorInt val systemBackground: Int,
    @param:ColorInt val secondarySystemBackground: Int,
    @param:ColorInt val systemGroupedBackground: Int,
    @param:ColorInt val secondarySystemGroupedBackground: Int,
    @param:ColorInt val tertiarySystemGroupedBackground: Int,
    @param:ColorInt val label: Int,
    @param:ColorInt val secondaryLabel: Int,
    @param:ColorInt val tertiaryLabel: Int,
    @param:ColorInt val separator: Int,
    @param:ColorInt val systemFill: Int,
    @param:ColorInt val secondarySystemFill: Int,
    @param:ColorInt val tertiarySystemFill: Int,
    @param:ColorInt val systemBlue: Int,
    @param:ColorInt val systemGreen: Int,
    @param:ColorInt val systemIndigo: Int,
    @param:ColorInt val systemOrange: Int,
    @param:ColorInt val systemRed: Int,
    @param:ColorInt val systemTeal: Int,
    @param:ColorInt val systemGray: Int,
    @param:ColorInt val systemGray2: Int,
    @param:ColorInt val systemGray5: Int,
    @param:ColorInt val receivedBubble: Int,
    @param:ColorInt val sentSmsBubble: Int,
    @param:ColorInt val glassFillTop: Int,
    @param:ColorInt val glassFillBottom: Int,
    @param:ColorInt val glassRimTop: Int,
    @param:ColorInt val glassRimMid: Int,
    @param:ColorInt val glassRimBottom: Int,
    @param:ColorInt val backdropScrim: Int,
)

object LiquidGlassTokens {
    const val SPACE_XXS_DP = 2f
    const val SPACE_XS_DP = 4f
    const val SPACE_SM_DP = 8f
    const val SPACE_MD_DP = 12f
    const val SPACE_LG_DP = 16f
    const val SPACE_XL_DP = 20f
    const val SPACE_2XL_DP = 24f
    const val SPACE_3XL_DP = 32f

    const val RADIUS_GROUP_CARD_DP = 26f
    const val RADIUS_SUB_CARD_DP = 16f
    const val RADIUS_INPUT_DP = 16f
    const val RADIUS_COMPOSER_DP = 22f
    const val RADIUS_BUBBLE_DP = 18f
    const val RADIUS_BUBBLE_GROUPED_DP = 5f
    const val RADIUS_MENU_DP = 26f
    const val RADIUS_ALERT_DP = 34f
    const val RADIUS_SHEET_DP = 38f

    const val MIN_TOUCH_TARGET_DP = 48f
    const val ROW_MIN_HEIGHT_DP = 52f
    const val CONVERSATION_ROW_MIN_HEIGHT_DP = 72f
    const val BUTTON_LARGE_HEIGHT_DP = 50f
    const val BUTTON_REGULAR_HEIGHT_DP = 42f
    const val BUTTON_MINI_HEIGHT_DP = 28f
    const val NAV_BAR_HEIGHT_DP = 52f
    const val NAV_PILL_SIZE_DP = 40f
    const val SEPARATOR_HEIGHT_PX = 1

    const val TEXT_LARGE_TITLE_SP = 34f
    const val TEXT_TITLE_2_SP = 22f
    const val TEXT_TITLE_3_SP = 20f
    const val TEXT_HEADLINE_SP = 17f
    const val TEXT_BODY_SP = 17f
    const val TEXT_CALLOUT_SP = 16f
    const val TEXT_SUBHEADLINE_SP = 15f
    const val TEXT_FOOTNOTE_SP = 13f
    const val TEXT_CAPTION_1_SP = 12f

    const val MAX_COMPACT_CONTENT_WIDTH_DP = 600f
    const val GLASS_BLUR_RADIUS_PX = 20f
    const val WIDE_SCREEN_BREAKPOINT_DP = 600

    private const val FONT_SCALE_SMALL = 0.86f
    private const val FONT_SCALE_MEDIUM = 1.00f
    private const val FONT_SCALE_LARGE = 1.15f
    private const val FONT_SCALE_EXTRA_LARGE = 1.32f

    private val lightPalette = LiquidGlassPalette(
        isDark = false,
        systemBackground = 0xFFFFFFFF.toInt(),
        secondarySystemBackground = 0xFFF2F2F7.toInt(),
        systemGroupedBackground = 0xFFF2F2F7.toInt(),
        secondarySystemGroupedBackground = 0xFFFFFFFF.toInt(),
        tertiarySystemGroupedBackground = 0xFFF2F2F7.toInt(),
        label = 0xFF000000.toInt(),
        secondaryLabel = 0x993C3C43.toInt(),
        tertiaryLabel = 0x4D3C3C43.toInt(),
        separator = 0x4A3C3C43.toInt(),
        systemFill = 0x33787880.toInt(),
        secondarySystemFill = 0x29787880.toInt(),
        tertiarySystemFill = 0x1F767680.toInt(),
        systemBlue = 0xFF007AFF.toInt(),
        systemGreen = 0xFF34C759.toInt(),
        systemIndigo = 0xFF5856D6.toInt(),
        systemOrange = 0xFFFF9500.toInt(),
        systemRed = 0xFFFF3B30.toInt(),
        systemTeal = 0xFF32ADE6.toInt(),
        systemGray = 0xFF8E8E93.toInt(),
        systemGray2 = 0xFFAEAEB2.toInt(),
        systemGray5 = 0xFFE5E5EA.toInt(),
        receivedBubble = 0xFFE9E9EB.toInt(),
        sentSmsBubble = 0xFF1F8237.toInt(),
        glassFillTop = 0xFAFFFFFF.toInt(),
        glassFillBottom = 0xF7F5F5FA.toInt(),
        glassRimTop = 0xD9FFFFFF.toInt(),
        glassRimMid = 0x4DFFFFFF.toInt(),
        glassRimBottom = 0x80FFFFFF.toInt(),
        backdropScrim = 0x33000000.toInt(),
    )

    private val darkPalette = LiquidGlassPalette(
        isDark = true,
        systemBackground = 0xFF000000.toInt(),
        secondarySystemBackground = 0xFF1C1C1E.toInt(),
        systemGroupedBackground = 0xFF000000.toInt(),
        secondarySystemGroupedBackground = 0xFF1C1C1E.toInt(),
        tertiarySystemGroupedBackground = 0xFF2C2C2E.toInt(),
        label = 0xFFFFFFFF.toInt(),
        secondaryLabel = 0x99EBEBF5.toInt(),
        tertiaryLabel = 0x4DEBEBF5.toInt(),
        separator = 0x99545458.toInt(),
        systemFill = 0x5C787880.toInt(),
        secondarySystemFill = 0x52787880.toInt(),
        tertiarySystemFill = 0x3D767680.toInt(),
        systemBlue = 0xFF0A84FF.toInt(),
        systemGreen = 0xFF30D158.toInt(),
        systemIndigo = 0xFF5E5CE6.toInt(),
        systemOrange = 0xFFFF9F0A.toInt(),
        systemRed = 0xFFFF453A.toInt(),
        systemTeal = 0xFF64D2FF.toInt(),
        systemGray = 0xFF8E8E93.toInt(),
        systemGray2 = 0xFF636366.toInt(),
        systemGray5 = 0xFF2C2C2E.toInt(),
        receivedBubble = 0xFF262629.toInt(),
        sentSmsBubble = 0xFF21883C.toInt(),
        glassFillTop = 0xFA262629.toInt(),
        glassFillBottom = 0xF71C1C1E.toInt(),
        glassRimTop = 0x4DFFFFFF.toInt(),
        glassRimMid = 0x1AFFFFFF.toInt(),
        glassRimBottom = 0x2EFFFFFF.toInt(),
        backdropScrim = 0x73000000.toInt(),
    )

    fun palette(context: Context): LiquidGlassPalette {
        val isDark = runCatching {
            ColorUtils.calculateLuminance(context.getProperBackgroundColor()) < 0.4
        }.getOrElse {
            val nightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMode == Configuration.UI_MODE_NIGHT_YES
        }
        return if (isDark) darkPalette else lightPalette
    }

    fun paletteFor(isDark: Boolean): LiquidGlassPalette = if (isDark) darkPalette else lightPalette

    fun fontScale(context: Context): Float = fontScaleFor(context.baseConfig.fontSize)

    fun fontScaleFor(fontSizePref: Int): Float = when (fontSizePref) {
        FONT_SIZE_SMALL -> FONT_SCALE_SMALL
        FONT_SIZE_MEDIUM -> FONT_SCALE_MEDIUM
        FONT_SIZE_LARGE -> FONT_SCALE_LARGE
        FONT_SIZE_EXTRA_LARGE -> FONT_SCALE_EXTRA_LARGE
        else -> FONT_SCALE_MEDIUM
    }
}

fun Context.dp(value: Float): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP,
    value,
    resources.displayMetrics,
).toInt()

fun Context.dpF(value: Float): Float = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP,
    value,
    resources.displayMetrics,
)
