package com.raku.smsrelay

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.raku.smsrelay.data.HistoryRow
import com.raku.smsrelay.data.canEnableForwarding
import com.raku.smsrelay.ui.RelayDialogs
import com.raku.smsrelay.ui.RelayHistory
import com.raku.smsrelay.ui.RelayPalette
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayViewStyling
import com.raku.smsrelay.worker.FailureNotifier
import kotlinx.coroutines.launch
import org.fossify.commons.activities.maybeLaunchAppUnlockActivity
import org.fossify.commons.extensions.appLockManager
import org.fossify.messages.R

class RelaySettingsActivity : ComponentActivity() {
    private var awaitingUnlock = false
    private var pendingFormState: Bundle? = null
    private var formRoot: View? = null
    private var actionDialog: Dialog? = null

    private lateinit var palette: RelayPalette
    private lateinit var runtime: RelayRuntime
    private lateinit var layout: RelaySettingsLayout
    private lateinit var account: RelayAccountForm
    private lateinit var test: RelayTestPanel
    private lateinit var history: RelayHistory

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(AWAITING_UNLOCK, awaitingUnlock)
        val formState = if (formRoot == null) pendingFormState else account.savedState.apply {
            putBoolean(HISTORY_OPEN, history.expanded)
            test.saveState(this)
        }
        outState.putBundle(FORM_STATE, formState)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        palette = RelayTokens.palette(this)
        layout = RelaySettingsLayout(this, palette)
        layout.setupEdgeToEdgeWindow()
        pendingFormState = savedInstanceState?.getBundle(FORM_STATE)
        awaitingUnlock = savedInstanceState?.getBoolean(AWAITING_UNLOCK) == true
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (!canUseForm()) return@repeatOnLifecycle
                val dao = runtime.database.historyDao()
                launch { history.observe(dao) }
                test.observe()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || awaitingUnlock) return
        if (appLockManager.isLocked()) {
            awaitingUnlock = true
            maybeLaunchAppUnlockActivity(UNLOCK_REQUEST)
            return
        }

        if (formRoot == null) {
            createForm(pendingFormState)
            pendingFormState = null
        }
        formRoot?.visibility = View.VISIBLE
    }

    override fun onPause() {
        formRoot?.visibility = View.INVISIBLE
        actionDialog?.dismiss()
        actionDialog = null
        super.onPause()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // Commons uses startActivityForResult.
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != UNLOCK_REQUEST) return

        awaitingUnlock = false
        if (resultCode != RESULT_OK) finish()
    }

    private fun canUseForm(): Boolean = formRoot?.visibility == View.VISIBLE &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !appLockManager.isLocked()

    private fun createForm(savedInstanceState: Bundle?) {
        runtime = RelayRuntime.get(this)
        val root = layout.attach()
        val panel = layout.content
        history = RelayHistory(this, palette, ::confirmRetry)
        history.bind(
            panel,
            savedInstanceState?.getBoolean(HISTORY_OPEN) ?: (intent.action == FailureNotifier.ACTION_SHOW_FAILURES),
        )
        test = RelayTestPanel(this, runtime, palette, history, ::canUseForm) { account.dirty }
        account = RelayAccountForm(this, runtime, palette, layout.draftPill, test, ::canUseForm)
        account.bind(panel, savedInstanceState)
        test.bind(panel, savedInstanceState)
        account.refreshCredentials()
        layout.buildAdvancedSection(panel, ::openAdvancedActions)
        RelayViewStyling.applyFontScaleToViewTree(panel, RelayTokens.fontScale(this))
        layout.registerBackGuard(
            needsConfirmation = { canUseForm() && account.dirty },
            saveAndClose = { account.save(closeOnSuccess = true) },
            onDialog = { actionDialog = it },
        )
        formRoot = root
    }

    private fun confirmRetry(row: HistoryRow) {
        if (!canUseForm()) return
        val saved = runtime.settingsRepository.settings.value
        if (account.dirty || !saved.enabled || !saved.canEnableForwarding) {
            Toast.makeText(this, R.string.relay_save_before_retry, Toast.LENGTH_LONG).show()
            return
        }
        actionDialog = RelayDialogs.showAlert(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_retry),
            message = getString(R.string.relay_retry_address, saved.recipientEmail),
            actions = listOf(
                getString(android.R.string.cancel) to {},
                getString(R.string.relay_ux_retry) to {
                    if (canUseForm()) lifecycleScope.launch {
                        val accepted = runtime.retry(row, saved.version)
                        val label = if (accepted) R.string.relay_ux_status_queued else R.string.relay_retry_unavailable
                        Toast.makeText(this@RelaySettingsActivity, label, Toast.LENGTH_SHORT).show()
                    }
                },
            ),
        )
    }

    private fun openAdvancedActions() {
        if (!canUseForm()) return
        if (account.dirty) {
            Toast.makeText(this, R.string.relay_ux_save_before_clear, Toast.LENGTH_SHORT).show()
            return
        }
        actionDialog = RelayDialogs.showActionSheet(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_advanced),
            actionLabel = getString(R.string.relay_ux_clear),
        ) {
            confirmClearCode()
        }
    }

    private fun confirmClearCode() {
        if (!canUseForm()) return
        actionDialog = RelayDialogs.showAlert(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_clear),
            message = getString(R.string.relay_ux_clear_message),
            actions = listOf(
                getString(android.R.string.cancel) to {},
                getString(R.string.relay_ux_confirm_clear) to { account.clearCode() },
            ),
            destructiveIndex = 1,
        )
    }

    private companion object {
        const val UNLOCK_REQUEST = 1012
        const val AWAITING_UNLOCK = "relay-awaiting-unlock"
        const val FORM_STATE = "relay-form-state"
        const val HISTORY_OPEN = "relay-history-open"
    }
}
