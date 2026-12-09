package com.raku.smsrelay

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import com.raku.smsrelay.data.AppDatabase
import com.raku.smsrelay.data.DedupeKey
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.SettingsRepository
import com.raku.smsrelay.mail.SmtpMailClient
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.receiver.ForwardIngress
import com.raku.smsrelay.receiver.SmsParser
import com.raku.smsrelay.role.SmsRoleManager
import com.raku.smsrelay.service.RelayForegroundService
import com.raku.smsrelay.worker.FailureNotifier
import com.raku.smsrelay.worker.ForwardScheduler
import java.util.UUID
import kotlinx.coroutines.runBlocking

class RelayRuntime private constructor(context: Context) {
    val database = AppDatabase.create(context)
    val settingsRepository = SettingsRepository(context)
    val scheduler = ForwardScheduler(context)
    val smsRoleManager = SmsRoleManager(context)
    val smtpMailClient = SmtpMailClient()
    val failureNotifier = FailureNotifier(context)
    internal val forwardIngress = ForwardIngress(settingsRepository, database.forwardMessageDao(), scheduler)

    suspend fun retry(messageId: String) {
        if (database.forwardMessageDao().resetForRetry(messageId) == 1) {
            scheduler.enqueue(messageId, retry = true)
        }
    }

    suspend fun queueTest(): String? {
        if (SmtpSettingsPolicy.configurationError(settingsRepository.current()) != null) return null
        val now = System.currentTimeMillis()
        val message = ForwardMessageEntity(
            id = UUID.randomUUID().toString(),
            dedupeKey = DedupeKey.create("短信信使", now, "这是一条链路测试消息。", null),
            sender = "短信信使",
            body = "这是一条链路测试消息。如果你在 QQ 邮箱里看到它，说明 Android 到 QQ SMTP 的链路工作正常。",
            receivedAtEpochMs = now,
            subscriptionId = null,
            simLabel = "测试",
            isTest = true,
        )
        if (database.forwardMessageDao().insert(message) == -1L) return null
        scheduler.enqueue(message.id)
        return message.id
    }

    fun setBackgroundResident(context: Context, enabled: Boolean) {
        settingsRepository.setBackgroundResident(enabled)
        if (enabled) RelayForegroundService.start(context) else RelayForegroundService.stop(context)
    }

    companion object {
        @Volatile
        private var instance: RelayRuntime? = null

        fun get(context: Context): RelayRuntime = instance ?: synchronized(this) {
            instance ?: RelayRuntime(context.applicationContext).also { instance = it }
        }

        fun onAppStart(context: Context) {
            if (get(context).settingsRepository.settings.value.backgroundResidentEnabled) {
                runCatching { RelayForegroundService.start(context) }
            }
        }

        // Invoked while Fossify still owns the asynchronous SMS_DELIVER broadcast.
        fun acceptDeliveredSms(context: Context, intent: Intent, parts: Array<SmsMessage>) {
            if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
            try {
                val relay = get(context)
                if (!relay.settingsRepository.settings.value.enabled) return
                val parsed = SmsParser.parse(intent, parts) ?: return
                runBlocking { relay.forwardIngress.accept(parsed) }
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Could not enqueue incoming SMS")
            }
        }
    }
}
