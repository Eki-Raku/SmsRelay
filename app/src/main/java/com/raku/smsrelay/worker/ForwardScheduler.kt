package com.raku.smsrelay.worker

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

class ForwardScheduler(context: Context) {
    private companion object {
        const val FIRST_RETRY_SECONDS = 30L
        const val RECOVERY_MINUTES = 15L
    }

    private val workManager = WorkManager.getInstance(context.applicationContext)

    suspend fun enqueue(messageId: String, generation: Int = 0) {
        val request = OneTimeWorkRequestBuilder<ForwardSmsWorker>()
            .setInputData(
                workDataOf(ForwardSmsWorker.KEY_MESSAGE_ID to messageId, ForwardSmsWorker.KEY_GENERATION to generation)
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, FIRST_RETRY_SECONDS, TimeUnit.SECONDS)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }.build()
        val workName = if (generation == 0) "sms-forward-$messageId" else "sms-forward-$messageId-$generation"
        workManager.enqueueUniqueWork(workName, ExistingWorkPolicy.KEEP, request).await()
    }

    suspend fun ensureRecoveryScheduled() {
        val request = PeriodicWorkRequestBuilder<ForwardRecoveryWorker>(RECOVERY_MINUTES, TimeUnit.MINUTES).build()
        workManager.enqueueUniquePeriodicWork("sms-forward-recovery", ExistingPeriodicWorkPolicy.KEEP, request).await()
    }
}
