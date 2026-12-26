package com.raku.smsrelay.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.InputType
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import org.fossify.messages.R

enum class RelayButtonStyle {
    PROMINENT,
    REGULAR,
    SMALL,
    DESTRUCTIVE,
    MINI,
}

/**
 * Menu entry model for `RelayDialogs.showM3Menu`.
 */
data class M3MenuItem(
    val label: CharSequence,
    val icon: Drawable? = null,
    val isDestructive: Boolean = false,
    val isChecked: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Material 3 pill button with 48dp accessible touch target and native RippleDrawable feedback.
 * Uses cool blue M3 tonal fills (`primary`, `secondaryContainer`, `errorContainer`,
 * `primaryContainer`) with high-contrast `on*` labels.
 */
class RelayButton @JvmOverloads constructor(
    context: Context,
    private val style: RelayButtonStyle = RelayButtonStyle.REGULAR,
    private var palette: RelayPalette = RelayTokens.palette(context),
    private val useAlertBlue: Boolean = false,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val visualContainer = FrameLayout(context)
    private val labelView = TextView(context)
    private val cornerDp: Float
    private var currentText: CharSequence = ""

    init {
        isClickable = true
        isFocusable = true
        clipChildren = false
        clipToPadding = false
        minimumHeight = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)

        val visualHeightDp = when (style) {
            RelayButtonStyle.PROMINENT, RelayButtonStyle.DESTRUCTIVE -> RelayTokens.BUTTON_LARGE_HEIGHT_DP
            RelayButtonStyle.REGULAR -> RelayTokens.BUTTON_REGULAR_HEIGHT_DP
            RelayButtonStyle.SMALL -> RelayTokens.BUTTON_SMALL_HEIGHT_DP
            RelayButtonStyle.MINI -> RelayTokens.BUTTON_MINI_HEIGHT_DP
        }
        cornerDp = visualHeightDp / 2f
        val horizontalPadDp = when (style) {
            RelayButtonStyle.PROMINENT, RelayButtonStyle.DESTRUCTIVE -> RelayTokens.SPACE_2XL_DP
            RelayButtonStyle.REGULAR -> RelayTokens.SPACE_XL_DP
            RelayButtonStyle.SMALL -> RelayTokens.SPACE_LG_DP
            RelayButtonStyle.MINI -> RelayTokens.SPACE_MD_DP
        }

        visualContainer.layoutParams = LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
        visualContainer.minimumHeight = context.dp(visualHeightDp)
        visualContainer.isDuplicateParentStateEnabled = true
        visualContainer.clipToOutline = true
        visualContainer.elevation = 0f

        labelView.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        val vPadPx = context.dp(RelayTokens.SPACE_XS_DP)
        labelView.setPadding(
            context.dp(horizontalPadDp),
            vPadPx,
            context.dp(horizontalPadDp),
            vPadPx,
        )
        labelView.gravity = Gravity.CENTER
        labelView.maxLines = 2
        labelView.ellipsize = TextUtils.TruncateAt.END
        labelView.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val baseTextSizeSp = when (style) {
            RelayButtonStyle.PROMINENT, RelayButtonStyle.DESTRUCTIVE -> RelayTokens.TEXT_CALLOUT_SP
            RelayButtonStyle.REGULAR -> RelayTokens.TEXT_SUBHEADLINE_SP
            RelayButtonStyle.SMALL -> RelayTokens.TEXT_SUBHEADLINE_SP
            RelayButtonStyle.MINI -> RelayTokens.TEXT_CAPTION_1_SP
        }
        labelView.setTag(R.id.tag_base_text_size_sp, baseTextSizeSp)
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseTextSizeSp * RelayTokens.fontScale(context))

        visualContainer.addView(labelView)
        addView(visualContainer)

        applyStyling(enabled = isEnabled)
        RelayMotion.attachInteractivePress(
            view = this,
            pressedScale = RelayMotion.SCALE_PILL_PRESS,
            scaleTarget = visualContainer,
        )
    }

    override fun drawableHotspotChanged(x: Float, y: Float) {
        super.drawableHotspotChanged(x, y)
        visualContainer.drawableHotspotChanged(x - visualContainer.left, y - visualContainer.top)
    }

    private fun applyStyling(enabled: Boolean) {
        if (!enabled) {
            visualContainer.background = RelayDrawables.flatCapsule(
                context,
                palette.disabledContainer,
                cornerDp,
            )
            labelView.setTextColor(palette.disabledContent)
            return
        }
        when (style) {
            RelayButtonStyle.PROMINENT -> {
                val fillColor = if (useAlertBlue) palette.alertSolidBlue else palette.primary
                visualContainer.background =
                    RelayControlDrawables.prominentButtonSurface(context, fillColor, cornerDp)
                labelView.setTextColor(RelayTokens.onColorFor(fillColor, palette))
            }
            RelayButtonStyle.DESTRUCTIVE -> {
                visualContainer.background =
                    RelayControlDrawables.destructiveTintedButton(context, palette, cornerDp)
                labelView.setTextColor(palette.onErrorContainer)
            }
            RelayButtonStyle.REGULAR, RelayButtonStyle.SMALL -> {
                visualContainer.background =
                    RelayControlDrawables.tonalButton(context, palette, cornerDp)
                labelView.setTextColor(palette.onSecondaryContainer)
            }
            RelayButtonStyle.MINI -> {
                visualContainer.background =
                    RelayControlDrawables.miniTintedButton(context, palette, cornerDp)
                labelView.setTextColor(palette.onPrimaryContainer)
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
        applyStyling(enabled)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
}

class RelayFieldHolder(
    val editText: EditText,
    val inputRow: LinearLayout,
    val errorPill: TextView,
    val block: LinearLayout,
    val caption: TextView,
) {
    fun showError(palette: RelayPalette, message: String) {
        errorPill.text = message
        RelayMotion.crossfadeErrorPill(errorPill, true)
        inputRow.background = RelayControlDrawables.textFieldContainer(
            inputRow.context,
            palette,
            focused = true,
            hasError = true,
            pillCorners = false,
        )
        editText.requestFocus()
        RelayMotion.shakeError(inputRow)
    }

    fun clearError(palette: RelayPalette) {
        RelayMotion.crossfadeErrorPill(errorPill, false)
        inputRow.background = RelayControlDrawables.textFieldContainer(
            inputRow.context,
            palette,
            focused = editText.hasFocus(),
            hasError = false,
            pillCorners = false,
        )
    }
}

class RelayTopBarHolder(
    val barView: View,
    val backButton: ImageButton,
    val inlineTitle: TextView,
    val trailingSlot: FrameLayout,
    val bottomHairline: View,
)

class RelayDialogController(
    val dialog: Dialog,
    val container: LinearLayout,
    val positiveButton: RelayButton?,
    val negativeButton: RelayButton?,
    val dismissAction: (afterDismiss: (() -> Unit)?) -> Unit,
) {
    fun dismiss(afterDismiss: (() -> Unit)? = null) = dismissAction(afterDismiss)
}

object RelayUi {
    private const val SECTION_TOP_DP = 20f
    private const val SECTION_BOTTOM_DP = 8f
    private const val PILL_PAD_H_DP = 10f
    private const val PILL_PAD_V_DP = 3f
    private const val ERROR_PILL_PAD_H_DP = 12f
    private const val ERROR_PILL_PAD_V_DP = 5f
    private const val INPUT_LABEL_GAP_DP = 6f
    private const val INPUT_PAD_H_DP = 16f
    private const val BACK_ICON_PADDING_DP = 12f
    private const val SWITCH_ROW_PAD_END_DP = 12f
    private const val TOP_BAR_PAD_H_DP = 8f

    fun createSectionHeader(
        context: Context,
        palette: RelayPalette,
        textResId: Int,
    ): TextView = TextView(context).apply {
        setText(textResId)
        setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_SUBHEADLINE_SP)
        setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            RelayTokens.TEXT_SUBHEADLINE_SP * RelayTokens.fontScale(context),
        )
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(palette.onSurfaceVariant)
        setPadding(
            context.dp(RelayTokens.SPACE_LG_DP),
            context.dp(SECTION_TOP_DP),
            context.dp(RelayTokens.SPACE_LG_DP),
            context.dp(SECTION_BOTTOM_DP),
        )
    }

    fun createInsetCard(
        context: Context,
        palette: RelayPalette,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = RelayDrawables.insetGroupCard(context, palette)
        clipToOutline = true
        elevation = 0f
    }

    fun createInsetDivider(
        context: Context,
        palette: RelayPalette,
        startInsetDp: Float = RelayTokens.SPACE_LG_DP,
    ): View = View(context).apply {
        setBackgroundColor(palette.outlineVariant)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            RelayTokens.SEPARATOR_HEIGHT_PX,
        ).apply {
            marginStart = context.dp(startInsetDp)
        }
    }

    /**
     * Standard Material 3 Top App Bar (64dp height, opaque tonal surface,
     * 48dp circular ripple back button, crisp bottom outline hairline).
     */
    fun createTopBar(
        context: Context,
        palette: RelayPalette,
        titleResId: Int,
        onBackClick: () -> Unit,
        trailingView: View? = null,
    ): RelayTopBarHolder {
        val bar = FrameLayout(context).apply {
            background = RelayDrawables.toolbarSurface(palette)
            elevation = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
        }
        val bottomHairline = View(context).apply {
            setBackgroundColor(palette.outlineVariant)
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                RelayTokens.SEPARATOR_HEIGHT_PX,
                Gravity.BOTTOM,
            )
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(RelayTokens.NAV_BAR_HEIGHT_DP)
            val hPad = context.dp(TOP_BAR_PAD_H_DP)
            setPadding(hPad, 0, hPad, 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val backButton = ImageButton(context).apply {
            val size = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = RelayControlDrawables.iconButtonRipple(context, palette)
            val pad = context.dp(BACK_ICON_PADDING_DP)
            setPadding(pad, pad, pad, pad)
            setImageResource(org.fossify.commons.R.drawable.ic_arrow_left_vector)
            setColorFilter(palette.label)
            contentDescription = context.getString(org.fossify.commons.R.string.back)
            setOnClickListener { onBackClick() }
        }
        val inlineTitle = TextView(context).apply {
            setText(titleResId)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_TITLE_2_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.label)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply {
                val gap = context.dp(RelayTokens.SPACE_SM_DP)
                marginStart = gap
                marginEnd = gap
            }
        }
        val trailingSlot = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            trailingView?.let { addView(it) }
        }
        row.addView(backButton)
        row.addView(inlineTitle)
        row.addView(trailingSlot)
        bar.addView(row)
        bar.addView(bottomHairline)
        return RelayTopBarHolder(bar, backButton, inlineTitle, trailingSlot, bottomHairline)
    }

    fun addSwitchRow(
        context: Context,
        parent: LinearLayout,
        palette: RelayPalette,
        labelResId: Int,
        initialValue: Boolean,
        onChanged: (Boolean) -> Unit,
    ): RelaySwitchView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(RelayTokens.ROW_MIN_HEIGHT_DP)
            background = RelayDrawables.insetRowRipple(palette)
            val hPad = context.dp(RelayTokens.SPACE_LG_DP)
            setPadding(
                hPad,
                context.dp(RelayTokens.SPACE_XS_DP),
                context.dp(SWITCH_ROW_PAD_END_DP),
                context.dp(RelayTokens.SPACE_XS_DP),
            )
        }
        val title = TextView(context).apply {
            setText(labelResId)
            setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_BODY_SP)
            val textSp = RelayTokens.TEXT_BODY_SP * RelayTokens.fontScale(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(RelayTokens.SPACE_MD_DP)
            }
        }
        val switchView = RelaySwitchView(context).apply {
            applyPalette(palette)
            isChecked = initialValue
            contentDescription = context.getString(labelResId)
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }
        row.setOnClickListener { switchView.toggle() }
        row.addView(title)
        row.addView(switchView)
        parent.addView(row)
        return switchView
    }

    fun createInputBlock(
        context: Context,
        parent: LinearLayout,
        palette: RelayPalette,
        labelResId: Int,
        initialValue: String,
        password: Boolean,
        onTextChanged: (() -> Unit)? = null,
    ): RelayFieldHolder {
        val block = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = context.dp(RelayTokens.SPACE_LG_DP)
            val vPad = context.dp(RelayTokens.SPACE_MD_DP)
            setPadding(hPad, vPad, hPad, context.dp(RelayTokens.SPACE_SM_DP))
        }
        val caption = TextView(context).apply {
            setText(labelResId)
            setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_FOOTNOTE_SP)
            val textSp = RelayTokens.TEXT_FOOTNOTE_SP * RelayTokens.fontScale(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.onSurfaceVariant)
            setPadding(0, 0, 0, context.dp(INPUT_LABEL_GAP_DP))
        }
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = RelayControlDrawables.textFieldContainer(
                context,
                palette,
                focused = false,
                hasError = false,
                pillCorners = false,
            )
            minimumHeight = context.dp(RelayTokens.BUTTON_LARGE_HEIGHT_DP)
            setPadding(context.dp(INPUT_PAD_H_DP), 0, context.dp(RelayTokens.SPACE_XS_DP), 0)
        }
        val editText = EditText(context).apply {
            id = View.generateViewId()
            minimumHeight = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
            caption.labelFor = id
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            background = null
            setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_CALLOUT_SP)
            val textSp = RelayTokens.TEXT_CALLOUT_SP * RelayTokens.fontScale(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setTextColor(palette.label)
            setHintTextColor(palette.hintColor)
            inputType = InputType.TYPE_CLASS_TEXT or if (password) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
            if (password) isSaveEnabled = false
            setText(initialValue)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(RelayTokens.SPACE_XS_DP)
            }
        }
        val errorPill = TextView(context).apply {
            setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_CAPTION_1_SP)
            val textSp = RelayTokens.TEXT_CAPTION_1_SP * RelayTokens.fontScale(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.onErrorContainer)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            background = RelayDrawables.errorPill(context, palette)
            setPadding(
                context.dp(ERROR_PILL_PAD_H_DP),
                context.dp(ERROR_PILL_PAD_V_DP),
                context.dp(ERROR_PILL_PAD_H_DP),
                context.dp(ERROR_PILL_PAD_V_DP),
            )
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = context.dp(RelayTokens.SPACE_SM_DP)
            }
        }
        val holder = RelayFieldHolder(editText, inputRow, errorPill, block, caption)

        editText.setOnFocusChangeListener { _, hasFocus ->
            inputRow.background = RelayControlDrawables.textFieldContainer(
                context,
                palette,
                focused = hasFocus,
                hasError = errorPill.isVisible,
                pillCorners = false,
            )
        }
        editText.doAfterTextChanged {
            if (errorPill.isVisible) {
                holder.clearError(palette)
            }
            onTextChanged?.invoke()
        }

        inputRow.addView(editText)
        if (password) {
            inputRow.addView(createPasswordToggle(context, palette, editText))
        }
        block.addView(caption)
        block.addView(inputRow)
        block.addView(errorPill)
        parent.addView(block)
        return holder
    }

    private fun createPasswordToggle(
        context: Context,
        palette: RelayPalette,
        editText: EditText,
    ): ImageView {
        var visible = false
        val size = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
        return ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = RelayControlDrawables.iconButtonRipple(context, palette)
            val pad = context.dp(RelayTokens.SPACE_MD_DP)
            setPadding(pad, pad, pad, pad)
            setImageResource(R.drawable.ic_eye_on)
            setColorFilter(palette.onSurfaceVariant)
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.relay_show_code)
            setOnClickListener {
                visible = !visible
                contentDescription = context.getString(
                    if (visible) R.string.relay_hide_code else R.string.relay_show_code,
                )
                val sel = editText.selectionEnd
                editText.inputType = InputType.TYPE_CLASS_TEXT or if (visible) {
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                if (sel >= 0) editText.setSelection(sel.coerceAtMost(editText.text?.length ?: 0))
                setImageResource(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye_on)
            }
        }
    }

    fun createStatusPill(
        context: Context,
        text: CharSequence,
        @ColorInt accentColor: Int,
    ): TextView = TextView(context).apply {
        setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_CAPTION_1_SP)
        setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            RelayTokens.TEXT_CAPTION_1_SP * RelayTokens.fontScale(context),
        )
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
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
        pill.background = RelayDrawables.statusPill(ctx, accentColor)
        pill.setPadding(
            ctx.dp(PILL_PAD_H_DP),
            ctx.dp(PILL_PAD_V_DP),
            ctx.dp(PILL_PAD_H_DP),
            ctx.dp(PILL_PAD_V_DP),
        )
    }
}
