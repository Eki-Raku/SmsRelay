package com.raku.smsrelay.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import org.fossify.messages.R

internal object RelayDialogs {
    private const val MENU_INITIAL_SCALE = 0.92f
    private const val DIALOG_WIDTH_RATIO = 0.88f
    private const val ALERT_MAX_WIDTH_DP = 340f
    private const val CUSTOM_DIALOG_MAX_WIDTH_DP = 440f
    private const val SHEET_MAX_WIDTH_DP = 560f
    private const val GRABBER_WIDTH_DP = 32f
    private const val GRABBER_HEIGHT_DP = 4f
    private const val GRABBER_TOP_DP = 12f
    private const val GRABBER_ALPHA = 0x66
    private const val SHEET_SLIDE_START_DP = 80f
    private const val MENU_MIN_WIDTH_DP = 192f
    private const val MENU_MAX_WIDTH_DP = 280f
    private const val MENU_PADDING_DP = 8f
    private const val MENU_ICON_SIZE_DP = 20f
    private const val MENU_ELEVATION_DP = 6f

    /**
     * Native Material 3 Popup Menu (`surfaceContainerHigh`, 16dp radius, 48dp rows with ripple).
     */
    private fun menuRow(
        context: Context, palette: RelayPalette, item: M3MenuItem, popup: PopupWindow, scale: Float,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
            background = RelayControlDrawables.menuItemRipple(context, palette)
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
        return row
    }

    fun showM3Menu(
        anchor: View,
        palette: RelayPalette,
        items: List<M3MenuItem>,
    ): PopupWindow {
        val context = anchor.context
        val scale = RelayTokens.fontScale(context)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = RelayControlDrawables.menuSurface(context, palette)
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
            container.addView(menuRow(context, palette, item, popup, scale))
        }

        container.measure(
            View.MeasureSpec.makeMeasureSpec(context.dp(MENU_MAX_WIDTH_DP), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        if (!RelayMotion.isReduceMotionEnabled(context)) {
            container.alpha = 0f
            container.scaleY = MENU_INITIAL_SCALE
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

        addContent(container, palette, title, message, customView)
        val buttons = DialogButtons(container, palette, dialog)
        if (positiveLabel != null || negativeLabel != null) {
            buttons.addPair(positiveLabel, negativeLabel, onPositiveClick, onNegativeClick)
        } else {
            buttons.addActions(actions, destructiveIndex)
        }
        val controller = buttons.controller()
        present(dialog, container, isCompactAlert)
        return controller
    }

    private fun addContent(
        container: LinearLayout, palette: RelayPalette, title: CharSequence?,
        message: CharSequence?, customView: View?,
    ) {
        val context = container.context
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
            RelayViewStyling.styleDialogContentTree(context, customView, palette)
            customView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = context.dp(RelayTokens.SPACE_LG_DP)
            }
            container.addView(customView)
        }
    }

    private fun present(dialog: Dialog, container: LinearLayout, isCompactAlert: Boolean) {
        val context = container.context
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
    }

    private class DialogButtons(
        private val container: LinearLayout,
        private val palette: RelayPalette,
        private val dialog: Dialog,
    ) {
        private val context = container.context
        private var builtPositive: RelayButton? = null
        private var builtNegative: RelayButton? = null
        private lateinit var controller: RelayDialogController
        private var exiting = false

        fun controller(): RelayDialogController {
            controller = RelayDialogController(dialog, container, builtPositive, builtNegative, ::dismissWithMotion)
            return controller
        }

        fun addPair(
            positive: CharSequence?,
            negative: CharSequence?,
            onPositive: ((RelayDialogController) -> Unit)?,
            onNegative: ((RelayDialogController) -> Unit)?,
        ) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            if (negative != null) builtNegative = addButton(row, negative, false, positive != null, onNegative)
            if (positive != null) builtPositive = addButton(row, positive, true, false, onPositive)
            container.addView(row)
        }

        private fun addButton(
            row: LinearLayout,
            label: CharSequence,
            prominent: Boolean,
            withGap: Boolean,
            onClick: ((RelayDialogController) -> Unit)?,
        ): RelayButton {
            val style = if (prominent) RelayButtonStyle.PROMINENT else RelayButtonStyle.REGULAR
            val button = RelayButton(context, style, palette, useAlertBlue = prominent).apply {
                setText(label)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (withGap) marginEnd = context.dp(RelayTokens.DIALOG_BUTTON_GAP_DP)
                }
                setOnClickListener {
                    if (onClick != null) onClick(controller) else controller.dismiss()
                }
            }
            row.addView(button)
            return button
        }

        fun addActions(actions: List<Pair<CharSequence, () -> Unit>>, destructiveIndex: Int) {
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

        private fun dismissWithMotion(afterDismiss: (() -> Unit)? = null) {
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
