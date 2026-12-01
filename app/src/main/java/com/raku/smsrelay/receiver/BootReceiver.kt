package com.raku.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.raku.smsrelay.RelayRuntime
import com.raku.smsrelay.service.RelayForegroundService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val settings = RelayRuntime.get(context).settingsRepository.settings.value
        if (settings.autoStartEnabled && settings.backgroundResidentEnabled) {
            runCatching { RelayForegroundService.start(context) }
        }
    }
}
