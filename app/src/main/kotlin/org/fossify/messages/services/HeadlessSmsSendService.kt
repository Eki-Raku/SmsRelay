package org.fossify.messages.services

import android.app.Service
import android.content.Intent
import android.net.Uri
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.messaging.sendMessageCompat

class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val number = intent?.data?.encodedSchemeSpecificPart?.let(Uri::decode)?.trim()
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (number.isNullOrEmpty() || text.isNullOrEmpty()) {
            stopSelf(startId)
        } else {
            ensureBackgroundThread {
                try {
                    sendMessageCompat(text, listOf(number), null, emptyList())
                } catch (error: Exception) {
                    showErrorToast(error)
                } finally {
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }
}
