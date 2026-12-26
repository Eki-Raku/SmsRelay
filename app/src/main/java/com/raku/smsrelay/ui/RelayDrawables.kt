package com.raku.smsrelay.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils

/**
 * Pure Material 3 tonal surfaces, crisp outline strokes, and native RippleDrawable state layers.
 */
object RelayDrawables {
    internal const val STROKE_HAIRLINE_DP = 1f
    private const val PILL_ALPHA_LIGHT = 0x10
    private const val PILL_ALPHA_DARK = 0x29

    fun dialogSurface(
        context: Context,
        palette: RelayPalette,
        cornerRadiusDp: Float,
    ): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(cornerRadiusDp)
        setColor(palette.surfaceContainerHigh)
    }

    fun toolbarSurface(palette: RelayPalette): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(palette.surfaceContainerLow)
    }

    fun insetGroupCard(
        context: Context,
        palette: RelayPalette,
        cornerRadiusDp: Float = RelayTokens.RADIUS_GROUP_CARD_DP,
    ): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(cornerRadiusDp)
        setColor(palette.surfaceContainerLowest)
        setStroke(context.dp(STROKE_HAIRLINE_DP).coerceAtLeast(1), palette.outlineVariant)
    }

    fun insetRowRipple(palette: RelayPalette): Drawable = RippleDrawable(
        ColorStateList.valueOf(palette.rippleColor),
        null,
        GradientDrawable().apply { setColor(Color.WHITE) },
    )

    fun rippleSurface(
        context: Context,
        @ColorInt fillColor: Int,
        @ColorInt rippleColor: Int,
        cornerRadiusDp: Float,
        @ColorInt strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Float = 0f,
    ): RippleDrawable {
        val content = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(cornerRadiusDp)
            setColor(fillColor)
            if (strokeWidthDp > 0f && strokeColor != Color.TRANSPARENT) {
                setStroke(context.dp(strokeWidthDp).coerceAtLeast(1), strokeColor)
            }
        }
        val mask = flatCapsule(context, Color.WHITE, cornerRadiusDp)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    fun flatCapsule(
        context: Context,
        @ColorInt fillColor: Int,
        cornerRadiusDp: Float,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(cornerRadiusDp)
        setColor(fillColor)
    }

    fun statusPill(
        context: Context,
        @ColorInt accentColor: Int,
    ): GradientDrawable {
        val palette = RelayTokens.palette(context)
        val alpha = if (palette.isDark) PILL_ALPHA_DARK else PILL_ALPHA_LIGHT
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(RelayTokens.RADIUS_BADGE_DP)
            setColor(ColorUtils.setAlphaComponent(accentColor, alpha))
        }
    }

    fun errorPill(
        context: Context,
        palette: RelayPalette,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(RelayTokens.RADIUS_SMALL_DP)
        setColor(palette.errorContainer)
    }

    fun composerCapsule(
        context: Context,
        palette: RelayPalette,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(RelayTokens.RADIUS_COMPOSER_DP)
        setColor(palette.surfaceContainerHigh)
    }

    fun messageBubble(
        context: Context,
        @ColorInt fillColor: Int,
        isSent: Boolean,
        roundTopInner: Boolean,
        roundBottomInner: Boolean,
    ): GradientDrawable {
        val outerR = context.dpF(RelayTokens.RADIUS_BUBBLE_DP)
        val innerR = context.dpF(RelayTokens.RADIUS_BUBBLE_GROUPED_DP)
        val topLeft = if (!isSent && !roundTopInner) innerR else outerR
        val topRight = if (isSent && !roundTopInner) innerR else outerR
        val bottomRight = if (isSent && !roundBottomInner) innerR else outerR
        val bottomLeft = if (!isSent && !roundBottomInner) innerR else outerR
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadii = floatArrayOf(
                topLeft, topLeft,
                topRight, topRight,
                bottomRight, bottomRight,
                bottomLeft, bottomLeft,
            )
        }
    }
}

internal object RelayControlDrawables {
    private const val FOCUS_STROKE_DP = 2f
    private const val SEND_ICON_SIZE_DP = 20f
    private const val RIPPLE_ALPHA_ON_CONTAINER = 0x1F
    private const val RIPPLE_ALPHA_ON_SOLID = 0x26

    fun iconButtonRipple(
        context: Context,
        palette: RelayPalette,
        sizeDp: Float = RelayTokens.NAV_PILL_SIZE_DP,
    ): Drawable = RippleDrawable(
        ColorStateList.valueOf(palette.rippleColor),
        null,
        RelayDrawables.flatCapsule(context, Color.WHITE, sizeDp / 2f),
    ).apply {
        val inset = context.dp((RelayTokens.MIN_TOUCH_TARGET_DP - sizeDp).coerceAtLeast(0f) / 2f)
        val maskIdx = findIndexByLayerId(android.R.id.mask)
        if (inset > 0 && maskIdx >= 0) {
            setLayerInset(maskIdx, inset, inset, inset, inset)
        }
    }

    fun prominentButtonSurface(
        context: Context,
        @ColorInt baseColor: Int,
        cornerRadiusDp: Float,
    ): Drawable {
        val palette = RelayTokens.palette(context)
        val onColor = RelayTokens.onColorFor(baseColor, palette)
        return RelayDrawables.rippleSurface(
            context = context,
            fillColor = baseColor,
            rippleColor = ColorUtils.setAlphaComponent(onColor, RIPPLE_ALPHA_ON_SOLID),
            cornerRadiusDp = cornerRadiusDp,
        )
    }

    fun tonalButton(
        context: Context,
        palette: RelayPalette,
        cornerRadiusDp: Float,
    ): Drawable = RelayDrawables.rippleSurface(
        context = context,
        fillColor = palette.secondaryContainer,
        rippleColor = ColorUtils.setAlphaComponent(palette.onSecondaryContainer, RIPPLE_ALPHA_ON_CONTAINER),
        cornerRadiusDp = cornerRadiusDp,
    )

    fun destructiveTintedButton(
        context: Context,
        palette: RelayPalette,
        cornerRadiusDp: Float,
    ): Drawable = RelayDrawables.rippleSurface(
        context = context,
        fillColor = palette.errorContainer,
        rippleColor = ColorUtils.setAlphaComponent(palette.onErrorContainer, RIPPLE_ALPHA_ON_CONTAINER),
        cornerRadiusDp = cornerRadiusDp,
    )

    fun miniTintedButton(
        context: Context,
        palette: RelayPalette,
        cornerRadiusDp: Float,
    ): Drawable = RelayDrawables.rippleSurface(
        context = context,
        fillColor = palette.primaryContainer,
        rippleColor = ColorUtils.setAlphaComponent(palette.onPrimaryContainer, RIPPLE_ALPHA_ON_CONTAINER),
        cornerRadiusDp = cornerRadiusDp,
    )

    fun menuSurface(
        context: Context,
        palette: RelayPalette,
    ): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(RelayTokens.RADIUS_MENU_DP)
        setColor(palette.surfaceContainerHigh)
        setStroke(context.dp(RelayDrawables.STROKE_HAIRLINE_DP).coerceAtLeast(1), palette.outlineVariant)
    }

    fun menuItemRipple(
        context: Context,
        palette: RelayPalette,
    ): Drawable = RippleDrawable(
        ColorStateList.valueOf(palette.rippleColor),
        null,
        RelayDrawables.flatCapsule(context, Color.WHITE, RelayTokens.RADIUS_MENU_ROW_DP),
    )

    fun sendCircleWithIcon(
        context: Context,
        @ColorInt circleColor: Int,
        icon: Drawable?,
        sizeDp: Float,
    ): Drawable {
        val bg = prominentButtonSurface(context, circleColor, sizeDp / 2f)
        if (icon == null) return bg
        val iconPx = context.dp(SEND_ICON_SIZE_DP)
        return LayerDrawable(arrayOf(bg, icon)).apply {
            setLayerSize(1, iconPx, iconPx)
            setLayerGravity(1, Gravity.CENTER)
        }
    }

    fun textFieldContainer(
        context: Context,
        palette: RelayPalette,
        focused: Boolean,
        hasError: Boolean,
        pillCorners: Boolean = false,
    ): GradientDrawable {
        val strokeColor = when {
            hasError -> palette.errorColor
            focused -> palette.primary
            else -> palette.outline
        }
        val strokeWidthDp = if (focused || hasError) FOCUS_STROKE_DP else RelayDrawables.STROKE_HAIRLINE_DP
        val radiusDp = if (pillCorners) RelayTokens.RADIUS_INPUT_PILL_DP else RelayTokens.RADIUS_INPUT_DP
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(radiusDp)
            setColor(palette.surfaceContainerLowest)
            setStroke(context.dp(strokeWidthDp).coerceAtLeast(1), strokeColor)
        }
    }
}
