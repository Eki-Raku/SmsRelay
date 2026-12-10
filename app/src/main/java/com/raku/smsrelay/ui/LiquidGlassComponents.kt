package com.raku.smsrelay.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.graphics.drawable.toDrawable

enum class LiquidButtonStyle {
    PROMINENT,
    REGULAR,
    DESTRUCTIVE,
    MINI,
}

/**
 * Capsule button matching iOS 26 .glassProminent / .glass / .mini specs.
 * Extends FrameLayout while exposing Button accessibility semantics and
 * radial glass press bloom + shadow compression on touch.
 */
class LiquidGlassButton @JvmOverloads constructor(
    context: Context,
    private val style: LiquidButtonStyle = LiquidButtonStyle.REGULAR,
    private var palette: LiquidGlassPalette = LiquidGlassTokens.palette(context),
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val visualContainer = FrameLayout(context)
    private val pressOverlay = View(context)
    private val labelView = TextView(context)
    private var currentText: CharSequence = ""

    init {
        isClickable = true
        isFocusable = true
        clipChildren = false
        clipToPadding = false
        minimumHeight = context.dp(LiquidGlassTokens.MIN_TOUCH_TARGET_DP)

        val visualHeightDp = when (style) {
            LiquidButtonStyle.PROMINENT, LiquidButtonStyle.DESTRUCTIVE -> LiquidGlassTokens.BUTTON_LARGE_HEIGHT_DP
            LiquidButtonStyle.REGULAR -> LiquidGlassTokens.BUTTON_REGULAR_HEIGHT_DP
            LiquidButtonStyle.MINI -> LiquidGlassTokens.BUTTON_MINI_HEIGHT_DP
        }
        val cornerDp = visualHeightDp / 2f
        val horizontalPadDp = when (style) {
            LiquidButtonStyle.PROMINENT, LiquidButtonStyle.DESTRUCTIVE -> LiquidGlassTokens.SPACE_XL_DP
            LiquidButtonStyle.REGULAR -> LiquidGlassTokens.SPACE_LG_DP
            LiquidButtonStyle.MINI -> LiquidGlassTokens.SPACE_MD_DP
        }

        visualContainer.layoutParams = LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
        visualContainer.minimumHeight = context.dp(visualHeightDp)

        pressOverlay.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        pressOverlay.alpha = 0f

        labelView.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        val vPadPx = context.dp(LiquidGlassTokens.SPACE_XS_DP)
        labelView.setPadding(
            context.dp(horizontalPadDp),
            vPadPx,
            context.dp(horizontalPadDp),
            vPadPx,
        )
        labelView.gravity = Gravity.CENTER
        labelView.isSingleLine = true
        labelView.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val baseTextSizeSp = when (style) {
            LiquidButtonStyle.PROMINENT, LiquidButtonStyle.DESTRUCTIVE -> LiquidGlassTokens.TEXT_HEADLINE_SP
            LiquidButtonStyle.REGULAR -> LiquidGlassTokens.TEXT_SUBHEADLINE_SP
            LiquidButtonStyle.MINI -> LiquidGlassTokens.TEXT_CAPTION_1_SP
        }
        labelView.setTag(org.fossify.messages.R.id.tag_base_text_size_sp, baseTextSizeSp)
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseTextSizeSp * LiquidGlassTokens.fontScale(context))

        visualContainer.addView(pressOverlay)
        visualContainer.addView(labelView)
        addView(visualContainer)

        applyStyling(cornerDp)
        val pressedScale = LiquidGlassMotion.SCALE_PILL_PRESS
        visualContainer.elevation = 0f

        LiquidGlassMotion.attachInteractivePress(
            view = this,
            pressedScale = pressedScale,
            scaleTarget = visualContainer,
        ) { progress ->
            pressOverlay.alpha = progress
        }
    }

    private fun applyStyling(cornerDp: Float) {
        when (style) {
            LiquidButtonStyle.PROMINENT -> {
                visualContainer.background =
                    LiquidGlassDrawables.flatCapsule(context, palette.systemBlue, cornerDp)
                pressOverlay.background = LiquidGlassDrawables.prominentPressBloom(context, cornerDp)
                labelView.setTextColor(Color.WHITE)
            }
            LiquidButtonStyle.DESTRUCTIVE -> {
                visualContainer.background =
                    LiquidGlassDrawables.destructiveTintedButton(context, palette, cornerDp)
                pressOverlay.background = LiquidGlassDrawables.destructivePressBloom(context, palette, cornerDp)
                labelView.setTextColor(palette.systemRed)
            }
            LiquidButtonStyle.REGULAR -> {
                visualContainer.background =
                    LiquidGlassDrawables.secondaryGlassButton(context, palette, cornerDp)
                pressOverlay.background = LiquidGlassDrawables.secondaryPressBloom(context, palette, cornerDp)
                labelView.setTextColor(palette.systemBlue)
            }
            LiquidButtonStyle.MINI -> {
                visualContainer.background =
                    LiquidGlassDrawables.miniTintedButton(context, palette, cornerDp)
                pressOverlay.background = LiquidGlassDrawables.secondaryPressBloom(context, palette, cornerDp)
                labelView.setTextColor(palette.systemBlue)
            }
        }
    }

    fun setText(resId: Int) {
        setText(context.getString(resId))
    }

    fun setText(text: CharSequence) {
        currentText = text
        labelView.text = text
        contentDescription = text
    }

    fun setWrapWidth() {
        visualContainer.layoutParams = (visualContainer.layoutParams as LayoutParams).apply {
            width = LayoutParams.WRAP_CONTENT
        }
    }

    fun setTextSizeSp(sizeSp: Float) {
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        visualContainer.isEnabled = enabled
        alpha = if (enabled) 1f else DISABLED_BUTTON_ALPHA
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    companion object {
        private const val DISABLED_BUTTON_ALPHA = 0.42f
    }
}

object LiquidGlassUi {
    private const val DIALOG_WIDTH_RATIO = 0.86f
    private const val DIALOG_MAX_WIDTH_DP = 360f
    private const val SHEET_MAX_WIDTH_DP = 540f
    private const val SECTION_TOP_DP = 20f
    private const val SECTION_BOTTOM_DP = 8f
    private const val PILL_PAD_H_DP = 10f
    private const val PILL_PAD_V_DP = 4f
    private const val GRABBER_WIDTH_DP = 36f
    private const val GRABBER_HEIGHT_DP = 5f
    private const val GRABBER_TOP_DP = 8f

    fun createSectionHeader(
        context: Context,
        palette: LiquidGlassPalette,
        textResId: Int,
    ): TextView = TextView(context).apply {
        setText(textResId)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(palette.secondaryLabel)
        setPadding(
            context.dp(LiquidGlassTokens.SPACE_LG_DP),
            context.dp(SECTION_TOP_DP),
            context.dp(LiquidGlassTokens.SPACE_LG_DP),
            context.dp(SECTION_BOTTOM_DP),
        )
    }

    fun createInsetCard(
        context: Context,
        palette: LiquidGlassPalette,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = LiquidGlassDrawables.insetGroupCard(context, palette)
        clipToOutline = true
    }

    fun createInsetDivider(
        context: Context,
        palette: LiquidGlassPalette,
        startInsetDp: Float = LiquidGlassTokens.SPACE_LG_DP,
    ): View = View(context).apply {
        setBackgroundColor(palette.separator)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            LiquidGlassTokens.SEPARATOR_HEIGHT_PX,
        ).apply {
            marginStart = context.dp(startInsetDp)
        }
    }

    fun createStatusPill(
        context: Context,
        text: CharSequence,
        @ColorInt accentColor: Int,
    ): TextView = TextView(context).apply {
        setTag(org.fossify.messages.R.id.tag_base_text_size_sp, LiquidGlassTokens.TEXT_CAPTION_1_SP)
        setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            LiquidGlassTokens.TEXT_CAPTION_1_SP * LiquidGlassTokens.fontScale(context),
        )
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        styleStatusPill(this, text, accentColor)
    }

    fun styleStatusPill(
        pill: TextView,
        text: CharSequence,
        @ColorInt accentColor: Int,
    ) {
        val ctx = pill.context
        pill.text = text
        pill.setTextColor(accentColor)
        pill.background = LiquidGlassDrawables.statusPill(ctx, accentColor)
        pill.setPadding(
            ctx.dp(PILL_PAD_H_DP),
            ctx.dp(PILL_PAD_V_DP),
            ctx.dp(PILL_PAD_H_DP),
            ctx.dp(PILL_PAD_V_DP),
        )
    }

    fun showGlassAlert(
        context: Context,
        palette: LiquidGlassPalette,
        title: CharSequence,
        message: CharSequence,
        actions: List<Pair<CharSequence, () -> Unit>>,
        destructiveIndex: Int = -1,
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = LiquidGlassDrawables.glassRegularSurface(
                context = context,
                palette = palette,
                cornerRadiusDp = LiquidGlassTokens.RADIUS_ALERT_DP,
            )
            val pad = context.dp(LiquidGlassTokens.SPACE_2XL_DP)
            setPadding(pad, pad, pad, context.dp(LiquidGlassTokens.SPACE_LG_DP))
            elevation = context.dpF(LiquidGlassTokens.SPACE_LG_DP)
        }

        container.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_TITLE_3_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.label)
            gravity = Gravity.CENTER_HORIZONTAL
        })
        container.addView(TextView(context).apply {
            text = message
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_SUBHEADLINE_SP)
            setTextColor(palette.secondaryLabel)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, context.dp(LiquidGlassTokens.SPACE_SM_DP), 0, context.dp(LiquidGlassTokens.SPACE_XL_DP))
        })

        fun dismissWithMotion(afterDismiss: () -> Unit) {
            if (LiquidGlassMotion.isReduceMotionEnabled(context)) {
                dialog.dismiss()
                afterDismiss()
                return
            }
            container.animate()
                .scaleX(LiquidGlassMotion.SCALE_DIALOG_EXIT)
                .scaleY(LiquidGlassMotion.SCALE_DIALOG_EXIT)
                .alpha(0f)
                .setDuration(LiquidGlassMotion.DIALOG_EXIT_MS)
                .setInterpolator(LiquidGlassMotion.standardEaseInOut)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        dialog.dismiss()
                        afterDismiss()
                    }
                })
                .start()
        }

        actions.forEachIndexed { index, (label, onClick) ->
            val style = when {
                index == destructiveIndex -> LiquidButtonStyle.DESTRUCTIVE
                index == actions.lastIndex && destructiveIndex == -1 -> LiquidButtonStyle.PROMINENT
                else -> LiquidButtonStyle.REGULAR
            }
            val btn = LiquidGlassButton(context, style, palette).apply {
                setText(label)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (index > 0) topMargin = context.dp(LiquidGlassTokens.SPACE_SM_DP)
                }
                setOnClickListener { dismissWithMotion(onClick) }
            }
            container.addView(btn)
        }

        val scroll = android.widget.ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipChildren = false
            clipToPadding = false
            addView(container)
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setDimAmount(if (palette.isDark) 0.55f else 0.25f)
            val screenW = context.resources.displayMetrics.widthPixels
            val maxW = context.dp(DIALOG_MAX_WIDTH_DP)
            setLayout((screenW * DIALOG_WIDTH_RATIO).toInt().coerceAtMost(maxW), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnShowListener {
            if (!LiquidGlassMotion.isReduceMotionEnabled(context)) {
                container.scaleX = LiquidGlassMotion.SCALE_DIALOG_ENTER
                container.scaleY = LiquidGlassMotion.SCALE_DIALOG_ENTER
                container.alpha = 0f
                container.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(LiquidGlassMotion.settlingDurationMs(LiquidGlassMotion.SPRING_SNAPPY_RELEASE_SEC))
                    .setInterpolator(LiquidGlassMotion.snappyReleaseSpring)
                    .start()
            }
        }
        dialog.show()
        return dialog
    }

    fun showGlassActionSheet(
        context: Context,
        palette: LiquidGlassPalette,
        title: CharSequence,
        actionLabel: CharSequence,
        onAction: () -> Unit,
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val wrapper = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            val hInset = context.dp(LiquidGlassTokens.SPACE_SM_DP)
            setPadding(hInset, context.dp(LiquidGlassTokens.SPACE_SM_DP), hInset, context.dp(LiquidGlassTokens.SPACE_LG_DP))
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = LiquidGlassDrawables.glassRegularSurface(
                context = context,
                palette = palette,
                cornerRadiusDp = LiquidGlassTokens.RADIUS_SHEET_DP,
            )
            setPadding(
                context.dp(LiquidGlassTokens.SPACE_XL_DP),
                context.dp(GRABBER_TOP_DP),
                context.dp(LiquidGlassTokens.SPACE_XL_DP),
                context.dp(LiquidGlassTokens.SPACE_XL_DP),
            )
            elevation = context.dpF(LiquidGlassTokens.SPACE_LG_DP)
        }
        val grabber = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                context.dp(GRABBER_WIDTH_DP),
                context.dp(GRABBER_HEIGHT_DP),
                Gravity.CENTER_HORIZONTAL.toFloat(),
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = context.dp(LiquidGlassTokens.SPACE_MD_DP)
            }
            background = LiquidGlassDrawables.statusPill(context, palette.tertiaryLabel).apply {
                setColor(palette.tertiaryLabel)
                setStroke(0, Color.TRANSPARENT)
            }
        }
        sheet.addView(grabber)
        val scale = LiquidGlassTokens.fontScale(context)
        sheet.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_HEADLINE_SP * scale)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.label)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, context.dp(LiquidGlassTokens.SPACE_LG_DP))
        })
        sheet.addView(LiquidGlassButton(context, LiquidButtonStyle.DESTRUCTIVE, palette).apply {
            setText(actionLabel)
            val vPad = context.dp(LiquidGlassTokens.SPACE_XS_DP)
            setPadding(0, vPad, 0, vPad)
            setOnClickListener {
                dialog.dismiss()
                onAction()
            }
        })
        sheet.addView(LiquidGlassButton(context, LiquidButtonStyle.REGULAR, palette).apply {
            setText(android.R.string.cancel)
            val vPad = context.dp(LiquidGlassTokens.SPACE_XS_DP)
            setPadding(0, vPad, 0, vPad)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = context.dp(LiquidGlassTokens.SPACE_XS_DP)
            }
            setOnClickListener { dialog.dismiss() }
        })
        val scroll = android.widget.ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipChildren = false
            clipToPadding = false
            addView(sheet)
        }
        wrapper.addView(scroll)
        dialog.setContentView(wrapper)
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setGravity(Gravity.BOTTOM)
            setDimAmount(if (palette.isDark) 0.55f else 0.25f)
            val screenW = context.resources.displayMetrics.widthPixels
            setLayout(screenW.coerceAtMost(context.dp(SHEET_MAX_WIDTH_DP)), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnShowListener {
            if (!LiquidGlassMotion.isReduceMotionEnabled(context)) {
                sheet.translationY = context.dpF(SHEET_SLIDE_START_DP)
                sheet.alpha = 0f
                sheet.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(LiquidGlassMotion.settlingDurationMs(LiquidGlassMotion.SPRING_SNAPPY_STD_SEC))
                    .setInterpolator(LiquidGlassMotion.snappySpring)
                    .start()
            }
        }
        dialog.show()
        return dialog
    }

    private const val SHEET_SLIDE_START_DP = 140f
}
