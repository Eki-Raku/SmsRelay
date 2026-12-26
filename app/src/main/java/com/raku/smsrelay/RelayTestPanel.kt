package com.raku.smsrelay

import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.ui.RelayButton
import com.raku.smsrelay.ui.RelayButtonStyle
import com.raku.smsrelay.ui.RelayHistory
import com.raku.smsrelay.ui.RelayPalette
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayUi
import com.raku.smsrelay.ui.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.fossify.messages.R

internal class RelayTestPanel(
    private val activity: ComponentActivity,
    private val runtime: RelayRuntime,
    private val palette: RelayPalette,
    private val history: RelayHistory,
    private val canUseForm: () -> Boolean,
    private val isDirty: () -> Boolean,
) : ContextWrapper(activity) {
    private val testId = MutableStateFlow<String?>(null)
    private lateinit var testFeedback: TextView
    private lateinit var testStatusPill: TextView
    private lateinit var testButton: RelayButton

    fun saveState(state: Bundle) {
        state.putString(TEST_ID, testId.value)
    }

    suspend fun observe() {
        val dao = runtime.database.historyDao()
        testId.collectLatest { id ->
            if (id != null) dao.observeById(id).distinctUntilChanged().collect(::renderTestStatus)
        }
    }

    fun credentialUnavailable() {
        if (testId.value == null) testFeedback.setText(R.string.relay_credential_unavailable)
    }

    fun reset(message: Int = R.string.relay_ux_test_hint) {
        testId.value = null
        testStatusPill.visibility = View.GONE
        testFeedback.setText(message)
        testButton.isEnabled = true
    }

    fun saved(routeChanged: Boolean) {
        if (routeChanged) reset()
        else if (testFeedback.text == getString(R.string.relay_ux_save_before_test)) {
            testFeedback.setText(R.string.relay_ux_test_hint)
        }
    }

    fun bind(panel: LinearLayout, savedInstanceState: Bundle?) {
        val testCard = RelayUi.createInsetCard(this, palette).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_LG_DP)
            }
            val pad = dp(RelayTokens.SPACE_LG_DP)
            setPadding(pad, pad, pad, pad)
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        testFeedback = TextView(this).apply {
            setText(R.string.relay_ux_test_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            setTextColor(palette.onSurfaceVariant)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        testStatusPill = RelayUi.createStatusPill(this, "", palette.primary).apply {
            visibility = View.GONE
        }
        headerRow.addView(testFeedback)
        headerRow.addView(testStatusPill)
        testCard.addView(headerRow)

        testButton = RelayButton(this, RelayButtonStyle.REGULAR, palette).apply {
            setText(R.string.relay_ux_test)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_MD_DP)
            }
            setOnClickListener { triggerTestDelivery() }
        }
        testCard.addView(testButton)
        panel.addView(testCard)

        testId.value = savedInstanceState?.getString(TEST_ID)
    }

    private fun triggerTestDelivery() {
        if (!canUseForm()) return
        if (isDirty()) {
            testFeedback.setText(R.string.relay_ux_save_before_test)
            testStatusPill.visibility = View.GONE
            return
        }
        testButton.isEnabled = false
        testFeedback.setText(R.string.relay_ux_status_queued)
        RelayUi.styleStatusPill(testStatusPill, getString(R.string.relay_ux_status_queued), palette.primary)
        testStatusPill.visibility = View.VISIBLE

        activity.lifecycleScope.launch {
            val id = try {
                runtime.queueTest(activity)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (id == null) {
                testFeedback.setText(R.string.relay_ux_test_config)
                testStatusPill.visibility = View.GONE
                testButton.isEnabled = true
            } else {
                testId.value = id
            }
        }
    }

    private fun renderTestStatus(row: ForwardMessageEntity?) {
        if (row == null) {
            testFeedback.setText(R.string.relay_ux_test_missing)
            testStatusPill.visibility = View.GONE
            testButton.isEnabled = true
        } else {
            val time = history.labels.formatTime(row.receivedAtEpochMs)
            val label = getString(history.labels.statusLabel(row.status))
            testFeedback.text = when {
                row.status == ForwardStatus.PENDING &&
                    getSystemService(ConnectivityManager::class.java).activeNetwork == null ->
                    getString(R.string.relay_waiting_network)
                row.status == ForwardStatus.SENT -> getString(R.string.relay_test_accepted)
                row.lastError != null -> history.labels.describeError(row.lastError)
                else -> getString(R.string.relay_ux_test_status, time)
            }
            RelayUi.styleStatusPill(testStatusPill, label, history.labels.statusColor(row.status))
            testStatusPill.visibility = View.VISIBLE
            testButton.isEnabled = row.status in TERMINAL_STATUSES
        }
    }

    private companion object {
        const val TEST_ID = "relay-test-id"
        val TERMINAL_STATUSES = setOf(ForwardStatus.SENT, ForwardStatus.FAILED,
            ForwardStatus.UNKNOWN, ForwardStatus.INVALIDATED, ForwardStatus.PAUSED, ForwardStatus.EXPIRED)
    }
}
