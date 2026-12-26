package com.raku.smsrelay.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.view.isVisible
import android.view.animation.PathInterpolator
import org.fossify.messages.R

/** Material 3 timing and easing shared by Views, dialogs and sheets. */
object RelayMotion {
    // M3 duration tokens matching KmsMotionTokens
    const val SHORT_2_MS = 100L
    const val SHORT_3_MS = 150L
    const val SHORT_4_MS = 200L
    const val MEDIUM_1_MS = 250L
    const val MEDIUM_2_MS = 300L

    const val PRESS_DURATION_MS = SHORT_2_MS
    const val DIALOG_ENTER_MS = MEDIUM_1_MS
    const val DIALOG_EXIT_MS = SHORT_3_MS
    const val DIALOG_DIM_IN_MS = SHORT_4_MS
    const val DIALOG_DIM_OUT_MS = SHORT_3_MS
    const val SHEET_ENTER_MS = MEDIUM_2_MS
    const val MENU_ENTER_MS = SHORT_4_MS
    const val ERROR_SHAKE_DURATION_MS = 180L
    const val ERROR_SHAKE_OFFSET_DP = 4f
    const val ERROR_PILL_ENTER_MS = SHORT_4_MS
    const val ERROR_PILL_EXIT_MS = SHORT_3_MS

    // Calm M3 press & modal scales (subtle press-in, zero swell/bounce)
    const val SCALE_PILL_PRESS = 0.985f
    const val SCALE_DIALOG_ENTER = 0.94f
    const val SCALE_DIALOG_EXIT = 0.96f
    const val DIALOG_DIM_AMOUNT = 0.32f

    private const val ERROR_PILL_SLIDE_DP = 6f
    private const val MIN_PRESS_SCALE = 0.95f
    private const val STANDARD_START_X = 0.20f
    private const val ACCELERATE_START_X = 0.30f
    private const val EMPHASIZED_START_X = 0.05f
    private const val EMPHASIZED_START_Y = 0.70f
    private const val EMPHASIZED_END_X = 0.10f
    private const val MIN_REDUCED_SCALE = 0f

    // M3 Bezier curves (KmsMotionTokens)
    val standardEasing: TimeInterpolator = PathInterpolator(STANDARD_START_X, 0.00f, 0.00f, 1.00f)
    val standardDecelerate: TimeInterpolator = PathInterpolator(0.00f, 0.00f, 0.00f, 1.00f)
    val standardAccelerate: TimeInterpolator = PathInterpolator(ACCELERATE_START_X, 0.00f, 1.00f, 1.00f)
    val emphasizedDecelerate: TimeInterpolator = PathInterpolator(
        EMPHASIZED_START_X, EMPHASIZED_START_Y, EMPHASIZED_END_X, 1.00f,
    )

    fun isReduceMotionEnabled(context: Context): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return scale <= MIN_REDUCED_SCALE
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachInteractivePress(
        view: View,
        pressedScale: Float = SCALE_PILL_PRESS,
        hapticOnClick: Boolean = true,
        scaleTarget: View = view,
        onPressProgress: ((Float) -> Unit)? = null,
    ) {
        val lifecycle = motionLifecycle(view)
        lifecycle.reset(view)
        var pressAnimator: ValueAnimator? = null
        var currentProgress = 0f

        fun animateTo(target: Float, duration: Long, interpolator: TimeInterpolator) {
            pressAnimator?.cancel()
            if (isReduceMotionEnabled(view.context)) {
                currentProgress = target
                scaleTarget.scaleX = 1f
                scaleTarget.scaleY = 1f
                onPressProgress?.invoke(target)
                return
            }
            val safeScale = pressedScale.coerceIn(MIN_PRESS_SCALE, 1.0f)
            pressAnimator = ValueAnimator.ofFloat(currentProgress, target).apply {
                this.duration = duration
                this.interpolator = interpolator
                addUpdateListener { anim ->
                    val progress = anim.animatedValue as Float
                    currentProgress = progress
                    val scale = 1f + (safeScale - 1f) * progress
                    scaleTarget.scaleX = scale
                    scaleTarget.scaleY = scale
                    onPressProgress?.invoke(progress)
                }
                start()
            }
        }

        lifecycle.resetPress = {
            pressAnimator?.cancel()
            pressAnimator = null
            currentProgress = 0f
            scaleTarget.scaleX = 1f
            scaleTarget.scaleY = 1f
            onPressProgress?.invoke(0f)
        }

        view.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animateTo(1f, PRESS_DURATION_MS, standardEasing)
                }
                MotionEvent.ACTION_UP -> {
                    if (hapticOnClick) {
                        v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                    animateTo(0f, SHORT_3_MS, standardDecelerate)
                }
                MotionEvent.ACTION_CANCEL -> {
                    animateTo(0f, SHORT_3_MS, standardDecelerate)
                }
            }
            false
        }
    }

    fun resetInteractivePress(view: View) {
        (view.getTag(R.id.tag_motion_lifecycle) as? MotionLifecycle)?.reset(view)
    }

    private fun motionLifecycle(view: View): MotionLifecycle {
        return (view.getTag(R.id.tag_motion_lifecycle) as? MotionLifecycle) ?: MotionLifecycle().also {
            view.setTag(R.id.tag_motion_lifecycle, it)
            view.addOnAttachStateChangeListener(it)
        }
    }

    private class MotionLifecycle : View.OnAttachStateChangeListener {
        var resetPress: (() -> Unit)? = null
        var shake: ObjectAnimator? = null
        var targetVisible: Boolean? = null

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) = reset(view)

        fun reset(view: View) {
            resetPress?.invoke()
            shake?.cancel()
            shake = null
            view.animate().setListener(null).cancel()
            view.translationX = 0f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            targetVisible?.let {
                view.alpha = if (it) 1f else 0f
                view.visibility = if (it) View.VISIBLE else View.GONE
            }
        }
    }

    fun shakeError(view: View) {
        val rejectConstant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(rejectConstant)
        if (isReduceMotionEnabled(view.context)) {
            return
        }
        val delta = view.context.dpF(ERROR_SHAKE_OFFSET_DP)
        val lifecycle = motionLifecycle(view)
        lifecycle.shake?.cancel()
        lifecycle.shake = ObjectAnimator.ofFloat(
            view,
            View.TRANSLATION_X,
            0f,
            -delta,
            delta,
            -delta / 2f,
            delta / 2f,
            0f,
        ).apply {
            duration = ERROR_SHAKE_DURATION_MS
            interpolator = standardEasing
            start()
        }
    }

    fun crossfadeErrorPill(view: View, visible: Boolean) {
        motionLifecycle(view).targetVisible = visible
        view.animate().setListener(null).cancel()
        if (isReduceMotionEnabled(view.context)) {
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            view.alpha = if (visible) 1f else 0f
            view.visibility = if (visible) View.VISIBLE else View.GONE
            return
        }
        if (visible) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationY = view.context.dpF(ERROR_PILL_SLIDE_DP)
            view.scaleX = 1f
            view.scaleY = 1f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ERROR_PILL_ENTER_MS)
                .setInterpolator(standardDecelerate)
                .setListener(null)
                .start()
        } else if (view.isVisible) {
            view.animate()
                .alpha(0f)
                .translationY(-view.context.dpF(ERROR_PILL_SLIDE_DP))
                .setDuration(ERROR_PILL_EXIT_MS)
                .setInterpolator(standardAccelerate)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        view.visibility = View.GONE
                        view.translationY = 0f
                    }
                })
                .start()
        }
    }
}
