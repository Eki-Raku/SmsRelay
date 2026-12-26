package com.raku.smsrelay.ui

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
import android.widget.CheckBox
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
) : RelayCheckableView(context, attrs, defStyleAttr, CheckBox::class.java.name) {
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
                halo.animate(1f, HALO_IN_MS)
                return true
            }
            MotionEvent.ACTION_UP -> {
                halo.animate(0f, HALO_OUT_MS)
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                halo.animate(0f, HALO_OUT_MS)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val p = progress.value.coerceIn(0f, 1f)

        // M3 40dp circular state layer halo on press
        if (halo.value > HALO_EPSILON && isEnabled) {
            val haloColor = if (p > HALF) palette.primary else palette.label
            val haloAlpha = (HALO_MAX_ALPHA * halo.value).toInt().coerceIn(0, ALPHA_MAX)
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
        fullCheckPath.moveTo(boxRect.left + drawSize * CHECK_START_X, boxRect.top + drawSize * CHECK_START_Y)
        fullCheckPath.lineTo(boxRect.left + drawSize * CHECK_KNEE_X, boxRect.top + drawSize * CHECK_KNEE_Y)
        fullCheckPath.lineTo(boxRect.left + drawSize * CHECK_END_X, boxRect.top + drawSize * CHECK_END_Y)
        checkMeasure.setPath(fullCheckPath, false)
        val totalLen = checkMeasure.length
        drawnCheckPath.reset()
        checkMeasure.getSegment(0f, totalLen * progress, drawnCheckPath, true)
        canvas.drawPath(drawnCheckPath, checkPaint)
    }

    companion object {
        private const val HALF = 0.5f
        private const val CHECK_START_X = 0.24f
        private const val CHECK_START_Y = 0.52f
        private const val CHECK_KNEE_X = 0.43f
        private const val CHECK_KNEE_Y = 0.71f
        private const val CHECK_END_X = 0.77f
        private const val CHECK_END_Y = 0.31f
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
