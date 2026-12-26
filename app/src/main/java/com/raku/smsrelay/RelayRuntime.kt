package com.raku.smsrelay

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import com.raku.smsrelay.data.AppDatabase
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardRetention
import com.raku.smsrelay.data.HistoryRow
import com.raku.smsrelay.data.canEnableForwarding
import com.raku.smsrelay.data.SettingsRepository
import com.raku.smsrelay.mail.SmtpMailClient
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.receiver.ForwardIngress
import com.raku.smsrelay.receiver.SmsParser
import com.raku.smsrelay.role.SmsRoleManager
import com.raku.smsrelay.worker.FailureNotifier
import com.raku.smsrelay.worker.ForwardScheduler
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.fossify.messages.R

class RelayRuntime private constructor(context: Context) {
    val database = AppDatabase.create(context)
    val settingsRepository = SettingsRepository(context)
    val scheduler = ForwardScheduler(context)
    val smsRoleManager = SmsRoleManager(context)
    val smtpMailClient = SmtpMailClient()
    val failureNotifier = FailureNotifier(context)
    internal val forwardIngress = ForwardIngress(settingsRepository, database.forwardMessageDao(), scheduler)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao get() = database.forwardMessageDao()

    fun startQueueRecovery() {
        scope.launch {
            try {
                scheduler.ensureRecoveryScheduled()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Periodic forward recovery could not be scheduled")
            }
            try {
                recoverQueue()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Forward recovery deferred")
            }
        }
    }

    suspend fun recoverQueue() {
        maintainQueue()
        dao.listQueued().forEach { scheduler.enqueue(it.id, it.generation) }
    }

    suspend fun maintainQueue() {
        dao.maintain(System.currentTimeMillis(), settingsRepository.settings.value)
    }

    suspend fun retry(row: HistoryRow, confirmedVersion: Long): Boolean {
        val settings = settingsRepository.settings.value
        if (!settings.enabled || !settings.canEnableForwarding || settings.version != confirmedVersion) return false
        val cutoff = System.currentTimeMillis() - ForwardRetention.PAYLOAD_MS
        if (dao.resetForRetry(row.id, row.generation, settings.version, settings.retainFrom, cutoff) != 1) {
            maintainQueue()
            return false
        }
        database.historyDao().getById(row.id)?.let { enqueueOrRecover(it) }
        return true
    }

    suspend fun queueTest(context: Context): String? {
        val config = settingsRepository.current()
        if (SmtpSettingsPolicy.configurationError(config) != null) return null
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val message = ForwardMessageEntity(
            id = id,
            dedupeKey = id,
            sender = context.getString(R.string.relay_test_sender),
            body = context.getString(R.string.relay_test_body),
            receivedAtEpochMs = now,
            subscriptionId = null,
            simLabel = null,
            isTest = true,
            configVersion = config.version,
        )
        if (dao.insert(message) == -1L) return null
        enqueueOrRecover(message)
        return message.id
    }

    private suspend fun enqueueOrRecover(message: ForwardMessageEntity) {
        try {
            scheduler.enqueue(message.id, message.generation)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            startQueueRecovery()
        }
    }

    companion object {
        @Volatile
        private var instance: RelayRuntime? = null

        fun get(context: Context): RelayRuntime = instance ?: synchronized(this) {
            instance ?: RelayRuntime(context.applicationContext).also { instance = it }
        }

        // Invoked while Fossify still owns the asynchronous SMS_DELIVER broadcast.
        fun acceptDeliveredSms(context: Context, intent: Intent, parts: Array<SmsMessage>, providerSaved: Boolean) {
            if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
            try {
                val relay = get(context)
                val parsed = SmsParser.parse(context, intent, parts) ?: return
                runBlocking {
                    if (providerSaved) relay.forwardIngress.accept(parsed)
                    else relay.forwardIngress.recordLocalInsertFailure(parsed)
                }
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Could not enqueue incoming SMS")
            }
        }
    }
}
