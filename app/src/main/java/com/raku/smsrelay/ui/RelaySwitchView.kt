package com.raku.smsrelay.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.Switch
import androidx.core.graphics.ColorUtils
import kotlin.math.abs

/**
 * Material 3 Switch (52x32dp track inside a 48dp+ accessible touch target).
 * Uses cool blue M3 surface/primary colors, crisp 2dp unchecked outline, dynamic thumb sizing
 * (16dp off / 24dp on / 28dp pressed), and a 40dp circular state-layer halo with zero bounce.
 */
class RelaySwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : RelayCheckableView(context, attrs, defStyleAttr, Switch::class.java.name, switchStyle = true) {
    private var downX = 0f
    private var downY = 0f
    private var startProgress = 0f
    private var dragging = false
    private var cancelledTouch = false
    private var crossedMidpointOnDrag = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val stateLayerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val trackRect = RectF()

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
            MotionEvent.ACTION_DOWN -> beginGesture(event)
            MotionEvent.ACTION_MOVE -> return moveGesture(event)
            MotionEvent.ACTION_UP -> finishGesture(event)
            MotionEvent.ACTION_CANCEL -> cancelGesture()
            else -> return super.onTouchEvent(event)
        }
        return true
    }

    private fun beginGesture(event: MotionEvent) {
        downX = event.x
        downY = event.y
        startProgress = progress.value
        dragging = false
        cancelledTouch = false
        crossedMidpointOnDrag = progress.value >= HALF
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain()?.apply { addMovement(event) }
        halo.animate(1f, PRESS_IN_DURATION_MS)
    }

    private fun moveGesture(event: MotionEvent): Boolean {
        if (cancelledTouch) return false
        velocityTracker?.addMovement(event)
        val dx = event.x - downX
        val dy = event.y - downY
        if (!dragging && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
            cancelledTouch = true
            parent?.requestDisallowInterceptTouchEvent(false)
            recycleVelocity()
            halo.animate(0f, PRESS_OUT_DURATION_MS)
            setChecked(isChecked, animate = true, notify = false)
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
            progress.snapTo(next)
            val nowPast = next >= HALF
            if (nowPast != crossedMidpointOnDrag) {
                crossedMidpointOnDrag = nowPast
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            invalidate()
        }
        return true
    }

    private fun finishGesture(event: MotionEvent) {
        val wasDragging = dragging
        dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
        velocityTracker?.addMovement(event)
        velocityTracker?.computeCurrentVelocity(1)
        val vxPerMs = (velocityTracker?.xVelocity ?: 0f) / resources.displayMetrics.density
        recycleVelocity()

        halo.animate(0f, PRESS_OUT_DURATION_MS)
        if (cancelledTouch) {
            cancelledTouch = false
            setChecked(isChecked, animate = true, notify = false)
            return
        }
        val dir = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        val effectiveVelocity = vxPerMs * dir
        val finalState = when {
            wasDragging && abs(effectiveVelocity) >= FLICK_SPEED_DP_PER_MS -> effectiveVelocity > 0f
            wasDragging -> progress.value >= HALF
            else -> !isChecked
        }
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        if (wasDragging) setChecked(finalState, animate = true) else performClick()
    }

    private fun cancelGesture() {
        dragging = false
        cancelledTouch = false
        recycleVelocity()
        parent?.requestDisallowInterceptTouchEvent(false)
        halo.animate(0f, PRESS_OUT_DURATION_MS)
        setChecked(isChecked, animate = true, notify = false)
    }

    private fun recycleVelocity() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val trackW = context.dpF(RelayTokens.SWITCH_WIDTH_DP)
        val trackH = context.dpF(RelayTokens.SWITCH_HEIGHT_DP)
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

        val p = progress.value.coerceIn(0f, 1f)
        val enabledTrackColor = ColorUtils.blendARGB(palette.surfaceContainerHighest, palette.primary, p)
        trackPaint.color = if (isEnabled) {
            enabledTrackColor
        } else {
            ColorUtils.blendARGB(
                ColorUtils.setAlphaComponent(palette.surfaceContainerHighest, DISABLED_TRACK_ALPHA),
                palette.disabledContainer,
                p,
            )
        }
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        // M3 outline stroke fades out as switch transitions to checked
        val borderAlpha = ((1f - p) * (if (isEnabled) ALPHA_MAX else DISABLED_BORDER_ALPHA)).toInt()
        if (borderAlpha > 0) {
            val strokePx = context.dpF(TRACK_BORDER_DP)
            val inset = strokePx / 2f
            trackBorderPaint.strokeWidth = strokePx
            trackBorderPaint.color = ColorUtils.setAlphaComponent(palette.outline, borderAlpha)
            canvas.drawRoundRect(
                trackRect.left + inset,
                trackRect.top + inset,
                trackRect.right - inset,
                trackRect.bottom - inset,
                trackRadius - inset,
                trackRadius - inset,
                trackBorderPaint,
            )
        }

        // Thumb center & M3 dynamic sizing (16dp off -> 24dp on -> 28dp pressed)
        val visualProgress = if (isRtl) 1f - p else p
        val startCx = trackLeft + trackH / 2f
        val endCx = trackLeft + trackW - trackH / 2f
        val thumbCx = startCx + (endCx - startCx) * visualProgress
        val thumbCy = trackTop + trackH / 2f

        val baseDiameterDp = THUMB_UNCHECKED_DP + (THUMB_CHECKED_DP - THUMB_UNCHECKED_DP) * p
        val diameterDp = baseDiameterDp + (THUMB_PRESSED_DP - baseDiameterDp) * halo.value
        val thumbRadius = context.dpF(diameterDp) / 2f

        // M3 circular state layer halo (40dp) on press
        if (halo.value > HALO_EPSILON && isEnabled) {
            val haloBase = if (p >= HALF) palette.primary else palette.label
            val haloAlpha = (HALO_MAX_ALPHA * halo.value).toInt().coerceIn(0, ALPHA_MAX)
            stateLayerPaint.color = ColorUtils.setAlphaComponent(haloBase, haloAlpha)
            val haloRadius = context.dpF(RelayTokens.STATE_LAYER_SIZE_DP) / 2f
            canvas.drawCircle(thumbCx, thumbCy, haloRadius, stateLayerPaint)
        }

        val enabledThumbColor = ColorUtils.blendARGB(palette.outline, palette.onPrimary, p)
        val disabledThumbColor = ColorUtils.blendARGB(palette.disabledContent, palette.surfaceContainerLowest, p)
        thumbPaint.color = if (isEnabled) enabledThumbColor else disabledThumbColor
        canvas.drawCircle(thumbCx, thumbCy, thumbRadius, thumbPaint)
    }

    override fun onDetachedFromWindow() {
        recycleVelocity()
        dragging = false
        isPressed = false
        super.onDetachedFromWindow()
    }

    companion object {
        // M3 Switch specification: 52x32dp track, 16/24/28dp thumb, 40dp halo, >=48dp touch box
        private const val VIEW_WIDTH_DP = 64f
        private const val VIEW_HEIGHT_DP = 48f
        private const val TRACK_RIGHT_MARGIN_DP = 4f
        private const val TRACK_BORDER_DP = 2f
        private const val THUMB_UNCHECKED_DP = 16f
        private const val THUMB_CHECKED_DP = 24f
        private const val THUMB_PRESSED_DP = 28f
        private const val TRAVEL_DP = RelayTokens.SWITCH_WIDTH_DP - RelayTokens.SWITCH_HEIGHT_DP

        private const val FLICK_SPEED_DP_PER_MS = 0.11f
        private const val PRESS_IN_DURATION_MS = 100L
        private const val PRESS_OUT_DURATION_MS = 150L
        private const val HALF = 0.5f
        private const val ALPHA_MAX = 255
        private const val DISABLED_TRACK_ALPHA = 128
        private const val DISABLED_BORDER_ALPHA = 97
        private const val HALO_MAX_ALPHA = 32
        private const val HALO_EPSILON = 0.01f
    }
}
