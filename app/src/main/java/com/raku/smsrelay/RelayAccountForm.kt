package com.raku.smsrelay

import android.content.ContextWrapper
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.raku.smsrelay.data.canEnableForwarding
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.ui.RelayButton
import com.raku.smsrelay.ui.RelayButtonStyle
import com.raku.smsrelay.ui.RelayFieldHolder
import com.raku.smsrelay.ui.RelayFormValidation
import com.raku.smsrelay.ui.RelayPalette
import com.raku.smsrelay.ui.RelaySwitchView
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayUi
import com.raku.smsrelay.ui.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.fossify.messages.R

internal class RelayAccountForm(
    private val activity: ComponentActivity,
    private val runtime: RelayRuntime,
    private val palette: RelayPalette,
    private val draftPill: TextView,
    private val test: RelayTestPanel,
    private val canUseForm: () -> Boolean,
) : ContextWrapper(activity) {
    private var settingsOperation: Job? = null
    private var reenterCode = false
    private lateinit var enabledSwitch: RelaySwitchView
    private lateinit var selfDelivery: RelaySwitchView
    private var draftSender: String? = null
    private lateinit var senderField: RelayFieldHolder
    private lateinit var recipientField: RelayFieldHolder
    private lateinit var secretField: RelayFieldHolder
    private lateinit var codeSwitch: RelaySwitchView

    val savedState: Bundle
        get() = Bundle().apply {
            putBoolean(CODES_DRAFT, codeSwitch.isChecked)
            putString(SENDER_DRAFT, senderField.editText.text.toString())
            putString(RECIPIENT_DRAFT, recipientField.editText.text.toString())
            putBoolean(ENABLED_DRAFT, enabledSwitch.isChecked)
            putBoolean(SELF_DRAFT, selfDelivery.isChecked)
            putBoolean(REENTER_CODE, reenterCode || secretField.editText.text.isNotBlank())
        }

    fun bind(panel: LinearLayout, savedInstanceState: Bundle?) {
        val state = runtime.settingsRepository.settings.value
        panel.addView(RelayUi.createSectionHeader(this, palette, R.string.relay_mail_account))
        val mailCard = RelayUi.createInsetCard(this, palette)
        enabledSwitch = RelayUi.addSwitchRow(
            this,
            mailCard,
            palette,
            R.string.relay_ux_enable,
            savedInstanceState?.getBoolean(ENABLED_DRAFT, state.enabled) ?: state.enabled,
        ) {
            refreshDraft()
        }
        mailCard.addView(RelayUi.createInsetDivider(this, palette))
        bindScope(mailCard, savedInstanceState?.getBoolean(CODES_DRAFT, state.forwardCodes) ?: state.forwardCodes)
        selfDelivery = RelayUi.addSwitchRow(
            this, mailCard, palette, R.string.relay_self_delivery,
            savedInstanceState?.getBoolean(SELF_DRAFT, SmtpSettingsPolicy.useSelfDelivery(state))
                ?: SmtpSettingsPolicy.useSelfDelivery(state),
        ) {
            renderDeliveryMode()
            refreshAddress()
        }
        senderField = RelayUi.createInputBlock(
            this,
            mailCard,
            palette,
            R.string.relay_ux_sender,
            savedInstanceState?.getString(SENDER_DRAFT) ?: state.senderEmail,
            password = false,
            onTextChanged = ::refreshAddress,
        )
        recipientField = RelayUi.createInputBlock(
            this,
            mailCard,
            palette,
            R.string.relay_ux_recipient,
            savedInstanceState?.getString(RECIPIENT_DRAFT) ?: state.recipientEmail,
            password = false,
            onTextChanged = ::refreshAddress,
        )
        secretField = RelayUi.createInputBlock(
            this,
            mailCard,
            palette,
            R.string.relay_ux_code,
            "",
            password = true,
            onTextChanged = ::refreshDraft,
        )
        panel.addView(mailCard)

        reenterCode = savedInstanceState?.getBoolean(REENTER_CODE) == true
        renderDeliveryMode()
        draftSender = SmtpConfig.normalizeQqEmail(effectiveSender())
        refreshCodeHint()
        if (reenterCode) secretField.editText.setHint(R.string.relay_credential_reenter)
        refreshDraft()

        val saveBtn = RelayButton(this, RelayButtonStyle.PROMINENT, palette).apply {
            setText(R.string.relay_ux_save)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_LG_DP)
            }
            setOnClickListener { save() }
        }
        panel.addView(saveBtn)

    }

    private fun bindScope(mailCard: LinearLayout, codes: Boolean) {
        val scopeHint = TextView(this).apply {
            setText(R.string.relay_forward_scope)
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            val inset = dp(RelayTokens.SPACE_LG_DP)
            setPadding(inset, 0, inset, dp(RelayTokens.SPACE_MD_DP))
        }
        fun updateScope(includeCodes: Boolean) {
            scopeHint.setText(if (includeCodes) R.string.relay_forward_scope else R.string.relay_filter_scope)
        }
        codeSwitch = RelayUi.addSwitchRow(this, mailCard, palette, R.string.relay_codes, codes) {
            updateScope(it)
            refreshDraft()
        }
        updateScope(codes)
        mailCard.addView(scopeHint)
        mailCard.addView(RelayUi.createInsetDivider(this, palette))
    }

    fun refreshCredentials() {
        val savedEnabled = runtime.settingsRepository.settings.value.enabled
        val restoredEnabled = enabledSwitch.isChecked
        activity.lifecycleScope.launch {
            try {
                val config = runtime.settingsRepository.current()
                if (!config.credentialUnavailable) {
                    val unchanged = restoredEnabled == savedEnabled && enabledSwitch.isChecked == restoredEnabled
                    if (!config.enabled && unchanged) {
                        enabledSwitch.setChecked(false, animate = false, notify = false)
                    }
                    if (!reenterCode) refreshCodeHint()
                    refreshDraft()
                } else {
                    test.credentialUnavailable()
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                test.credentialUnavailable()
            }
        }
    }

    private fun effectiveSender() = SmtpSettingsPolicy.senderForDelivery(
        selfDelivery.isChecked, senderField.editText.text.toString(), recipientField.editText.text.toString(),
    )

    private fun renderDeliveryMode() {
        val self = selfDelivery.isChecked
        senderField.block.visibility = if (self) View.GONE else View.VISIBLE
        recipientField.caption.setText(if (self) R.string.relay_self_mailbox else R.string.relay_ux_recipient)
        senderField.clearError(palette)
        recipientField.clearError(palette)
    }

    private fun refreshAddress() {
        val sender = SmtpConfig.normalizeQqEmail(effectiveSender())
        if (sender != draftSender) {
            draftSender = sender
            secretField.editText.text.clear()
            secretField.clearError(palette)
            reenterCode = false
            refreshCodeHint()
        }
        refreshDraft()
    }

    private fun refreshCodeHint() {
        val saved = runtime.settingsRepository.settings.value
        secretField.editText.setHint(when {
            SmtpSettingsPolicy.canReuseCode(saved, effectiveSender()) -> R.string.relay_ux_code_saved
            saved.hasAuthorizationCode -> R.string.relay_changed_sender
            else -> R.string.relay_ux_code_new
        })
    }

    val dirty: Boolean
        get() {
            val state = runtime.settingsRepository.settings.value
            if (reenterCode || codeSwitch.isChecked != state.forwardCodes) return true
            return SmtpSettingsPolicy.hasUnsavedTestSettings(
                state,
                enabledSwitch.isChecked,
                effectiveSender(),
                recipientField.editText.text.toString(),
                secretField.editText.text.toString(),
            )
        }

    private fun refreshDraft() {
        val dirty = this.dirty
        val configured = runtime.settingsRepository.settings.value.canEnableForwarding
        val label = when {
            dirty -> R.string.relay_ux_unsaved
            !configured -> R.string.relay_unconfigured
            else -> R.string.relay_ux_saved
        }
        val color = when {
            dirty -> palette.warning
            !configured -> palette.neutral
            else -> palette.success
        }
        RelayUi.styleStatusPill(draftPill, getString(label), color)
    }

    fun save(closeOnSuccess: Boolean = false) {
        if (!canUseForm() || settingsOperation?.isActive == true) return
        val senderValue = effectiveSender()
        val recipientValue = recipientField.editText.text.toString()
        val secretValue = secretField.editText.text.toString()
        val enabled = enabledSwitch.isChecked

        val saved = runtime.settingsRepository.settings.value
        val validation = RelayFormValidation(palette, senderField, recipientField, secretField)
        if (!validation.valid(saved, enabled, selfDelivery.isChecked, reenterCode)) return
        settingsOperation = activity.lifecycleScope.launch {
            try {
                runtime.settingsRepository.save(enabled, senderValue, recipientValue, secretValue, codeSwitch.isChecked)
                runtime.maintainQueue()
                reenterCode = false
                if (selfDelivery.isChecked && effectiveSender() == senderValue) {
                    senderField.editText.setText(senderValue)
                }
                test.saved(runtime.settingsRepository.settings.value.version != saved.version)
                if (secretField.editText.text.toString() == secretValue) secretField.editText.text.clear()
                refreshCodeHint()
                refreshDraft()
                if (closeOnSuccess && !dirty) activity.finish()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                secretField.showError(palette, getString(R.string.relay_settings_write_failed))
            }
        }
    }

    fun clearCode() {
        if (!canUseForm() || settingsOperation?.isActive == true) return
        settingsOperation = activity.lifecycleScope.launch {
            try {
                runtime.settingsRepository.clearAuthorizationCode()
                runtime.maintainQueue()
                enabledSwitch.setChecked(false, animate = true, notify = false)
                refreshCodeHint()
                refreshDraft()
                test.reset(R.string.relay_ux_cleared)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                secretField.showError(palette, getString(R.string.relay_settings_write_failed))
            }
        }
    }

    private companion object {
        const val SENDER_DRAFT = "relay-sender-draft"
        const val RECIPIENT_DRAFT = "relay-recipient-draft"
        const val ENABLED_DRAFT = "relay-enabled-draft"
        const val SELF_DRAFT = "relay-self-draft"
        const val REENTER_CODE = "relay-reenter-code"
        const val CODES_DRAFT = "relay-codes-draft"
    }
}
