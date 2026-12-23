package com.raku.smsrelay.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.Checkable
import androidx.core.graphics.ColorUtils

/**
 * Material 3 Checkbox (18dp/20dp box inside a 48x48dp accessible touch target).
 * Uses solid M3 primary fill + onPrimary checkmark when checked, crisp 2dp outline when unchecked,
 * and a 40dp circular state-layer halo on press.
 * Class name `RelayCheckboxView` and public API preserved for compatibility.
 */
class RelayCheckboxView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    private val boxSizeDp: Float = RelayTokens.CHECKBOX_MD_DP,
    private val isCircular: Boolean = false,
) : View(context, attrs, defStyleAttr), Checkable {

    fun interface OnCheckedChangeListener {
        fun onCheckedChanged(buttonView: RelayCheckboxView, isChecked: Boolean)
    }

    private var palette = RelayTokens.palette(context)
    private var checked = false
    private var listener: OnCheckedChangeListener? = null

    private var fillProgress = 0f
    private var stateLayerProgress = 0f
    private var fillAnimator: ValueAnimator? = null
    private var stateLayerAnimator: ValueAnimator? = null

    private val stateLayerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val boxRect = RectF()
    private val fullCheckPath = Path()
    private val drawnCheckPath = Path()
    private val checkMeasure = PathMeasure()

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun applyPalette(newPalette: RelayPalette) {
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
        if (animate && isAttachedToWindow && !RelayMotion.isReduceMotionEnabled(context)) {
            animateFillTo(target)
        } else {
            fillAnimator?.cancel()
            fillProgress = target
            invalidate()
        }
        if (changed) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            if (notify) listener?.onCheckedChanged(this, checked)
        }
    }

    override fun toggle() {
        setChecked(!checked, animate = true, notify = true)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
        setMeasuredDimension(
            resolveSize(size, widthMeasureSpec),
            resolveSize(size, heightMeasureSpec),
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animateStateLayerTo(1f, HALO_IN_MS)
                return true
            }
            MotionEvent.ACTION_UP -> {
                animateStateLayerTo(0f, HALO_OUT_MS)
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                animateStateLayerTo(0f, HALO_OUT_MS)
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
        info.className = CheckBox::class.java.name
        info.isCheckable = true
        info.isChecked = checked
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val p = fillProgress.coerceIn(0f, 1f)

        // M3 40dp circular state layer halo on press
        if (stateLayerProgress > HALO_EPSILON && isEnabled) {
            val haloColor = if (p > 0.5f) palette.primary else palette.label
            val haloAlpha = (HALO_MAX_ALPHA * stateLayerProgress).toInt().coerceIn(0, ALPHA_MAX)
            stateLayerPaint.color = ColorUtils.setAlphaComponent(haloColor, haloAlpha)
            canvas.drawCircle(cx, cy, context.dpF(RelayTokens.STATE_LAYER_SIZE_DP) / 2f, stateLayerPaint)
        }

        val drawSize = context.dpF(boxSizeDp)
        boxRect.set(cx - drawSize / 2f, cy - drawSize / 2f, cx + drawSize / 2f, cy + drawSize / 2f)
        val corner = if (isCircular) drawSize / 2f else context.dpF(BOX_CORNER_DP)

        val borderColor = if (isEnabled) palette.outline else palette.disabledContent
        val accentColor = if (isEnabled) palette.primary else palette.disabledContent
        val checkColor = if (isEnabled) palette.onPrimary else palette.surfaceContainerLowest

        if (p < 1f) {
            val strokePx = context.dpF(OUTLINE_STROKE_DP)
            val inset = strokePx / 2f
            strokePaint.strokeWidth = strokePx
            strokePaint.color = ColorUtils.setAlphaComponent(borderColor, ((1f - p) * ALPHA_MAX).toInt())
            canvas.drawRoundRect(
                boxRect.left + inset,
                boxRect.top + inset,
                boxRect.right - inset,
                boxRect.bottom - inset,
                (corner - inset).coerceAtLeast(0f),
                (corner - inset).coerceAtLeast(0f),
                strokePaint,
            )
        }

        if (p > FILL_EPSILON) {
            fillPaint.color = ColorUtils.setAlphaComponent(accentColor, (p * ALPHA_MAX).toInt())
            canvas.drawRoundRect(boxRect, corner, corner, fillPaint)
            drawAnimatedCheckmark(canvas, drawSize, p, checkColor)
        }
    }

    private fun drawAnimatedCheckmark(
        canvas: Canvas,
        drawSize: Float,
        progress: Float,
        checkColor: Int,
    ) {
        checkPaint.color = checkColor
        checkPaint.strokeWidth = context.dpF(CHECK_STROKE_DP)
        fullCheckPath.reset()
        fullCheckPath.moveTo(boxRect.left + drawSize * 0.24f, boxRect.top + drawSize * 0.52f)
        fullCheckPath.lineTo(boxRect.left + drawSize * 0.43f, boxRect.top + drawSize * 0.71f)
        fullCheckPath.lineTo(boxRect.left + drawSize * 0.77f, boxRect.top + drawSize * 0.31f)
        checkMeasure.setPath(fullCheckPath, false)
        val totalLen = checkMeasure.length
        drawnCheckPath.reset()
        checkMeasure.getSegment(0f, totalLen * progress, drawnCheckPath, true)
        canvas.drawPath(drawnCheckPath, checkPaint)
    }

    override fun onDetachedFromWindow() {
        fillAnimator?.cancel()
        stateLayerAnimator?.cancel()
        fillAnimator = null
        stateLayerAnimator = null
        fillProgress = if (checked) 1f else 0f
        stateLayerProgress = 0f
        super.onDetachedFromWindow()
    }

    private fun animateFillTo(target: Float) {
        fillAnimator?.cancel()
        fillAnimator = ValueAnimator.ofFloat(fillProgress, target).apply {
            duration = RelayMotion.SHORT_3_MS
            interpolator = if (target > 0.5f) {
                RelayMotion.standardDecelerate
            } else {
                RelayMotion.standardAccelerate
            }
            addUpdateListener {
                fillProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateStateLayerTo(target: Float, durationMs: Long) {
        stateLayerAnimator?.cancel()
        if (RelayMotion.isReduceMotionEnabled(context)) {
            stateLayerProgress = 0f
            invalidate()
            return
        }
        stateLayerAnimator = ValueAnimator.ofFloat(stateLayerProgress, target).apply {
            duration = durationMs
            interpolator = if (target > 0.5f) {
                RelayMotion.standardDecelerate
            } else {
                RelayMotion.standardAccelerate
            }
            addUpdateListener {
                stateLayerProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    companion object {
        private const val BOX_CORNER_DP = 2f
        private const val OUTLINE_STROKE_DP = 2f
        private const val CHECK_STROKE_DP = 2f
        private const val ALPHA_MAX = 255
        private const val HALO_MAX_ALPHA = 32
        private const val HALO_EPSILON = 0.01f
        private const val FILL_EPSILON = 0.01f
        private const val HALO_IN_MS = 100L
        private const val HALO_OUT_MS = 150L
    }
}
