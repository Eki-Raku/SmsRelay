package com.raku.smsrelay.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Checkable
import android.widget.Switch
import androidx.core.graphics.ColorUtils
import kotlin.math.abs

/**
 * iOS 26 Liquid Glass Switch:
 * - Track: 64 x 28 dp (wrapped in 64 x 48 dp touch target)
 * - Knob: 38 x 24 dp, expands to 1.35x and widens to 42 dp as a transparent
 *   refractive glass lens during press/drag, then springs back on release.
 */
class LiquidSwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr), Checkable {

    fun interface OnCheckedChangeListener {
        fun onCheckedChanged(buttonView: LiquidSwitchView, isChecked: Boolean)
    }

    private var palette = LiquidGlassTokens.palette(context)
    private var checked = false
    private var listener: OnCheckedChangeListener? = null

    private var thumbProgress = 0f
    private var lensProgress = 0f
    private var thumbAnimator: ValueAnimator? = null
    private var lensAnimator: ValueAnimator? = null

    private var downX = 0f
    private var downY = 0f
    private var startProgress = 0f
    private var dragging = false
    private var cancelledTouch = false
    private var crossedMidpointOnDrag = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackInnerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobSolidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobGlassFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobGlassRimPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val trackRect = RectF()
    private val knobRect = RectF()

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun applyPalette(newPalette: LiquidGlassPalette) {
        palette = newPalette
        invalidate()
    }

    fun setOnCheckedChangeListener(listener: OnCheckedChangeListener?) {
        this.listener = listener
    }

    override fun isChecked(): Boolean = checked

    override fun setChecked(checked: Boolean) {
        setChecked(checked, animate = false, notify = false)
    }

    fun setChecked(checked: Boolean, animate: Boolean, notify: Boolean = true) {
        val changed = this.checked != checked
        this.checked = checked
        val target = if (checked) 1f else 0f
        if (animate && isAttachedToWindow && !LiquidGlassMotion.isReduceMotionEnabled(context)) {
            animateThumbTo(target)
        } else {
            thumbAnimator?.cancel()
            thumbProgress = target
            invalidate()
        }
        if (changed) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            if (notify) {
                listener?.onCheckedChanged(this, checked)
            }
        }
    }

    override fun toggle() {
        setChecked(!checked, animate = true, notify = true)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = context.dp(VIEW_WIDTH_DP)
        val desiredH = context.dp(VIEW_HEIGHT_DP)
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec),
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startProgress = thumbProgress
                dragging = false
                cancelledTouch = false
                crossedMidpointOnDrag = thumbProgress >= HALF
                animateLensTo(1f, LENS_EXPAND_DURATION_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (cancelledTouch) return false
                val dx = event.x - downX
                val dy = event.y - downY
                if (!dragging && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                    cancelledTouch = true
                    parent?.requestDisallowInterceptTouchEvent(false)
                    animateLensTo(0f, LiquidGlassMotion.settlingDurationMs(LiquidGlassMotion.SPRING_SWITCH_SEC))
                    animateThumbTo(if (checked) 1f else 0f)
                    return false
                }
                if (!dragging && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    val dir = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
                    val travelPx = context.dpF(TRAVEL_DP)
                    val next = (startProgress + (dx * dir) / travelPx).coerceIn(0f, 1f)
                    thumbProgress = next
                    val nowPast = next >= HALF
                    if (nowPast != crossedMidpointOnDrag) {
                        crossedMidpointOnDrag = nowPast
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasDragging = dragging
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                animateLensTo(0f, LiquidGlassMotion.settlingDurationMs(LiquidGlassMotion.SPRING_SWITCH_SEC))
                if (cancelledTouch) {
                    cancelledTouch = false
                    animateThumbTo(if (checked) 1f else 0f)
                    return true
                }
                val finalState = if (wasDragging) thumbProgress >= HALF else !checked
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                setChecked(finalState, animate = true, notify = true)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                cancelledTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
                animateLensTo(0f, LiquidGlassMotion.settlingDurationMs(LiquidGlassMotion.SPRING_SWITCH_SEC))
                animateThumbTo(if (checked) 1f else 0f)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        toggle()
        return super.performClick()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Switch::class.java.name
        info.isCheckable = true
        info.isChecked = checked
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val trackW = context.dpF(TRACK_WIDTH_DP)
        val trackH = context.dpF(TRACK_HEIGHT_DP)
        val trackRightMargin = context.dpF(TRACK_RIGHT_MARGIN_DP)
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val trackLeft = if (isRtl) {
            trackRightMargin.coerceAtMost((width - trackW).coerceAtLeast(0f))
        } else {
            (width - trackW - trackRightMargin).coerceAtLeast(0f)
        }
        val trackTop = (height - trackH) / 2f
        val trackRadius = trackH / 2f
        trackRect.set(trackLeft, trackTop, trackLeft + trackW, trackTop + trackH)

        val colorBlend = ((thumbProgress - COLOR_THRESHOLD_LOW) / COLOR_THRESHOLD_SPAN).coerceIn(0f, 1f)
        val trackColor = ColorUtils.blendARGB(palette.systemFill, palette.systemGreen, colorBlend)
        trackPaint.color = if (isEnabled) trackColor else ColorUtils.setAlphaComponent(trackColor, DISABLED_ALPHA)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        trackInnerShadowPaint.style = Paint.Style.STROKE
        trackInnerShadowPaint.strokeWidth = context.dpF(INNER_STROKE_DP)
        trackInnerShadowPaint.color = TRACK_RIM_SHADOW_COLOR
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackInnerShadowPaint)

        val baseKnobW = context.dpF(KNOB_WIDTH_DP)
        val baseKnobH = context.dpF(KNOB_HEIGHT_DP)
        val insetPx = context.dpF(KNOB_INSET_DP)
        val extraStretch = context.dpF(KNOB_STRETCH_DP) * lensProgress
        val lensScale = 1f + (LENS_MAX_SCALE - 1f) * lensProgress
        val knobW = (baseKnobW + extraStretch) * lensScale
        val knobH = baseKnobH * lensScale

        val travelPx = context.dpF(TRAVEL_DP)
        val visualProgress = if (isRtl) 1f - thumbProgress else thumbProgress
        val restCenterX = trackLeft + insetPx + baseKnobW / 2f + travelPx * visualProgress
        val centerY = trackTop + trackH / 2f
        knobRect.set(
            restCenterX - knobW / 2f,
            centerY - knobH / 2f,
            restCenterX + knobW / 2f,
            centerY + knobH / 2f,
        )
        val knobRadius = knobH / 2f

        knobShadowPaint.color = Color.TRANSPARENT
        knobShadowPaint.setShadowLayer(
            context.dpF(KNOB_SHADOW_BLUR_DP),
            0f,
            context.dpF(KNOB_SHADOW_Y_DP),
            KNOB_SHADOW_COLOR,
        )
        canvas.drawRoundRect(knobRect, knobRadius, knobRadius, knobShadowPaint)

        val solidAlpha = ((1f - lensProgress * LENS_SOLID_FADE) * ALPHA_MAX).toInt().coerceIn(0, ALPHA_MAX)
        knobSolidPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, solidAlpha)
        canvas.drawRoundRect(knobRect, knobRadius, knobRadius, knobSolidPaint)

        if (lensProgress > LENS_VISIBILITY_EPSILON) {
            drawGlassLens(canvas, knobRadius)
        }
    }

    private fun drawGlassLens(canvas: Canvas, knobRadius: Float) {
        val alphaTop = (GLASS_TOP_ALPHA * lensProgress).toInt().coerceIn(0, ALPHA_MAX)
        val alphaMid = (GLASS_MID_ALPHA * lensProgress).toInt().coerceIn(0, ALPHA_MAX)
        val alphaBottom = (GLASS_BOTTOM_ALPHA * lensProgress).toInt().coerceIn(0, ALPHA_MAX)
        knobGlassFillPaint.shader = LinearGradient(
            knobRect.left,
            knobRect.top,
            knobRect.left,
            knobRect.bottom,
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, alphaTop),
                ColorUtils.setAlphaComponent(Color.WHITE, alphaMid),
                ColorUtils.setAlphaComponent(Color.WHITE, alphaBottom),
            ),
            floatArrayOf(0f, HALF, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(knobRect, knobRadius, knobRadius, knobGlassFillPaint)

        knobGlassRimPaint.style = Paint.Style.STROKE
        knobGlassRimPaint.strokeWidth = context.dpF(GLASS_RIM_DP)
        knobGlassRimPaint.color = ColorUtils.setAlphaComponent(
            Color.WHITE,
            (GLASS_RIM_ALPHA * lensProgress).toInt().coerceIn(0, ALPHA_MAX),
        )
        canvas.drawRoundRect(knobRect, knobRadius, knobRadius, knobGlassRimPaint)
    }

    override fun onDetachedFromWindow() {
        thumbAnimator?.cancel()
        lensAnimator?.cancel()
        thumbAnimator = null
        lensAnimator = null
        thumbProgress = if (checked) 1f else 0f
        lensProgress = 0f
        dragging = false
        isPressed = false
        super.onDetachedFromWindow()
    }

    private fun animateThumbTo(target: Float) {
        thumbAnimator?.cancel()
        if (LiquidGlassMotion.isReduceMotionEnabled(context)) {
            thumbProgress = target
            invalidate()
            return
        }
        thumbAnimator = ValueAnimator.ofFloat(thumbProgress, target).apply {
            duration = LiquidGlassMotion.settlingDurationMs(LiquidGlassMotion.SPRING_SWITCH_SEC)
            interpolator = LiquidGlassMotion.switchReleaseSpring
            addUpdateListener {
                thumbProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateLensTo(target: Float, durationMs: Long) {
        lensAnimator?.cancel()
        if (LiquidGlassMotion.isReduceMotionEnabled(context)) {
            lensProgress = 0f
            invalidate()
            return
        }
        lensAnimator = ValueAnimator.ofFloat(lensProgress, target).apply {
            duration = durationMs
            interpolator = if (target > HALF) {
                LiquidGlassMotion.pressEase
            } else {
                LiquidGlassMotion.switchReleaseSpring
            }
            addUpdateListener {
                lensProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    companion object {
        private const val TRACK_WIDTH_DP = 64f
        private const val TRACK_HEIGHT_DP = 28f
        private const val KNOB_WIDTH_DP = 38f
        private const val KNOB_HEIGHT_DP = 24f
        private const val KNOB_INSET_DP = 2f
        private const val TRAVEL_DP = TRACK_WIDTH_DP - KNOB_INSET_DP * 2f - KNOB_WIDTH_DP
        private const val KNOB_STRETCH_DP = 4f
        private const val LENS_MAX_SCALE = 1.35f

        private const val VIEW_WIDTH_DP = 82f
        private const val VIEW_HEIGHT_DP = 48f
        private const val TRACK_RIGHT_MARGIN_DP = 9f

        private const val LENS_EXPAND_DURATION_MS = 140L
        private const val HALF = 0.5f
        private const val COLOR_THRESHOLD_LOW = 0.35f
        private const val COLOR_THRESHOLD_SPAN = 0.30f
        private const val DISABLED_ALPHA = 102
        private const val ALPHA_MAX = 255
        private const val TRACK_RIM_SHADOW_COLOR = 0x14000000
        private const val KNOB_SHADOW_COLOR = 0x26000000
        private const val KNOB_SHADOW_BLUR_DP = 4f
        private const val KNOB_SHADOW_Y_DP = 1.5f
        private const val INNER_STROKE_DP = 0.75f
        private const val GLASS_RIM_DP = 1.2f
        private const val LENS_SOLID_FADE = 0.88f
        private const val LENS_VISIBILITY_EPSILON = 0.01f
        private const val GLASS_TOP_ALPHA = 165
        private const val GLASS_MID_ALPHA = 45
        private const val GLASS_BOTTOM_ALPHA = 115
        private const val GLASS_RIM_ALPHA = 225
    }
}
