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
    val autoStartEnabled: Boolean,
    val backgroundResidentEnabled: Boolean,
    val version: Long = 1,
)

internal fun SmtpSettings.shouldStartResident(fromBoot: Boolean): Boolean =
    backgroundResidentEnabled && (!fromBoot || autoStartEnabled)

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
    ) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val sender = SmtpConfig.normalizeQqEmail(senderEmail).orEmpty()
            val recipient = SmtpConfig.normalizeRecipientEmail(recipientEmail).orEmpty()
            val payload = SmtpSettingsPolicy.authorizationCodeUpdate(newAuthorizationCode.orEmpty())
                ?.let(credentialStore::encrypt) ?: encryptedPayload()
            check(!enabled || (sender.isNotBlank() && recipient.isNotBlank() && payload != null))
            updateConfiguration(enabled, sender, recipient, payload)
        }
    }

    suspend fun clearAuthorizationCode() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = mutableSettings.value
            updateConfiguration(false, current.senderEmail, current.recipientEmail, null)
        }
    }

    private fun updateConfiguration(enabled: Boolean, sender: String, recipient: String, payload: String?) {
        val old = mutableSettings.value
        val changed = old.enabled != enabled || old.senderEmail != sender ||
            old.recipientEmail != recipient || encryptedPayload() != payload
        val beforePayload = preferences.getString(KEY_CREDENTIAL, null)
        val beforeMigrated = preferences.getBoolean(KEY_CREDENTIAL_MIGRATED, false)
        val commit = preferences.edit().writeConfiguration(
            enabled, sender, recipient, if (changed) old.version + 1 else old.version, true, payload,
        ).commit()
        if (!commit) {
            // SharedPreferences updates its process cache even when the disk commit fails.
            preferences.edit().writeConfiguration(
                old.enabled, old.senderEmail, old.recipientEmail, old.version, beforeMigrated, beforePayload,
            ).commit()
            error("Unable to persist SMTP settings")
        }
        mutableSettings.value = loadSettings()
        runCatching { if (credentialStore.legacyPayload != null) credentialStore.clearLegacy() }
    }

    private fun SharedPreferences.Editor.writeConfiguration(
        enabled: Boolean, sender: String, recipient: String, version: Long, migrated: Boolean, payload: String?,
    ) = putBoolean(KEY_ENABLED, enabled)
        .putString(KEY_SENDER_EMAIL, sender)
        .putString(KEY_RECIPIENT_EMAIL, recipient)
        .putLong(KEY_VERSION, version)
        .putBoolean(KEY_CREDENTIAL_MIGRATED, migrated)
        .putString(KEY_CREDENTIAL, payload)

    fun maySubmit(version: Long): Boolean = synchronized(lock) {
        val settings = mutableSettings.value
        settings.enabled && settings.version == version
    }

    suspend fun setAutoStart(enabled: Boolean) = setBackgroundOption(KEY_AUTO_START, enabled)

    suspend fun setBackgroundResident(enabled: Boolean) = setBackgroundOption(KEY_BACKGROUND_RESIDENT, enabled)

    private suspend fun setBackgroundOption(key: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(preferences.edit().putBoolean(key, enabled).commit())
            mutableSettings.value = loadSettings()
        }
    }

    private fun loadSettings(): SmtpSettings {
        val legacyEmail = preferences.getString(KEY_LEGACY_EMAIL, "").orEmpty()
        return SmtpSettings(
            enabled = preferences.getBoolean(KEY_ENABLED, false),
            senderEmail = preferences.getString(KEY_SENDER_EMAIL, null) ?: legacyEmail,
            recipientEmail = preferences.getString(KEY_RECIPIENT_EMAIL, null) ?: legacyEmail,
            hasAuthorizationCode = encryptedPayload() != null,
            autoStartEnabled = preferences.getBoolean(KEY_AUTO_START, true),
            backgroundResidentEnabled = preferences.getBoolean(KEY_BACKGROUND_RESIDENT, true),
            version = preferences.getLong(KEY_VERSION, 1),
        )
    }

    private companion object {
        const val PREFERENCES_NAME = "smtp-settings-v1"
        const val KEY_VERSION = "forwarding-version"
        const val KEY_CREDENTIAL = "encrypted-smtp-authorization-code"
        const val KEY_CREDENTIAL_MIGRATED = "credential-migrated"
        const val KEY_ENABLED = "forwarding-enabled"
        const val KEY_LEGACY_EMAIL = "smtp-email"
        const val KEY_SENDER_EMAIL = "smtp-sender-email"
        const val KEY_RECIPIENT_EMAIL = "smtp-recipient-email"
        const val KEY_AUTO_START = "auto-start-enabled"
        const val KEY_BACKGROUND_RESIDENT = "background-resident-enabled"
    }
}
