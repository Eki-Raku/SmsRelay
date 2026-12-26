package com.raku.smsrelay.receiver

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import java.security.MessageDigest
import org.fossify.messages.R

data class ParsedSms(
    val sender: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val subscriptionId: Int?,
    val pduTimestamp: Long = receivedAtEpochMs,
    val pduIdentity: String? = null,
    val simLabel: String? = null,
)

object SmsParser {
    fun parse(context: Context, intent: Intent, decodedParts: Array<SmsMessage>? = null): ParsedSms? {
        if (
            intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION &&
            intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION
        ) return null

        val parts = decodedParts ?: Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isEmpty()) return null

        val sender = parts.firstNotNullOfOrNull { it.originatingAddress ?: it.displayOriginatingAddress }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val body = parts.joinToString(separator = "") { it.displayMessageBody.orEmpty() }
        if (body.isEmpty()) return null

        val timestamp = parts.firstNotNullOfOrNull { it.timestampMillis.takeIf { time -> time > 0 } } ?: 0L
        val subscriptionId = subscriptionId(intent)
        val slot = simSlot(context, intent, subscriptionId)

        return ParsedSms(
            sender = sender,
            body = body,
            receivedAtEpochMs = timestamp.takeIf { it > 0 } ?: System.currentTimeMillis(),
            subscriptionId = subscriptionId,
            pduTimestamp = timestamp,
            pduIdentity = if (timestamp == 0L) pduIdentity(parts) else null,
            simLabel = slot?.let { context.getString(R.string.relay_sim_slot, it + 1) },
        )
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun simSlot(context: Context, intent: Intent, subscriptionId: Int?): Int? =
        intent.getIntExtra("slot", -1).takeIf { it >= 0 }
            ?: intent.getIntExtra("android.telephony.extra.SLOT_INDEX", -1).takeIf { it >= 0 }
            ?: subscriptionId?.let {
                runCatching {
                    context.getSystemService(SubscriptionManager::class.java)
                        .getActiveSubscriptionInfo(it)?.simSlotIndex
                }.getOrNull()?.takeIf { slotIndex -> slotIndex >= 0 }
            }

    fun subscriptionId(intent: Intent): Int? = resolveSubscriptionId(
        intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1),
        intent.getIntExtra("subscription_id", -1),
        intent.getIntExtra("subscription", -1),
    )

    internal fun resolveSubscriptionId(vararg candidates: Int): Int? =
        candidates.firstOrNull { it >= 0 }

    private fun pduIdentity(parts: Array<SmsMessage>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach { part ->
            val pdu = part.pdu ?: return@forEach
            digest.update(java.nio.ByteBuffer.allocate(Int.SIZE_BYTES).putInt(pdu.size).array())
            digest.update(pdu)
        }
        return digest.digest().toHexString()
    }
}
