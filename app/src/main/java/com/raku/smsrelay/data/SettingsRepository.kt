package com.raku.smsrelay.data

import android.content.Context
import android.content.SharedPreferences
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.security.SecureCredentialStore
import com.raku.smsrelay.security.CredentialRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SmtpSettings(
    val enabled: Boolean,
    val senderEmail: String,
    val recipientEmail: String,
    val hasAuthorizationCode: Boolean,
    val version: Long = 1,
    val forwardCodes: Boolean = true,
    val retainFrom: Long = 1,
) {
    // A route revision is independent of the randomized Keystore ciphertext.
    fun withRoute(active: Boolean, sender: String, recipient: String, codes: Boolean): SmtpSettings {
        val changed = enabled != active || senderEmail != sender || recipientEmail != recipient
        val revision = if (changed) version + 1 else version
        return copy(
            enabled = active,
            senderEmail = sender,
            recipientEmail = recipient,
            forwardCodes = codes,
            version = revision,
            retainFrom = if (enabled && active) retainFrom else revision,
        )
    }
}

val SmtpSettings.canEnableForwarding: Boolean
    get() = SmtpConfig.normalizeQqEmail(senderEmail) != null &&
        SmtpConfig.normalizeRecipientEmail(recipientEmail) != null &&
        hasAuthorizationCode

data class SmtpRuntimeConfig(
    val enabled: Boolean,
    val senderEmail: String,
    val recipientEmail: String,
    val authorizationCode: String,
    val version: Long = 1,
    val credentialUnavailable: Boolean = false,
)

class SettingsRepository(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val credentialStore = SecureCredentialStore(context)

    private val mutableSettings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SmtpSettings> = mutableSettings.asStateFlow()

    private val lock = Any()

    private fun encryptedPayload(): String? =
        if (preferences.getBoolean(KEY_CREDENTIAL_MIGRATED, false)) preferences.getString(KEY_CREDENTIAL, null)
        else credentialStore.legacyPayload

    suspend fun current(): SmtpRuntimeConfig = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = mutableSettings.value
            val credential = credentialStore.read(encryptedPayload())
            if (credential == CredentialRead.Damaged) {
                updateConfiguration(false, current.senderEmail, current.recipientEmail, null)
            }
            SmtpRuntimeConfig(
                enabled = mutableSettings.value.enabled,
                senderEmail = current.senderEmail,
                recipientEmail = current.recipientEmail,
                authorizationCode = (credential as? CredentialRead.Available)?.value.orEmpty(),
                version = mutableSettings.value.version,
                credentialUnavailable = credential == CredentialRead.TemporarilyUnavailable,
            )
        }
    }

    suspend fun save(
        enabled: Boolean,
        senderEmail: String,
        recipientEmail: String,
        newAuthorizationCode: String?,
        forwardCodes: Boolean,
    ) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val sender = SmtpConfig.normalizeQqEmail(senderEmail).orEmpty()
            val recipient = SmtpConfig.normalizeRecipientEmail(recipientEmail).orEmpty()
            require(senderEmail.isBlank() || sender.isNotEmpty())
            require(recipientEmail.isBlank() || recipient.isNotEmpty())
            val payload = SmtpSettingsPolicy.authorizationCodeUpdate(newAuthorizationCode.orEmpty())
                ?.let(credentialStore::encrypt)
                ?: if (SmtpSettingsPolicy.canReuseCode(mutableSettings.value, sender)) encryptedPayload() else null
            check(!enabled || (sender.isNotBlank() && recipient.isNotBlank() && payload != null))
            updateConfiguration(enabled, sender, recipient, payload, forwardCodes)
        }
    }

    suspend fun clearAuthorizationCode() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = mutableSettings.value
            updateConfiguration(false, current.senderEmail, current.recipientEmail, null)
        }
    }

    private fun updateConfiguration(
        enabled: Boolean,
        sender: String,
        recipient: String,
        payload: String?,
        codes: Boolean = mutableSettings.value.forwardCodes,
    ) {
        val old = mutableSettings.value
        val next = old.withRoute(enabled, sender, recipient, codes)
        val beforePayload = preferences.getString(KEY_CREDENTIAL, null)
        val beforeMigrated = preferences.getBoolean(KEY_CREDENTIAL_MIGRATED, false)
        if (!preferences.edit().writeConfiguration(next, true, payload).commit()) {
            // A failed disk commit still changes the process cache.
            val rollback = preferences.edit().writeConfiguration(old, beforeMigrated, beforePayload)
            check(rollback.commit()) { "Could not restore SMTP settings after a failed write" }
            error("Unable to persist SMTP settings")
        }
        mutableSettings.value = loadSettings()
        runCatching { if (credentialStore.legacyPayload != null) credentialStore.clearLegacy() }
    }

    private fun SharedPreferences.Editor.writeConfiguration(
        settings: SmtpSettings,
        migrated: Boolean,
        payload: String?,
    ) = putBoolean(KEY_ENABLED, settings.enabled)
        .putBoolean(KEY_FORWARD_CODES, settings.forwardCodes)
        .putLong(KEY_RETAIN_FROM, settings.retainFrom)
        .putString(KEY_SENDER_EMAIL, settings.senderEmail)
        .putString(KEY_RECIPIENT_EMAIL, settings.recipientEmail)
        .putLong(KEY_VERSION, settings.version)
        .putBoolean(KEY_CREDENTIAL_MIGRATED, migrated)
        .putString(KEY_CREDENTIAL, payload)

    fun maySubmit(message: ForwardMessageEntity): Boolean = synchronized(lock) {
        val settings = mutableSettings.value
        settings.enabled && settings.version == message.configVersion && !settings.filters(message)
    }

    private fun loadSettings(): SmtpSettings {
        val legacyEmail = preferences.getString(KEY_LEGACY_EMAIL, "").orEmpty()
        return SmtpSettings(
            enabled = preferences.getBoolean(KEY_ENABLED, false),
            senderEmail = preferences.getString(KEY_SENDER_EMAIL, null) ?: legacyEmail,
            recipientEmail = preferences.getString(KEY_RECIPIENT_EMAIL, null) ?: legacyEmail,
            hasAuthorizationCode = encryptedPayload() != null,
            version = preferences.getLong(KEY_VERSION, 1),
            forwardCodes = preferences.getBoolean(KEY_FORWARD_CODES, true),
            retainFrom = preferences.getLong(KEY_RETAIN_FROM, preferences.getLong(KEY_VERSION, 1)),
        )
    }

    private companion object {
        const val PREFERENCES_NAME = "smtp-settings-v1"
        const val KEY_FORWARD_CODES = "forward-verification-codes"
        const val KEY_RETAIN_FROM = "retained-route-minimum"
        const val KEY_VERSION = "forwarding-version"
        const val KEY_CREDENTIAL = "encrypted-smtp-authorization-code"
        const val KEY_CREDENTIAL_MIGRATED = "credential-migrated"
        const val KEY_ENABLED = "forwarding-enabled"
        const val KEY_LEGACY_EMAIL = "smtp-email"
        const val KEY_SENDER_EMAIL = "smtp-sender-email"
        const val KEY_RECIPIENT_EMAIL = "smtp-recipient-email"
    }
}
