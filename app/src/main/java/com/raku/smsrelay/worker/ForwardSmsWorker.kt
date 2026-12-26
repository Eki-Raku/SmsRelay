package com.raku.smsrelay.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.raku.smsrelay.RelayRuntime
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardPolicy
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.data.SmtpRuntimeConfig
import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.messages.R

class ForwardSmsWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val channel = "relay-forward-work"
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                channel,
                applicationContext.getString(R.string.relay_service_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val notice = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(R.drawable.ic_stat_sms)
            .setContentTitle(applicationContext.getString(R.string.relay_ux_status_sending))
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        // Only WorkManager's API 26–30 compatibility path uses this notification.
        return ForegroundInfo(id.hashCode(), notice)
    }

    override suspend fun doWork(): Result {
        val messageId = inputData.getString(KEY_MESSAGE_ID) ?: return Result.failure()
        val generation = inputData.getInt(KEY_GENERATION, 0)
        val runtime = RelayRuntime.get(applicationContext)
        runtime.maintainQueue()
        val message = runtime.database.historyDao().getById(messageId) ?: return Result.success()
        if (message.generation != generation) return Result.success()
        return when (message.status) {
            ForwardStatus.SENDING -> {
                // A previous run may already have submitted this Message-ID.
                runtime.database.forwardMessageDao().finishAttempt(
                    messageId, generation, ForwardStatus.UNKNOWN, "SMTP_UNKNOWN",
                )
                runtime.failureNotifier.show(messageId)
                Result.success()
            }
            ForwardStatus.PENDING, ForwardStatus.RETRY -> processQueued(runtime, message)
            else -> Result.success()
        }
    }

    private suspend fun processQueued(runtime: RelayRuntime, message: ForwardMessageEntity): Result {
        val messageId = message.id
        val generation = message.generation
        val dao = runtime.database.forwardMessageDao()
        val config = runtime.settingsRepository.current()
        if (config.credentialUnavailable && config.version == message.configVersion && config.enabled) {
            return Result.retry()
        }
        if (dao.claim(messageId, generation) != 1) return Result.success()

        val result = deliver(runtime, message, config)
        val (status, reason) = ForwardPolicy.outcome(result, message, runtime.settingsRepository.settings.value)
        val sentAt = System.currentTimeMillis().takeIf { status == ForwardStatus.SENT }
        dao.finishAttempt(messageId, generation, status, reason, sentAt)
        if (status in setOf(ForwardStatus.FAILED, ForwardStatus.UNKNOWN)) runtime.failureNotifier.show(messageId)
        return if (status == ForwardStatus.RETRY) Result.retry() else Result.success()
    }

    private suspend fun deliver(
        runtime: RelayRuntime,
        message: ForwardMessageEntity,
        config: SmtpRuntimeConfig,
    ): MailSendResult {
        val settings = runtime.settingsRepository
        if (config.version != message.configVersion || !settings.maySubmit(message)) return MailSendResult.Invalidated
        SmtpSettingsPolicy.configurationError(config)?.let { return MailSendResult.PermanentFailure(it) }
        return try {
            withContext(Dispatchers.IO) {
                runtime.smtpMailClient.send(config, message) { settings.maySubmit(message) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            MailSendResult.Unknown("SMTP_UNKNOWN")
        }
    }

    companion object {
        const val KEY_MESSAGE_ID = "message-id"
        const val KEY_GENERATION = "generation"
    }
}
