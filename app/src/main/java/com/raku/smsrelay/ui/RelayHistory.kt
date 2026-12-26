package com.raku.smsrelay.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.data.HistoryDao
import com.raku.smsrelay.data.HistoryRow
import com.raku.smsrelay.data.HistorySummary
import com.raku.smsrelay.data.canRetry
import com.raku.smsrelay.data.shouldShowSender
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.fossify.messages.R

internal class RelayHistory(
    context: Context,
    private val palette: RelayPalette,
    private val onRetry: (HistoryRow) -> Unit,
) : ContextWrapper(context) {
    val labels = RelayHistoryText(context, palette)
    private val page = MutableStateFlow<Int?>(null)
    private val pager = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private var total = 0
    private val lastPage get() = (total - 1).coerceAtLeast(0) / PAGE_SIZE
    private var views = emptyMap<HistoryRow, View>()
    private lateinit var historySummary: TextView
    private lateinit var historyToggle: TextView
    private lateinit var historyCard: LinearLayout
    val expanded get() = page.value != null

    suspend fun observe(dao: HistoryDao) = coroutineScope {
        launch { dao.summary().distinctUntilChanged().collect(::renderSummary) }
        page.collectLatest { index ->
            if (index == null) return@collectLatest
            renderPager(index)
            dao.page(PAGE_SIZE, index * PAGE_SIZE).distinctUntilChanged().collect { rows ->
                if (page.value == index) renderHistoryRows(rows)
            }
        }
    }

    private fun clearRows() {
        historyCard.removeAllViews()
        views = emptyMap()
    }

    fun bind(panel: LinearLayout, expanded: Boolean) {
        page.value = if (expanded) 0 else null
        val card = RelayUi.createInsetCard(this, palette)
        val inset = dp(RelayTokens.SPACE_LG_DP)
        historySummary = TextView(this).apply {
            setTextColor(palette.label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_BODY_SP)
            setPadding(inset, inset, inset, 0)
            setText(R.string.relay_ux_empty)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        card.addView(historySummary)
        card.addView(TextView(this).apply {
            setText(R.string.relay_delivery_hint)
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            setPadding(inset, dp(RelayTokens.SPACE_XS_DP), inset, dp(RelayTokens.SPACE_SM_DP))
        })
        historyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (expanded) View.VISIBLE else View.GONE
        }
        historyToggle = TextView(this).apply {
            setText(if (expanded) R.string.relay_hide_history else R.string.relay_ux_history)
            setTextColor(palette.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(inset, 0, inset, 0)
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(RelayTokens.MIN_TOUCH_TARGET_DP)
            background = RelayDrawables.insetRowRipple(palette)
            isFocusable = true
            setOnClickListener {
                val show = historyCard.visibility != View.VISIBLE
                setText(if (show) R.string.relay_hide_history else R.string.relay_ux_history)
                historyCard.visibility = if (show) View.VISIBLE else View.GONE
                page.value = if (show) 0 else null
                if (!show) clearRows()
                historyCard.animate().cancel()
                historyCard.alpha = 1f
                if (show && !RelayMotion.isReduceMotionEnabled(context)) {
                    historyCard.alpha = 0f
                    historyCard.animate().alpha(1f).setDuration(RelayMotion.SHORT_3_MS)
                        .setInterpolator(RelayMotion.standardDecelerate).start()
                }
            }
        }
        card.addView(historyToggle)
        card.addView(historyCard)
        panel.addView(card)
    }

    private fun renderSummary(summary: HistorySummary) {
        total = summary.total
        historySummary.text = when {
            summary.status != null && summary.createdAtEpochMs != null -> getString(
                R.string.relay_latest_sms,
                labels.formatTime(summary.createdAtEpochMs),
                getString(labels.statusLabel(summary.status)),
            )
            total > 0 -> getString(R.string.relay_only_tests)
            else -> getString(R.string.relay_ux_empty)
        }
        historyToggle.visibility = if (total == 0) View.GONE else View.VISIBLE
        val index = page.value ?: return
        if (index > lastPage) page.value = lastPage else renderPager(index)
    }

    private fun renderPager(index: Int) {
        pager.removeAllViews()
        if (total <= PAGE_SIZE) return
        pager.addView(pageButton(R.string.relay_previous, index - 1))
        pager.addView(TextView(this).apply {
            text = getString(R.string.relay_page, index + 1, lastPage + 1)
            gravity = Gravity.CENTER
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        pager.addView(pageButton(R.string.relay_next, index + 1))
    }

    private fun pageButton(label: Int, target: Int) = RelayButton(this, RelayButtonStyle.SMALL, palette).apply {
        setText(label)
        setWrapWidth()
        isEnabled = target in 0..lastPage
        minimumHeight = dp(RelayTokens.MIN_TOUCH_TARGET_DP)
        setOnClickListener { page.value = target }
    }

    private fun renderHistoryRows(rows: List<HistoryRow>) {
        val previous = views
        historyCard.removeAllViews()
        historyCard.addView(pager)
        views = rows.associateWith { row ->
            val view = previous[row] ?: createHistoryRowView(row).also {
                RelayViewStyling.applyFontScaleToViewTree(it, RelayTokens.fontScale(this))
            }
            historyCard.addView(RelayUi.createInsetDivider(this, palette))
            historyCard.addView(view)
            view
        }
    }

    private fun createHistoryRowView(row: HistoryRow): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = dp(RelayTokens.SPACE_LG_DP)
            val vPad = dp(RelayTokens.SPACE_MD_DP)
            setPadding(hPad, vPad, hPad, vPad)
        }
        val topLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val kind = getString(if (row.isTest) R.string.relay_ux_kind_test else R.string.relay_ux_kind_sms)
        val statusText = getString(labels.statusLabel(row.status))
        topLine.addView(TextView(this).apply {
            text = if (row.shouldShowSender) getString(R.string.relay_ux_history_title, kind, row.sender) else kind
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(RelayTokens.SPACE_SM_DP)
            }
        })
        topLine.addView(RelayUi.createStatusPill(this, statusText, labels.statusColor(row.status)))
        item.addView(topLine)

        item.addView(TextView(this).apply {
            text = labels.formatTime(row.createdAtEpochMs)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_FOOTNOTE_SP)
            setTextColor(palette.onSurfaceVariant)
            setPadding(0, dp(RelayTokens.SPACE_XS_DP), 0, 0)
        })

        row.lastError?.takeIf { row.status != ForwardStatus.FILTERED && it.isNotBlank() }?.let { error ->
            item.addView(TextView(this).apply {
                text = labels.describeError(error)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_FOOTNOTE_SP)
                setTextColor(palette.errorColor)
                setPadding(0, dp(RelayTokens.SPACE_XS_DP), 0, 0)
            })
        }

        if (row.canRetry) {
            item.addView(RelayButton(this, RelayButtonStyle.MINI, palette).apply {
                setText(R.string.relay_ux_retry)
                setWrapWidth()
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(RelayTokens.SPACE_SM_DP)
                }
                minimumHeight = dp(RelayTokens.MIN_TOUCH_TARGET_DP)
                setOnClickListener { onRetry(row) }
            })
        }
        return item
    }

    private companion object {
        const val PAGE_SIZE = 10
    }
}
