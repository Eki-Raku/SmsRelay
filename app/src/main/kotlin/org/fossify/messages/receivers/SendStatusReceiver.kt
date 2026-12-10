package org.fossify.messages.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread

abstract class SendStatusReceiver : BroadcastReceiver() {
    // Updates the status of the message in the internal database
    abstract fun updateAndroidDatabase(context: Context, intent: Intent, receiverResultCode: Int)

    // allows the implementer to update the status of the message in their database
    abstract fun updateAppDatabase(context: Context, intent: Intent, receiverResultCode: Int)

    override fun onReceive(context: Context, intent: Intent) {
        val resultCode = resultCode
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                updateAndroidDatabase(context, intent, resultCode)
                updateAppDatabase(context, intent, resultCode)
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Could not record telephony send result")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val SMS_SENT_ACTION = "org.fossify.org.fossify.messages.receiver.SMS_SENT"
        const val SMS_DELIVERED_ACTION = "org.fossify.org.fossify.messages.receiver.SMS_DELIVERED"

        // Platform callback extras documented by SmsManager.sendTextMessage.
        const val EXTRA_SEND_TOKEN = "send-attempt-token"
        const val EXTRA_SEND_PART = "send-attempt-part"
        const val EXTRA_ERROR_CODE = "errorCode"
        const val EXTRA_NO_DEFAULT = "noDefault"
        const val EXTRA_SUB_ID = "subId"

        const val NO_ERROR_CODE = -1
    }
}
