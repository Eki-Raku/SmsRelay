package com.raku.smsrelay.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerParameters
import com.raku.smsrelay.RelayRuntime
import com.raku.smsrelay.data.ForwardMessageDao
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.sms.SensitiveSms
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
            NotificationChannel(channel, applicationContext.getString(R.string.relay_service_channel), NotificationManager.IMPORTANCE_LOW)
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
        val dao = runtime.database.forwardMessageDao()
        dao.maintain(System.currentTimeMillis(), runtime.settingsRepository.settings.value.version)
        val message = dao.getById(messageId) ?: return Result.success()
        if (message.generation != generation) return Result.success()
        if (message.status == ForwardStatus.SENDING) {
            // A previous run may already have submitted this Message-ID.
            dao.finishAttempt(messageId, generation, ForwardStatus.UNKNOWN, "SMTP_UNKNOWN")
            runtime.failureNotifier.show(messageId)
            return Result.success()
        }
        if (message.status !in setOf(ForwardStatus.PENDING, ForwardStatus.RETRY)) return Result.success()

        return forwardWithPrivacyCheck(dao, message) { deliver(runtime, dao, message) }
    }

    private suspend fun deliver(runtime: RelayRuntime, dao: ForwardMessageDao, message: ForwardMessageEntity): Result {
        val messageId = message.id
        val generation = message.generation
        val config = runtime.settingsRepository.current()
        if (config.credentialUnavailable && config.version == message.configVersion && config.enabled) {
            return Result.retry()
        }
        if (dao.claim(messageId, generation) != 1) return Result.success()

        val configurationError = SmtpSettingsPolicy.configurationError(config)
        val result = when {
            config.version != message.configVersion || !config.enabled -> MailSendResult.Invalidated
            configurationError != null -> MailSendResult.PermanentFailure(configurationError)
            else -> try {
                withContext(Dispatchers.IO) {
                    runtime.smtpMailClient.send(config, message) {
                        runtime.settingsRepository.maySubmit(message.configVersion)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                MailSendResult.Unknown("SMTP_UNKNOWN")
            }
        }

        val (status, reason) = when (result) {
            MailSendResult.Success -> ForwardStatus.SENT to null
            MailSendResult.Invalidated -> ForwardStatus.INVALIDATED to null
            is MailSendResult.Unknown -> ForwardStatus.UNKNOWN to result.reason
            is MailSendResult.PermanentFailure -> ForwardStatus.FAILED to result.reason
            is MailSendResult.Retryable -> {
                val next = if (message.attempts + 1 >= MAX_ATTEMPTS) ForwardStatus.FAILED else ForwardStatus.RETRY
                next to result.reason
            }
        }
        // A configuration change can happen after SMTP submission. Preserve the actual outcome.
        val finalStatus = if (status in setOf(ForwardStatus.RETRY, ForwardStatus.FAILED) &&
            !runtime.settingsRepository.maySubmit(message.configVersion)) ForwardStatus.INVALIDATED else status
        dao.finishAttempt(messageId, generation, finalStatus, reason, System.currentTimeMillis().takeIf {
            finalStatus == ForwardStatus.SENT
        })
        if (finalStatus == ForwardStatus.INVALIDATED) {
            dao.invalidateOlder(runtime.settingsRepository.settings.value.version)
        }
        if (finalStatus in setOf(ForwardStatus.FAILED, ForwardStatus.UNKNOWN)) runtime.failureNotifier.show(messageId)
        return if (finalStatus == ForwardStatus.RETRY) Result.retry() else Result.success()
    }

    companion object {
        const val KEY_MESSAGE_ID = "message-id"
        const val KEY_GENERATION = "generation"
        private const val MAX_ATTEMPTS = 8
    }
}

internal suspend fun forwardWithPrivacyCheck(
    dao: ForwardMessageDao,
    message: ForwardMessageEntity,
    deliver: suspend () -> Result,
): Result {
    if (message.isTest || !SensitiveSms.isSensitive(message.body)) return deliver()

    // A message queued by an older app version can match the current policy.
    if (dao.claim(message.id, message.generation) == 1) {
        dao.finishAttempt(message.id, message.generation, ForwardStatus.FILTERED, "SENSITIVE")
    }
    return Result.success()
}
