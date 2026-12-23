package com.raku.smsrelay.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.InputType
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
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
 * Menu entry model for `RelayUi.showM3Menu`.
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
                    RelayDrawables.prominentButtonSurface(context, fillColor, cornerDp)
                labelView.setTextColor(RelayTokens.onColorFor(fillColor, palette))
            }
            RelayButtonStyle.DESTRUCTIVE -> {
                visualContainer.background =
                    RelayDrawables.destructiveTintedButton(context, palette, cornerDp)
                labelView.setTextColor(palette.onErrorContainer)
            }
            RelayButtonStyle.REGULAR, RelayButtonStyle.SMALL -> {
                visualContainer.background =
                    RelayDrawables.tonalButton(context, palette, cornerDp)
                labelView.setTextColor(palette.onSecondaryContainer)
            }
            RelayButtonStyle.MINI -> {
                visualContainer.background =
                    RelayDrawables.miniTintedButton(context, palette, cornerDp)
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
        inputRow.background = RelayDrawables.textFieldContainer(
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
        inputRow.background = RelayDrawables.textFieldContainer(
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
    private const val DIALOG_WIDTH_RATIO = 0.88f
    private const val ALERT_MAX_WIDTH_DP = 340f
    private const val CUSTOM_DIALOG_MAX_WIDTH_DP = 440f
    private const val SHEET_MAX_WIDTH_DP = 560f
    private const val SECTION_TOP_DP = 20f
    private const val SECTION_BOTTOM_DP = 8f
    private const val PILL_PAD_H_DP = 10f
    private const val PILL_PAD_V_DP = 3f
    private const val ERROR_PILL_PAD_H_DP = 12f
    private const val ERROR_PILL_PAD_V_DP = 5f
    private const val GRABBER_WIDTH_DP = 32f
    private const val GRABBER_HEIGHT_DP = 4f
    private const val GRABBER_TOP_DP = 12f
    private const val GRABBER_ALPHA = 0x66
    private const val INPUT_LABEL_GAP_DP = 6f
    private const val INPUT_PAD_H_DP = 16f
    private const val BACK_ICON_PADDING_DP = 12f
    private const val SWITCH_ROW_PAD_END_DP = 12f
    private const val SHEET_SLIDE_START_DP = 80f
    private const val MENU_MIN_WIDTH_DP = 192f
    private const val MENU_MAX_WIDTH_DP = 280f
    private const val MENU_PADDING_DP = 8f
    private const val MENU_ICON_SIZE_DP = 20f
    private const val MENU_ELEVATION_DP = 6f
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
            background = RelayDrawables.toolbarSurface(context, palette)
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
            background = RelayDrawables.iconButtonRipple(context, palette)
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
            background = RelayDrawables.insetRowRipple(context, palette)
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
            background = RelayDrawables.textFieldContainer(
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
            inputRow.background = RelayDrawables.textFieldContainer(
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
            background = RelayDrawables.iconButtonRipple(context, palette)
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

    /**
     * Native Material 3 Popup Menu (`surfaceContainerHigh`, 16dp radius, 48dp rows with ripple).
     */
    fun showM3Menu(
        anchor: View,
        palette: RelayPalette,
        items: List<M3MenuItem>,
    ): PopupWindow {
        val context = anchor.context
        val scale = RelayTokens.fontScale(context)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = RelayDrawables.menuSurface(context, palette)
            val pad = context.dp(MENU_PADDING_DP)
            setPadding(pad, pad, pad, pad)
            elevation = if (palette.isDark) 0f else context.dpF(MENU_ELEVATION_DP)
            minimumWidth = context.dp(MENU_MIN_WIDTH_DP)
        }
        val popup = PopupWindow(
            container,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            elevation = if (palette.isDark) 0f else context.dpF(MENU_ELEVATION_DP)
        }

        items.forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
                background = RelayDrawables.menuItemRipple(context, palette)
                val hPad = context.dp(RelayTokens.SPACE_MD_DP)
                val vPad = context.dp(RelayTokens.SPACE_XS_DP)
                setPadding(hPad, vPad, hPad, vPad)
                setOnClickListener {
                    popup.dismiss()
                    item.onClick()
                }
            }
            val fgColor = if (item.isDestructive) palette.destructiveText else palette.label
            if (item.icon != null) {
                val iconView = ImageView(context).apply {
                    val iconSize = context.dp(MENU_ICON_SIZE_DP)
                    layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                        marginEnd = context.dp(RelayTokens.SPACE_MD_DP)
                    }
                    setImageDrawable(item.icon.mutate().apply { setTint(fgColor) })
                }
                row.addView(iconView)
            }
            val labelView = TextView(context).apply {
                text = item.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP * scale)
                typeface = Typeface.create("sans-serif-medium", if (item.isChecked) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (item.isChecked) palette.primary else fgColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(labelView)
            container.addView(row)
        }

        container.measure(
            View.MeasureSpec.makeMeasureSpec(context.dp(MENU_MAX_WIDTH_DP), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        if (!RelayMotion.isReduceMotionEnabled(context)) {
            container.alpha = 0f
            container.scaleY = 0.92f
            container.pivotY = 0f
            container.animate()
                .alpha(1f)
                .scaleY(1f)
                .setDuration(RelayMotion.MENU_ENTER_MS)
                .setInterpolator(RelayMotion.standardDecelerate)
                .start()
        }
        popup.showAsDropDown(anchor, 0, context.dp(RelayTokens.SPACE_XS_DP))
        return popup
    }

    /**
     * Material 3 Dialog (`28dp` corner radius, `surfaceContainerHigh`, 24dp padding,
     * start-aligned headline/body, 48dp pill buttons, calm 250ms emphasized decelerate entrance).
     */
    fun showAlert(
        context: Context,
        palette: RelayPalette,
        title: CharSequence,
        message: CharSequence,
        actions: List<Pair<CharSequence, () -> Unit>>,
        destructiveIndex: Int = -1,
    ): Dialog = showCustomDialog(
        context = context,
        palette = palette,
        title = title,
        message = message,
        customView = null,
        actions = actions,
        destructiveIndex = destructiveIndex,
        isCompactAlert = true,
    ).dialog

    fun showCustomDialog(
        context: Context,
        palette: RelayPalette,
        title: CharSequence? = null,
        message: CharSequence? = null,
        customView: View? = null,
        actions: List<Pair<CharSequence, () -> Unit>> = emptyList(),
        destructiveIndex: Int = -1,
        positiveLabel: CharSequence? = null,
        negativeLabel: CharSequence? = null,
        onPositiveClick: ((RelayDialogController) -> Unit)? = null,
        onNegativeClick: ((RelayDialogController) -> Unit)? = null,
        isCompactAlert: Boolean = false,
        cancelable: Boolean = true,
    ): RelayDialogController {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = RelayDrawables.dialogSurface(
                context = context,
                palette = palette,
                cornerRadiusDp = RelayTokens.RADIUS_ALERT_DP,
            )
            setPadding(
                context.dp(RelayTokens.DIALOG_PAD_H_DP),
                context.dp(RelayTokens.DIALOG_PAD_TOP_DP),
                context.dp(RelayTokens.DIALOG_PAD_H_DP),
                context.dp(RelayTokens.DIALOG_PAD_BOTTOM_DP),
            )
            elevation = if (palette.isDark) 0f else context.dpF(RelayTokens.SPACE_MD_DP)
        }

        val scale = RelayTokens.fontScale(context)
        if (!title.isNullOrBlank()) {
            container.addView(TextView(context).apply {
                text = title
                setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_TITLE_2_SP)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_TITLE_2_SP * scale)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.label)
                gravity = Gravity.START
                setPadding(0, 0, 0, context.dp(RelayTokens.SPACE_MD_DP))
            })
        }

        if (!message.isNullOrBlank()) {
            container.addView(TextView(context).apply {
                text = message
                setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_SUBHEADLINE_SP)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP * scale)
                setTextColor(palette.onSurfaceVariant)
                gravity = Gravity.START
                setPadding(0, 0, 0, context.dp(RelayTokens.SPACE_XL_DP))
            })
        }

        if (customView != null) {
            (customView.parent as? ViewGroup)?.removeView(customView)
            RelayTheme.styleDialogContentTree(context, customView, palette)
            customView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = context.dp(RelayTokens.SPACE_LG_DP)
            }
            container.addView(customView)
        }

        var exiting = false
        fun dismissWithMotion(afterDismiss: (() -> Unit)? = null) {
            if (exiting || !dialog.isShowing) return
            exiting = true
            if (RelayMotion.isReduceMotionEnabled(context)) {
                dialog.dismiss()
                afterDismiss?.invoke()
                return
            }
            animateDim(dialog, RelayMotion.DIALOG_DIM_AMOUNT, 0f, RelayMotion.DIALOG_DIM_OUT_MS)
            container.animate()
                .scaleX(RelayMotion.SCALE_DIALOG_EXIT)
                .scaleY(RelayMotion.SCALE_DIALOG_EXIT)
                .alpha(0f)
                .setDuration(RelayMotion.DIALOG_EXIT_MS)
                .setInterpolator(RelayMotion.standardAccelerate)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (!dialog.isShowing) return
                        dialog.dismiss()
                        afterDismiss?.invoke()
                    }
                })
                .start()
        }

        var builtPositive: RelayButton? = null
        var builtNegative: RelayButton? = null

        val hasPairButtons = positiveLabel != null || negativeLabel != null
        val controllerHolder = arrayOfNulls<RelayDialogController>(1)

        if (hasPairButtons) {
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            if (negativeLabel != null) {
                val negBtn = RelayButton(context, RelayButtonStyle.REGULAR, palette).apply {
                    setText(negativeLabel)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    ).apply {
                        if (positiveLabel != null) marginEnd = context.dp(RelayTokens.DIALOG_BUTTON_GAP_DP)
                    }
                    setOnClickListener {
                        val ctrl = controllerHolder[0] ?: return@setOnClickListener
                        if (onNegativeClick != null) {
                            onNegativeClick(ctrl)
                        } else {
                            ctrl.dismiss()
                        }
                    }
                }
                builtNegative = negBtn
                btnRow.addView(negBtn)
            }
            if (positiveLabel != null) {
                val posBtn = RelayButton(
                    context = context,
                    style = RelayButtonStyle.PROMINENT,
                    palette = palette,
                    useAlertBlue = true,
                ).apply {
                    setText(positiveLabel)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                    setOnClickListener {
                        val ctrl = controllerHolder[0] ?: return@setOnClickListener
                        if (onPositiveClick != null) {
                            onPositiveClick(ctrl)
                        } else {
                            ctrl.dismiss()
                        }
                    }
                }
                builtPositive = posBtn
                btnRow.addView(posBtn)
            }
            container.addView(btnRow)
        } else {
            actions.forEachIndexed { index, (label, onClick) ->
                val style = when {
                    index == destructiveIndex -> RelayButtonStyle.DESTRUCTIVE
                    index == actions.lastIndex && destructiveIndex == -1 -> RelayButtonStyle.PROMINENT
                    else -> RelayButtonStyle.REGULAR
                }
                val btn = RelayButton(
                    context = context,
                    style = style,
                    palette = palette,
                    useAlertBlue = (style == RelayButtonStyle.PROMINENT),
                ).apply {
                    setText(label)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (index > 0) topMargin = context.dp(RelayTokens.DIALOG_BUTTON_GAP_DP)
                    }
                    setOnClickListener { dismissWithMotion(onClick) }
                }
                if (style == RelayButtonStyle.PROMINENT) builtPositive = btn
                container.addView(btn)
            }
        }

        val controller = RelayDialogController(
            dialog = dialog,
            container = container,
            positiveButton = builtPositive,
            negativeButton = builtNegative,
            dismissAction = ::dismissWithMotion,
        )
        controllerHolder[0] = controller

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(container)
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setDimAmount(RelayMotion.DIALOG_DIM_AMOUNT)
            val screenW = context.resources.displayMetrics.widthPixels
            val maxW = context.dp(if (isCompactAlert) ALERT_MAX_WIDTH_DP else CUSTOM_DIALOG_MAX_WIDTH_DP)
            val targetW = (screenW * DIALOG_WIDTH_RATIO).toInt().coerceAtMost(maxW)
            setLayout(targetW, WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnShowListener {
            if (!RelayMotion.isReduceMotionEnabled(context)) {
                animateDim(dialog, 0f, RelayMotion.DIALOG_DIM_AMOUNT, RelayMotion.DIALOG_DIM_IN_MS)
                container.scaleX = RelayMotion.SCALE_DIALOG_ENTER
                container.scaleY = RelayMotion.SCALE_DIALOG_ENTER
                container.alpha = 0f
                container.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(RelayMotion.DIALOG_ENTER_MS)
                    .setInterpolator(RelayMotion.emphasizedDecelerate)
                    .start()
            }
        }
        dialog.show()
        return controller
    }

    private fun animateDim(dialog: Dialog, fromDim: Float, toDim: Float, durationMs: Long) {
        val win = dialog.window ?: return
        ValueAnimator.ofFloat(fromDim, toDim).apply {
            duration = durationMs
            interpolator = RelayMotion.standardEasing
            addUpdateListener { anim ->
                win.setDimAmount(anim.animatedValue as Float)
            }
            start()
        }
    }

    /**
     * Material 3 Modal Bottom Sheet (28dp corner radius, 32x4dp drag handle,
     * `surfaceContainerHigh`, calm 300ms emphasized decelerate entrance).
     */
    fun showActionSheet(
        context: Context,
        palette: RelayPalette,
        title: CharSequence,
        actionLabel: CharSequence,
        onAction: () -> Unit,
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val wrapper = FrameLayout(context).apply {
            val hInset = context.dp(RelayTokens.SPACE_SM_DP)
            val topInset = context.dp(RelayTokens.SPACE_SM_DP)
            setPadding(hInset, topInset, hInset, context.dp(RelayTokens.SPACE_LG_DP))
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = RelayDrawables.dialogSurface(
                context = context,
                palette = palette,
                cornerRadiusDp = RelayTokens.RADIUS_SHEET_DP,
            )
            setPadding(
                context.dp(RelayTokens.DIALOG_PAD_H_DP),
                context.dp(GRABBER_TOP_DP),
                context.dp(RelayTokens.DIALOG_PAD_H_DP),
                context.dp(RelayTokens.DIALOG_PAD_BOTTOM_DP),
            )
            elevation = if (palette.isDark) 0f else context.dpF(RelayTokens.SPACE_MD_DP)
        }
        val grabber = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                context.dp(GRABBER_WIDTH_DP),
                context.dp(GRABBER_HEIGHT_DP),
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = context.dp(RelayTokens.SPACE_LG_DP)
            }
            background = RelayDrawables.flatCapsule(
                context,
                ColorUtils.setAlphaComponent(palette.outline, GRABBER_ALPHA),
                GRABBER_HEIGHT_DP / 2f,
            )
        }
        sheet.addView(grabber)
        val scale = RelayTokens.fontScale(context)
        sheet.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_HEADLINE_SP * scale)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.label)
            gravity = Gravity.START
            setPadding(0, 0, 0, context.dp(RelayTokens.SPACE_LG_DP))
        })
        sheet.addView(RelayButton(context, RelayButtonStyle.DESTRUCTIVE, palette).apply {
            setText(actionLabel)
            setOnClickListener {
                dialog.dismiss()
                onAction()
            }
        })
        sheet.addView(RelayButton(context, RelayButtonStyle.REGULAR, palette).apply {
            setText(android.R.string.cancel)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = context.dp(RelayTokens.DIALOG_BUTTON_GAP_DP)
            }
            setOnClickListener { dialog.dismiss() }
        })
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(sheet)
        }
        wrapper.addView(scroll)
        dialog.setContentView(wrapper)
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setGravity(Gravity.BOTTOM)
            setDimAmount(RelayMotion.DIALOG_DIM_AMOUNT)
            val screenW = context.resources.displayMetrics.widthPixels
            setLayout(screenW.coerceAtMost(context.dp(SHEET_MAX_WIDTH_DP)), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnShowListener {
            if (!RelayMotion.isReduceMotionEnabled(context)) {
                animateDim(dialog, 0f, RelayMotion.DIALOG_DIM_AMOUNT, RelayMotion.DIALOG_DIM_IN_MS)
                sheet.translationY = context.dpF(SHEET_SLIDE_START_DP)
                sheet.alpha = 0f
                sheet.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(RelayMotion.SHEET_ENTER_MS)
                    .setInterpolator(RelayMotion.emphasizedDecelerate)
                    .start()
            }
        }
        dialog.show()
        return dialog
    }
}
