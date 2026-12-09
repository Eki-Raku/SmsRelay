package com.raku.smsrelay

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.fossify.messages.R

class RelaySettingsActivity : ComponentActivity() {
    private var testId: String? = null

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(TEST_ID, testId)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = RelayRuntime.get(this)
        val repository = runtime.settingsRepository
        val state = repository.settings.value
        val dao = runtime.database.forwardMessageDao()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = dp(16)
            setPadding(inset, inset, inset, inset)
        }
        val scroll = ScrollView(this).apply { addView(panel) }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)

        fun label(id: Int) = TextView(this).apply { setText(id); panel.addView(this) }
        fun section(id: Int) = label(id).apply {
            textSize = 18f
            setPadding(0, dp(16), 0, dp(4))
        }
        fun field(id: Int, value: String, password: Boolean = false): EditText {
            val caption = label(id)
            return EditText(this).apply {
                this.id = View.generateViewId()
                caption.labelFor = this.id
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or if (password) {
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                } else {
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                }
                if (password) isSaveEnabled = false
                setText(value)
                panel.addView(this)
            }
        }
        fun button(id: Int, action: () -> Unit) = Button(this).apply {
            setText(id)
            setOnClickListener { action() }
            panel.addView(this)
        }

        label(R.string.relay_ux_title).textSize = 24f
        val enabled = CheckBox(this).apply {
            setText(R.string.relay_ux_enable)
            isChecked = state.enabled
            panel.addView(this)
        }
        val sender = field(R.string.relay_ux_sender, state.senderEmail)
        val recipient = field(R.string.relay_ux_recipient, state.recipientEmail)
        val secret = field(R.string.relay_ux_code, "", true)
        fun refreshCodeHint() {
            secret.setHint(if (repository.settings.value.hasAuthorizationCode) {
                R.string.relay_ux_code_saved
            } else R.string.relay_ux_code_new)
        }
        refreshCodeHint()
        val draftStatus = label(R.string.relay_ux_saved).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun isDirty() = SmtpSettingsPolicy.hasUnsavedTestSettings(
            repository.settings.value, enabled.isChecked,
            sender.text.toString(), recipient.text.toString(), secret.text.toString(),
        )
        fun refreshDraft() {
            draftStatus.setText(if (isDirty()) R.string.relay_ux_unsaved else R.string.relay_ux_saved)
        }
        enabled.setOnCheckedChangeListener { _, _ -> refreshDraft() }
        for (input in listOf(sender, recipient, secret)) input.doAfterTextChanged { refreshDraft() }

        lateinit var testFeedback: TextView
        fun save(): Boolean {
            val senderValue = sender.text.toString()
            val recipientValue = recipient.text.toString()
            val secretValue = secret.text.toString()
            if ((enabled.isChecked || senderValue.isNotBlank()) && SmtpConfig.normalizeQqEmail(senderValue) == null) {
                sender.error = getString(R.string.relay_ux_invalid_sender)
                sender.requestFocus()
                return false
            }
            if ((enabled.isChecked || recipientValue.isNotBlank()) && SmtpConfig.normalizeRecipientEmail(recipientValue) == null) {
                recipient.error = getString(R.string.relay_ux_invalid_recipient)
                recipient.requestFocus()
                return false
            }
            if (enabled.isChecked && !repository.settings.value.hasAuthorizationCode && secretValue.isBlank()) {
                secret.error = getString(R.string.relay_ux_missing_code)
                secret.requestFocus()
                return false
            }
            repository.save(enabled.isChecked, senderValue, recipientValue, secretValue)
            secret.text.clear()
            refreshCodeHint()
            refreshDraft()
            if (testFeedback.text == getString(R.string.relay_ux_save_before_test)) {
                testFeedback.setText(R.string.relay_ux_test_hint)
            }
            return true
        }

        button(R.string.relay_ux_save) { save() }
        testFeedback = label(R.string.relay_ux_test_hint).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        var testObserver: Job? = null
        lateinit var testButton: Button
        fun observeTest(id: String) {
            testObserver?.cancel()
            testObserver = lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    dao.observeById(id).distinctUntilChanged().collect { row ->
                        if (row == null) {
                            testFeedback.setText(R.string.relay_ux_test_missing)
                            testButton.isEnabled = true
                        } else {
                            val time = formatTime(row.receivedAtEpochMs)
                            testFeedback.text = getString(R.string.relay_ux_test_status, time, getString(statusLabel(row.status)))
                            testButton.isEnabled = row.status in setOf(ForwardStatus.SENT, ForwardStatus.FAILED, ForwardStatus.FILTERED)
                        }
                    }
                }
            }
        }
        testButton = button(R.string.relay_ux_test) {
            if (isDirty()) {
                testFeedback.setText(R.string.relay_ux_save_before_test)
            } else {
                testButton.isEnabled = false
                testFeedback.setText(R.string.relay_ux_status_queued)
                lifecycleScope.launch {
                    val id = runtime.queueTest()
                    if (id == null) {
                        testFeedback.setText(R.string.relay_ux_test_config)
                        testButton.isEnabled = true
                    } else {
                        testId = id
                        observeTest(id)
                    }
                }
            }
        }
        testId = savedInstanceState?.getString(TEST_ID)
        testId?.let(::observeTest)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!isDirty()) {
                    finish()
                    return
                }
                val dialog = AlertDialog.Builder(this@RelaySettingsActivity)
                    .setTitle(R.string.relay_ux_unsaved)
                    .setMessage(R.string.relay_ux_exit_message)
                    .setNegativeButton(R.string.relay_ux_keep_editing, null)
                    .setNeutralButton(R.string.relay_ux_discard) { _, _ -> finish() }
                    .setPositiveButton(R.string.relay_ux_save, null)
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        dialog.dismiss()
                        if (save()) finish()
                    }
                }
                dialog.show()
            }
        })

        section(R.string.relay_ux_background)
        label(R.string.relay_ux_background_hint)
        panel.addView(CheckBox(this).apply {
            setText(R.string.relay_ux_resident)
            isChecked = state.backgroundResidentEnabled
            setOnCheckedChangeListener { _, value -> runtime.setBackgroundResident(this@RelaySettingsActivity, value) }
        })
        panel.addView(CheckBox(this).apply {
            setText(R.string.relay_ux_autostart)
            isChecked = state.autoStartEnabled
            setOnCheckedChangeListener { _, value -> repository.setAutoStart(value) }
        })

        val advanced = button(R.string.relay_ux_advanced) {
            if (isDirty()) {
                draftStatus.setText(R.string.relay_ux_save_before_clear)
            } else {
                AlertDialog.Builder(this)
                    .setTitle(R.string.relay_ux_advanced)
                    .setItems(arrayOf(getString(R.string.relay_ux_clear))) { _, _ ->
                        AlertDialog.Builder(this)
                            .setTitle(R.string.relay_ux_clear)
                            .setMessage(R.string.relay_ux_clear_message)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.relay_ux_confirm_clear) { _, _ ->
                                repository.clearAuthorizationCode()
                                enabled.isChecked = false
                                refreshCodeHint()
                                refreshDraft()
                                testFeedback.setText(R.string.relay_ux_cleared)
                            }
                            .show()
                    }
                    .show()
            }
        }
        advanced.isAllCaps = false

        section(R.string.relay_ux_history)
        val history = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; panel.addView(this) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dao.observeRecent(25).collect { rows ->
                    history.removeAllViews()
                    if (rows.isEmpty()) {
                        history.addView(TextView(this@RelaySettingsActivity).apply { setText(R.string.relay_ux_empty) })
                    }
                    for (row in rows) {
                        val item = LinearLayout(this@RelaySettingsActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(0, dp(8), 0, dp(8))
                        }
                        val kind = getString(if (row.isTest) R.string.relay_ux_kind_test else R.string.relay_ux_kind_sms)
                        item.addView(TextView(this@RelaySettingsActivity).apply {
                            text = getString(R.string.relay_ux_history_title, kind, row.sender, getString(statusLabel(row.status)))
                        })
                        item.addView(TextView(this@RelaySettingsActivity).apply {
                            text = formatTime(row.receivedAtEpochMs)
                            textSize = 13f
                        })
                        row.lastError?.takeIf(String::isNotBlank)?.let { error ->
                            item.addView(TextView(this@RelaySettingsActivity).apply { text = error })
                        }
                        if (row.status == ForwardStatus.FAILED) {
                            item.addView(Button(this@RelaySettingsActivity).apply {
                                setText(R.string.relay_ux_retry)
                                setOnClickListener {
                                    isEnabled = false
                                    lifecycleScope.launch {
                                        try { runtime.retry(row.id) } finally { isEnabled = true }
                                    }
                                }
                            })
                        }
                        history.addView(item)
                    }
                }
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun formatTime(epochMs: Long): String {
        val date = Date(epochMs)
        val day = android.text.format.DateFormat.getDateFormat(this).format(date)
        val time = android.text.format.DateFormat.getTimeFormat(this).format(date)
        return "$day $time"
    }

    private fun statusLabel(status: String): Int = when (status) {
        ForwardStatus.PENDING -> R.string.relay_ux_status_queued
        ForwardStatus.SENDING -> R.string.relay_ux_status_sending
        ForwardStatus.SENT -> R.string.relay_ux_status_sent
        ForwardStatus.RETRY -> R.string.relay_ux_status_retry
        ForwardStatus.FAILED -> R.string.relay_ux_status_failed
        ForwardStatus.FILTERED -> R.string.relay_ux_status_filtered
        else -> R.string.relay_ux_status_unknown
    }

    private companion object {
        const val TEST_ID = "relay-test-id"
    }
}
