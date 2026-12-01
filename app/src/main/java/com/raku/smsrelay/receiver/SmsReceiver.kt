package com.raku.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.raku.smsrelay.RelayRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val relay = RelayRuntime.get(context)
                if (relay.smsRoleManager.isHeld()) return@launch
                val parsed = SmsParser.parse(intent) ?: return@launch
                relay.forwardIngress.accept(parsed)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
