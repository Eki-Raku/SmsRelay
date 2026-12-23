package com.raku.smsrelay.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.TypedValue
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL

/**
 * Cool blue Material 3 color & surface hierarchy aligned with KnowMyShare's `KmsTheme.kt`.
 */
data class RelayPalette(
    val isDark: Boolean,
    @param:ColorInt val surface: Int,
    @param:ColorInt val groupSurface: Int,
    @param:ColorInt val groupContainer: Int,
    @param:ColorInt val label: Int,
    @param:ColorInt val onSurfaceVariant: Int,
    @param:ColorInt val hintColor: Int,
    @param:ColorInt val separator: Int,
    @param:ColorInt val primary: Int,
    @param:ColorInt val alertSolidBlue: Int,
    @param:ColorInt val success: Int,
    @param:ColorInt val warning: Int,
    @param:ColorInt val errorColor: Int,
    @param:ColorInt val destructiveText: Int,
    @param:ColorInt val info: Int,
    @param:ColorInt val neutral: Int,
    @param:ColorInt val errorPillBackground: Int,
    @param:ColorInt val errorPillText: Int,
    @param:ColorInt val receivedBubble: Int,
    @param:ColorInt val sentSmsBubble: Int,
    @param:ColorInt val onPrimary: Int,
    @param:ColorInt val primaryContainer: Int,
    @param:ColorInt val onPrimaryContainer: Int,
    @param:ColorInt val secondaryContainer: Int,
    @param:ColorInt val onSecondaryContainer: Int,
    @param:ColorInt val surfaceContainerLowest: Int,
    @param:ColorInt val surfaceContainerLow: Int,
    @param:ColorInt val surfaceContainer: Int,
    @param:ColorInt val surfaceContainerHigh: Int,
    @param:ColorInt val surfaceContainerHighest: Int,
    @param:ColorInt val outline: Int,
    @param:ColorInt val outlineVariant: Int,
    @param:ColorInt val onError: Int,
    @param:ColorInt val errorContainer: Int,
    @param:ColorInt val onErrorContainer: Int,
    @param:ColorInt val onSentBubble: Int,
    @param:ColorInt val onReceivedBubble: Int,
    @param:ColorInt val disabledContainer: Int,
    @param:ColorInt val disabledContent: Int,
    @param:ColorInt val rippleColor: Int,
)

object RelayTokens {
    // Spacing scale aligned with M3 & KmsDimens (4 / 8 / 12 / 16 / 20 / 24 / 32)
    const val SPACE_XXS_DP = 2f
    const val SPACE_XS_DP = 4f
    const val SPACE_SM_DP = 8f
    const val SPACE_MD_DP = 12f
    const val SPACE_LG_DP = 16f
    const val SPACE_XL_DP = 20f
    const val SPACE_2XL_DP = 24f
    const val SPACE_3XL_DP = 32f

    // Material 3 shape hierarchy (KmsDimens + M3 spec)
    const val RADIUS_BADGE_DP = 6f
    const val RADIUS_SMALL_DP = 8f
    const val RADIUS_GROUP_CARD_DP = 22f
    const val RADIUS_SUB_CARD_DP = 14f
    const val RADIUS_INPUT_PILL_DP = 24f
    const val RADIUS_INPUT_DP = 14f
    const val RADIUS_COMPOSER_DP = 24f
    const val RADIUS_BUBBLE_DP = 20f
    const val RADIUS_BUBBLE_GROUPED_DP = 6f
    const val RADIUS_MENU_DP = 16f
    const val RADIUS_MENU_ROW_DP = 12f
    const val RADIUS_ALERT_DP = 28f
    const val RADIUS_SHEET_DP = 28f
    const val RADIUS_FAB_DP = 16f

    // M3 Dialog layout constants
    const val DIALOG_PAD_H_DP = 24f
    const val DIALOG_PAD_TOP_DP = 24f
    const val DIALOG_PAD_BOTTOM_DP = 20f
    const val DIALOG_BUTTON_GAP_DP = 8f

    // M3 control dimensions & 48dp minimum touch targets
    const val MIN_TOUCH_TARGET_DP = 48f
    const val ROW_MIN_HEIGHT_DP = 56f
    const val BUTTON_LARGE_HEIGHT_DP = 48f
    const val BUTTON_REGULAR_HEIGHT_DP = 40f
    const val BUTTON_SMALL_HEIGHT_DP = 36f
    const val BUTTON_MINI_HEIGHT_DP = 32f
    const val CHECKBOX_MD_DP = 18f
    const val SWITCH_WIDTH_DP = 52f
    const val SWITCH_HEIGHT_DP = 32f
    const val STATE_LAYER_SIZE_DP = 40f
    const val NAV_BAR_HEIGHT_DP = 64f
    const val NAV_PILL_SIZE_DP = 40f
    const val SEPARATOR_HEIGHT_PX = 1

    // M3 / KmsTheme typography scale
    const val TEXT_TITLE_2_SP = 22f
    const val TEXT_TITLE_3_SP = 20f
    const val TEXT_HEADLINE_SP = 18f
    const val TEXT_BODY_SP = 16f
    const val TEXT_CALLOUT_SP = 15f
    const val TEXT_SUBHEADLINE_SP = 14f
    const val TEXT_FOOTNOTE_SP = 12f
    const val TEXT_CAPTION_1_SP = 12f

    const val MAX_COMPACT_CONTENT_WIDTH_DP = 640f
    const val WIDE_SCREEN_BREAKPOINT_DP = 600

    private const val FONT_SCALE_SMALL = 0.86f
    private const val FONT_SCALE_MEDIUM = 1.00f
    private const val FONT_SCALE_LARGE = 1.15f
    private const val FONT_SCALE_EXTRA_LARGE = 1.32f
    private const val DARK_LUMINANCE_THRESHOLD = 0.4
    private const val LIGHT_FOREGROUND_LUMINANCE = 0.45

    private val lightPalette = RelayPalette(
        isDark = false,
        surface = 0xFFF6F8FF.toInt(),
        groupSurface = 0xFFEAF0FC.toInt(),
        groupContainer = 0xFFFFFFFF.toInt(),
        label = 0xFF11141C.toInt(),
        onSurfaceVariant = 0xFF555E70.toInt(),
        hintColor = 0xFF667085.toInt(),
        separator = 0xFFDFE4EF.toInt(),
        primary = 0xFF2848EE.toInt(),
        alertSolidBlue = 0xFF2848EE.toInt(),
        success = 0xFF087657.toInt(),
        warning = 0xFF9A4600.toInt(),
        errorColor = 0xFFBD3918.toInt(),
        destructiveText = 0xFFBD3918.toInt(),
        info = 0xFF006A8E.toInt(),
        neutral = 0xFF667085.toInt(),
        errorPillBackground = 0xFFFDECEB.toInt(),
        errorPillText = 0xFFBD3918.toInt(),
        receivedBubble = 0xFFE2E8FF.toInt(),
        sentSmsBubble = 0xFF2848EE.toInt(),
        onPrimary = Color.WHITE,
        primaryContainer = 0xFFDBE5FF.toInt(),
        onPrimaryContainer = 0xFF11141C.toInt(),
        secondaryContainer = 0xFFCEDFFF.toInt(),
        onSecondaryContainer = 0xFF11205D.toInt(),
        surfaceContainerLowest = Color.WHITE,
        surfaceContainerLow = 0xFFF3F6FE.toInt(),
        surfaceContainer = 0xFFEAF0FC.toInt(),
        surfaceContainerHigh = 0xFFE2E8FF.toInt(),
        surfaceContainerHighest = 0xFFCFD7E8.toInt(),
        outline = 0xFF667085.toInt(),
        outlineVariant = 0xFFDFE4EF.toInt(),
        onError = Color.WHITE,
        errorContainer = 0xFFFDECEB.toInt(),
        onErrorContainer = 0xFFBD3918.toInt(),
        onSentBubble = Color.WHITE,
        onReceivedBubble = 0xFF11141C.toInt(),
        disabledContainer = 0x1F11141C,
        disabledContent = 0x6111141C,
        rippleColor = 0x1A11141C,
    )

    private val darkPalette = RelayPalette(
        isDark = true,
        surface = 0xFF0E1118.toInt(),
        groupSurface = 0xFF0E1118.toInt(),
        groupContainer = 0xFF171B26.toInt(),
        label = 0xFFEEF2FA.toInt(),
        onSurfaceVariant = 0xFFA8B2C6.toInt(),
        hintColor = 0xFF8A95AC.toInt(),
        separator = 0xFF2C3448.toInt(),
        primary = 0xFF8CA6FF.toInt(),
        alertSolidBlue = 0xFF8CA6FF.toInt(),
        success = 0xFF4CE0B3.toInt(),
        warning = 0xFFFFAD66.toInt(),
        errorColor = 0xFFFF8570.toInt(),
        destructiveText = 0xFFFF8570.toInt(),
        info = 0xFF6AD1F5.toInt(),
        neutral = 0xFF8A95AC.toInt(),
        errorPillBackground = 0xFF421A18.toInt(),
        errorPillText = 0xFFFFB4AB.toInt(),
        receivedBubble = 0xFF252B3C.toInt(),
        sentSmsBubble = 0xFF233E9C.toInt(),
        onPrimary = 0xFF091854.toInt(),
        primaryContainer = 0xFF233266.toInt(),
        onPrimaryContainer = 0xFFEEF2FA.toInt(),
        secondaryContainer = 0xFF263873.toInt(),
        onSecondaryContainer = 0xFFDDE6FF.toInt(),
        surfaceContainerLowest = 0xFF171B26.toInt(),
        surfaceContainerLow = 0xFF141822.toInt(),
        surfaceContainer = 0xFF1D2230.toInt(),
        surfaceContainerHigh = 0xFF252B3C.toInt(),
        surfaceContainerHighest = 0xFF30384E.toInt(),
        outline = 0xFF8A95AC.toInt(),
        outlineVariant = 0xFF2C3448.toInt(),
        onError = 0xFF4D0E04.toInt(),
        errorContainer = 0xFF421A18.toInt(),
        onErrorContainer = 0xFFFFB4AB.toInt(),
        onSentBubble = Color.WHITE,
        onReceivedBubble = 0xFFEEF2FA.toInt(),
        disabledContainer = 0x1FEEF2FA,
        disabledContent = 0x61EEF2FA,
        rippleColor = 0x24EEF2FA,
    )

    fun palette(context: Context): RelayPalette {
        val isDark = runCatching {
            ColorUtils.calculateLuminance(context.getProperBackgroundColor()) < DARK_LUMINANCE_THRESHOLD
        }.getOrElse {
            val nightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMode == Configuration.UI_MODE_NIGHT_YES
        }
        return if (isDark) darkPalette else lightPalette
    }

    fun paletteFor(isDark: Boolean): RelayPalette = if (isDark) darkPalette else lightPalette

    @ColorInt
    fun onColorFor(
        @ColorInt backgroundColor: Int,
        palette: RelayPalette,
    ): Int {
        if (backgroundColor == palette.primary || backgroundColor == palette.alertSolidBlue) {
            return palette.onPrimary
        }
        if (backgroundColor == palette.errorColor || backgroundColor == palette.destructiveText) {
            return palette.onError
        }
        if (backgroundColor == palette.sentSmsBubble) {
            return palette.onSentBubble
        }
        val lum = ColorUtils.calculateLuminance(backgroundColor)
        return if (lum > LIGHT_FOREGROUND_LUMINANCE) {
            if (palette.isDark) palette.onPrimary else palette.label
        } else {
            Color.WHITE
        }
    }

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
