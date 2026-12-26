package com.raku.smsrelay.ui

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Checkable

/** The switch and checkbox share accessibility, listener and animation lifecycle semantics. */
abstract class RelayCheckableView(
    context: Context,
    attrs: AttributeSet?,
    defStyleAttr: Int,
    private val accessibilityClass: String,
    private val switchStyle: Boolean = false,
) : View(context, attrs, defStyleAttr), Checkable {
    protected var palette = RelayTokens.palette(context)
        private set
    private var selectedValue = false
    private var listener: ((RelayCheckableView, Boolean) -> Unit)? = null
    internal val progress = CheckProgress(this)
    internal val halo = CheckProgress(this)

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun applyPalette(newPalette: RelayPalette) {
        palette = newPalette
        invalidate()
    }

    fun setOnCheckedChangeListener(listener: ((RelayCheckableView, Boolean) -> Unit)?) {
        this.listener = listener
    }

    override fun isChecked(): Boolean = selectedValue

    override fun setChecked(checked: Boolean) {
        setChecked(checked, animate = false, notify = false)
    }

    fun setChecked(checked: Boolean, animate: Boolean, notify: Boolean = true) {
        val changed = selectedValue != checked
        selectedValue = checked
        val target = if (checked) 1f else 0f
        val duration = if (switchStyle) RelayMotion.SHORT_4_MS else RelayMotion.SHORT_3_MS
        if (animate && isAttachedToWindow) {
            val easing = if (switchStyle) RelayMotion.emphasizedDecelerate else null
            progress.animate(target, duration, easing)
        } else {
            progress.snapTo(target)
        }
        if (changed) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            if (notify) listener?.invoke(this, checked)
        }
    }

    override fun toggle() {
        setChecked(!selectedValue, animate = true)
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        toggle()
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = accessibilityClass
        info.isCheckable = true
        info.isChecked = selectedValue
    }

    override fun onDetachedFromWindow() {
        progress.snapTo(if (selectedValue) 1f else 0f)
        halo.snapTo(0f)
        super.onDetachedFromWindow()
    }
}

internal class CheckProgress(private val view: View) {
    var value = 0f
        private set
    private var animator: ValueAnimator? = null

    fun snapTo(target: Float) {
        animator?.cancel()
        animator = null
        value = target
        view.invalidate()
    }

    fun animate(target: Float, durationMs: Long, easing: TimeInterpolator? = null) {
        if (RelayMotion.isReduceMotionEnabled(view.context)) {
            snapTo(target)
            return
        }
        animator?.cancel()
        animator = ValueAnimator.ofFloat(value, target).apply {
            duration = durationMs
            interpolator = easing ?: if (target > value) {
                RelayMotion.standardDecelerate
            } else {
                RelayMotion.standardAccelerate
            }
            addUpdateListener {
                value = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }
}
