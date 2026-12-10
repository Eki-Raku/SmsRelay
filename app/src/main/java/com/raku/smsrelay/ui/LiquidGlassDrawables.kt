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

object LiquidGlassDrawables {
    private const val RIPPLE_ALPHA_LIGHT = 0x14000000
    private const val RIPPLE_ALPHA_DARK = 0x22FFFFFF
    private const val RIM_STROKE_DP = 0.75f
    private const val FOCUS_STROKE_DP = 1.5f
    private const val PILL_ALPHA_BG = 0x22
    private const val PILL_ALPHA_STROKE = 0x38
    private const val PRESS_DARKEN_ALPHA = 0x24
    private const val SECONDARY_FILL_ALPHA_LIGHT = 0x14
    private const val SECONDARY_FILL_ALPHA_DARK = 0x28
    private const val SECONDARY_PRESS_ALPHA = 0x28
    private const val DESTRUCTIVE_TINT_ALPHA_LIGHT = 0x16
    private const val DESTRUCTIVE_TINT_ALPHA_DARK = 0x24
    private const val DESTRUCTIVE_PRESS_ALPHA = 0x2C
    private const val MINI_TINT_ALPHA = 0x18

    fun glassRegularSurface(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float,
    ): Drawable {
        val radiusPx = context.dpF(cornerRadiusDp)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(palette.secondarySystemGroupedBackground)
            setStroke(
                context.dp(RIM_STROKE_DP).coerceAtLeast(1),
                if (palette.isDark) palette.glassRimMid else palette.separator,
            )
        }
    }

    fun insetGroupCard(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float = LiquidGlassTokens.RADIUS_GROUP_CARD_DP,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(cornerRadiusDp)
        setColor(palette.secondarySystemGroupedBackground)
        if (palette.isDark) {
            setStroke(1, palette.glassRimMid)
        }
    }

    fun insetRowRipple(
        context: Context,
        palette: LiquidGlassPalette,
    ): Drawable {
        val rippleColor = if (palette.isDark) RIPPLE_ALPHA_DARK else RIPPLE_ALPHA_LIGHT
        return RippleDrawable(
            ColorStateList.valueOf(rippleColor),
            null,
            GradientDrawable().apply { setColor(Color.WHITE) },
        )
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

    fun prominentButtonLayers(
        context: Context,
        @ColorInt baseColor: Int,
        cornerRadiusDp: Float,
    ): Drawable = flatCapsule(context, baseColor, cornerRadiusDp)

    fun prominentPressBloom(
        context: Context,
        cornerRadiusDp: Float,
    ): GradientDrawable = flatCapsule(
        context,
        ColorUtils.setAlphaComponent(Color.BLACK, PRESS_DARKEN_ALPHA),
        cornerRadiusDp,
    )

    fun secondaryGlassButton(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float,
    ): Drawable {
        val fill = if (palette.isDark) {
            ColorUtils.setAlphaComponent(Color.WHITE, SECONDARY_FILL_ALPHA_DARK)
        } else {
            ColorUtils.setAlphaComponent(Color.BLACK, SECONDARY_FILL_ALPHA_LIGHT)
        }
        return flatCapsule(context, fill, cornerRadiusDp)
    }

    fun secondaryPressBloom(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float,
    ): GradientDrawable {
        val tint = if (palette.isDark) Color.WHITE else Color.BLACK
        return flatCapsule(
            context,
            ColorUtils.setAlphaComponent(tint, SECONDARY_PRESS_ALPHA),
            cornerRadiusDp,
        )
    }

    fun destructiveTintedButton(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float,
    ): GradientDrawable {
        val alpha = if (palette.isDark) DESTRUCTIVE_TINT_ALPHA_DARK else DESTRUCTIVE_TINT_ALPHA_LIGHT
        return flatCapsule(context, ColorUtils.setAlphaComponent(palette.systemRed, alpha), cornerRadiusDp)
    }

    fun destructivePressBloom(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float,
    ): GradientDrawable = flatCapsule(
        context,
        ColorUtils.setAlphaComponent(palette.systemRed, DESTRUCTIVE_PRESS_ALPHA),
        cornerRadiusDp,
    )

    fun miniTintedButton(
        context: Context,
        palette: LiquidGlassPalette,
        cornerRadiusDp: Float,
    ): GradientDrawable = flatCapsule(
        context,
        ColorUtils.setAlphaComponent(palette.systemBlue, MINI_TINT_ALPHA),
        cornerRadiusDp,
    )

    fun sendCircleWithIcon(
        context: Context,
        @ColorInt circleColor: Int,
        icon: Drawable?,
        sizeDp: Float,
    ): Drawable {
        val bg = flatCapsule(context, circleColor, sizeDp / 2f)
        if (icon == null) return bg
        val iconPx = context.dp(SEND_ICON_SIZE_DP)
        return LayerDrawable(arrayOf(bg, icon)).apply {
            setLayerSize(1, iconPx, iconPx)
            setLayerGravity(1, Gravity.CENTER)
        }
    }

    fun textFieldContainer(
        context: Context,
        palette: LiquidGlassPalette,
        focused: Boolean,
        hasError: Boolean,
    ): GradientDrawable {
        val strokeColor = when {
            hasError -> palette.systemRed
            focused -> palette.systemBlue
            else -> palette.separator
        }
        val strokeWidthDp = if (focused || hasError) FOCUS_STROKE_DP else RIM_STROKE_DP
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dpF(LiquidGlassTokens.RADIUS_INPUT_DP)
            setColor(palette.tertiarySystemGroupedBackground)
            setStroke(context.dp(strokeWidthDp).coerceAtLeast(1), strokeColor)
        }
    }

    fun statusPill(
        context: Context,
        @ColorInt accentColor: Int,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(LiquidGlassTokens.BUTTON_MINI_HEIGHT_DP / 2f)
        setColor(ColorUtils.setAlphaComponent(accentColor, PILL_ALPHA_BG))
        setStroke(1, ColorUtils.setAlphaComponent(accentColor, PILL_ALPHA_STROKE))
    }

    fun composerCapsule(
        context: Context,
        palette: LiquidGlassPalette,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dpF(LiquidGlassTokens.RADIUS_COMPOSER_DP)
        setColor(palette.secondarySystemBackground)
        setStroke(context.dp(RIM_STROKE_DP).coerceAtLeast(1), palette.separator)
    }

    fun messageBubble(
        context: Context,
        @ColorInt fillColor: Int,
        isSent: Boolean,
        roundTopInner: Boolean,
        roundBottomInner: Boolean,
    ): GradientDrawable {
        val outerR = context.dpF(LiquidGlassTokens.RADIUS_BUBBLE_DP)
        val innerR = context.dpF(LiquidGlassTokens.RADIUS_BUBBLE_GROUPED_DP)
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

    private const val SEND_ICON_SIZE_DP = 20f
}
