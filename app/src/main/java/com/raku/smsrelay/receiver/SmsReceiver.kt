package com.raku.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                SmsIntakeCoordinator.handleFallbackBroadcast(context, intent)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Could not process incoming SMS")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
