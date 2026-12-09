package com.raku.smsrelay.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.raku.smsrelay.RelayRuntime
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ForwardSmsWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val messageId = inputData.getString(KEY_MESSAGE_ID) ?: return Result.failure()
        val container = RelayRuntime.get(applicationContext)
        val dao = container.database.forwardMessageDao()
        val message = dao.getById(messageId) ?: return Result.success()
        if (message.status == ForwardStatus.SENT || message.status == ForwardStatus.FILTERED) return Result.success()

        if (sensitiveMessage.containsMatchIn(message.body)) {
            dao.markFiltered(messageId, "已过滤可能含验证码的短信")
            return Result.success()
        }

        val config = container.settingsRepository.current()
        val configurationError = SmtpSettingsPolicy.configurationError(config)
        if (configurationError != null) {
            dao.markFailed(messageId, configurationError)
            container.failureNotifier.show(messageId)
            return Result.success()
        }

        dao.markSending(messageId)
        return try {
            val smtpResult = withContext(Dispatchers.IO) {
                container.smtpMailClient.send(config, message)
            }
            when (smtpResult) {
                MailSendResult.Success -> {
                    dao.markSent(messageId, System.currentTimeMillis())
                    Result.success()
                }

                is MailSendResult.PermanentFailure -> {
                    dao.markFailed(messageId, smtpResult.reason)
                    container.failureNotifier.show(messageId)
                    Result.success()
                }

                is MailSendResult.Retryable -> retryOrFail(messageId, smtpResult.reason)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            retryOrFail(messageId, "发送过程中发生异常")
        }
    }

    private suspend fun retryOrFail(messageId: String, reason: String): Result {
        val container = RelayRuntime.get(applicationContext)
        val dao = container.database.forwardMessageDao()
        return if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
            dao.markFailed(messageId, "$reason，已达到最大重试次数")
            container.failureNotifier.show(messageId)
            Result.success()
        } else {
            dao.markRetry(messageId, reason)
            Result.retry()
        }
    }

    companion object {
        const val KEY_MESSAGE_ID = "message-id"
        private val sensitiveMessage = Regex(
            """验证码|校验码|动态码|确认码|安全码|一次性密码|口令|\b(?:otp|code|password|passcode|pin)\b""",
            RegexOption.IGNORE_CASE,
        )
        private const val MAX_ATTEMPTS = 8
    }
}
