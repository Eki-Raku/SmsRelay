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
import android.view.animation.PathInterpolator
import org.fossify.messages.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Closed-form Apple SwiftUI Spring(duration, bounce) interpolator.
 * Maps perceptual duration (s) & bounce to physical stiffness (2*pi/duration)^2
 * and dampingRatio (1 - bounce for bounce >= 0).
 */
class AppleSpringInterpolator(
    private val durationSec: Float,
    private val bounce: Float,
) : TimeInterpolator {
    private val omega0 = (2.0 * PI) / durationSec.coerceAtLeast(MIN_DURATION_SEC)
    private val zeta = if (bounce >= 0f) {
        (1.0 - bounce).coerceAtLeast(MIN_ZETA)
    } else {
        1.0 / (1.0 + bounce).coerceAtLeast(MIN_ZETA)
    }
    private val settlingWindowSec = durationSec.coerceAtLeast(MIN_DURATION_SEC) * SETTLING_MULTIPLIER

    override fun getInterpolation(input: Float): Float {
        if (input <= 0f) return 0f
        if (input >= 1f) return 1f
        val tau = input * settlingWindowSec
        return if (zeta < 1.0) {
            val sqrtTerm = sqrt(1.0 - zeta * zeta)
            val omegaD = omega0 * sqrtTerm
            val decay = exp(-zeta * omega0 * tau)
            val value = 1.0 - decay * (cos(omegaD * tau) + (zeta / sqrtTerm) * sin(omegaD * tau))
            value.toFloat()
        } else {
            val decay = exp(-omega0 * tau)
            (1.0 - decay * (1.0 + omega0 * tau)).toFloat()
        }
    }

    companion object {
        private const val MIN_DURATION_SEC = 0.05f
        private const val MIN_ZETA = 0.05
        private const val SETTLING_MULTIPLIER = 1.5f
    }
}

object LiquidGlassMotion {
    const val PRESS_DURATION_MS = 90L
    const val REDUCED_FADE_MS = 100L
    const val STATE_CROSSFADE_MS = 160L
    const val ROW_HIGHLIGHT_IN_MS = 90L
    const val ROW_HIGHLIGHT_OUT_MS = 180L
    const val DIALOG_EXIT_MS = 180L
    const val ERROR_SHAKE_DURATION_MS = 280L
    const val ERROR_SHAKE_OFFSET_DP = 6f

    const val SCALE_PROMINENT_PRESS = 0.91f
    const val SCALE_PILL_PRESS = 0.96f
    const val SCALE_DIALOG_ENTER = 1.08f
    const val SCALE_DIALOG_EXIT = 0.94f

    const val SPRING_SNAPPY_RELEASE_SEC = 0.30f
    const val SPRING_SNAPPY_STD_SEC = 0.35f
    const val SPRING_SWITCH_SEC = 0.35f
    const val SPRING_SMOOTH_SEC = 0.50f
    const val BOUNCE_SMOOTH = 0.00f
    const val BOUNCE_SNAPPY = 0.15f
    const val BOUNCE_SNAPPY_PROMINENT = 0.20f
    const val BOUNCE_BOUNCY = 0.30f

    private const val ANIMATOR_SETTLE_MULTIPLIER = 1.5f
    private const val MILLIS_PER_SEC = 1000f
    private const val CONTROL_X1 = 0.20f
    private const val CONTROL_Y1 = 0.00f
    private const val CONTROL_X2 = 0.00f
    private const val CONTROL_Y2 = 1.00f
    private const val EASE_IN_OUT_X1 = 0.42f
    private const val EASE_IN_OUT_X2 = 0.58f
    private const val SHAKE_HALF_FACTOR = 0.66f

    val pressEase: TimeInterpolator = PathInterpolator(CONTROL_X1, CONTROL_Y1, CONTROL_X2, CONTROL_Y2)
    val standardEaseInOut: TimeInterpolator = PathInterpolator(EASE_IN_OUT_X1, 0f, EASE_IN_OUT_X2, 1f)
    val snappyReleaseSpring: TimeInterpolator =
        AppleSpringInterpolator(SPRING_SNAPPY_RELEASE_SEC, BOUNCE_SNAPPY_PROMINENT)
    val snappySpring: TimeInterpolator = AppleSpringInterpolator(SPRING_SNAPPY_STD_SEC, BOUNCE_SNAPPY)
    val switchReleaseSpring: TimeInterpolator = AppleSpringInterpolator(SPRING_SWITCH_SEC, BOUNCE_BOUNCY)
    val smoothSpring: TimeInterpolator = AppleSpringInterpolator(SPRING_SMOOTH_SEC, BOUNCE_SMOOTH)

    fun isReduceMotionEnabled(context: Context): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return scale == 0f
    }

    fun settlingDurationMs(durationSec: Float): Long =
        (durationSec * ANIMATOR_SETTLE_MULTIPLIER * MILLIS_PER_SEC).toLong()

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
                onPressProgress?.invoke(target)
                return
            }
            pressAnimator = ValueAnimator.ofFloat(currentProgress, target).apply {
                this.duration = duration
                this.interpolator = interpolator
                addUpdateListener { anim ->
                    val progress = anim.animatedValue as Float
                    currentProgress = progress
                    val scale = 1f - (1f - pressedScale) * progress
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
                    animateTo(1f, PRESS_DURATION_MS, pressEase)
                }
                MotionEvent.ACTION_UP -> {
                    if (hapticOnClick) {
                        v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                    animateTo(0f, settlingDurationMs(SPRING_SNAPPY_RELEASE_SEC), snappyReleaseSpring)
                }
                MotionEvent.ACTION_CANCEL -> {
                    animateTo(0f, settlingDurationMs(SPRING_SNAPPY_RELEASE_SEC), snappyReleaseSpring)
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
        val midDelta = delta * SHAKE_HALF_FACTOR
        val lifecycle = motionLifecycle(view)
        lifecycle.shake?.cancel()
        lifecycle.shake = ObjectAnimator.ofFloat(
            view,
            View.TRANSLATION_X,
            0f,
            -delta,
            delta,
            -midDelta,
            midDelta,
            0f,
        ).apply {
            duration = ERROR_SHAKE_DURATION_MS
            interpolator = standardEaseInOut
            start()
        }
    }

    fun crossfadeTextVisibility(view: View, visible: Boolean) {
        motionLifecycle(view).targetVisible = visible
        view.animate().setListener(null).cancel()
        val targetAlpha = if (visible) 1f else 0f
        if (visible && view.visibility != View.VISIBLE) {
            view.alpha = 0f
            view.visibility = View.VISIBLE
        }
        if (isReduceMotionEnabled(view.context)) {
            view.animate().alpha(targetAlpha).setDuration(REDUCED_FADE_MS)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (!visible) view.visibility = View.GONE
                    }
                }).start()
            return
        }
        view.animate()
            .alpha(targetAlpha)
            .setDuration(STATE_CROSSFADE_MS)
            .setInterpolator(standardEaseInOut)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!visible) view.visibility = View.GONE
                }
            })
            .start()
    }
}
