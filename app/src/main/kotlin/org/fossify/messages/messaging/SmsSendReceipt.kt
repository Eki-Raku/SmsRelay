package org.fossify.messages.messaging

import android.content.Context
import androidx.room.Entity
import androidx.room.PrimaryKey
import org.fossify.messages.databases.MessagesDatabase

@Entity(tableName = "sms_send_receipts")
data class SmsSendReceipt(
    @PrimaryKey val messageId: Long,
    val token: String,
    val parts: String,
    val createdAt: Long,
)

internal object SmsSendReceipts {
    private const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000

    fun begin(context: Context, messageId: Long, token: String, partCount: Int) = synchronized(this) {
        val dao = MessagesDatabase.getInstance(context).MessagesDao()
        val now = System.currentTimeMillis()
        dao.pruneSmsSendReceipts(now - RETENTION_MS)
        dao.putSmsSendReceipt(SmsSendReceipt(messageId, token, "?".repeat(partCount), now))
    }

    fun record(
        context: Context,
        messageId: Long,
        token: String?,
        part: Int,
        success: Boolean,
        apply: (SmsReceiptOutcome) -> Unit,
    ) = synchronized(this) {
        val dao = MessagesDatabase.getInstance(context).MessagesDao()
        val receipt = dao.getSmsSendReceipt(messageId) ?: return@synchronized
        if (receipt.token != token) return@synchronized
        val parts = recordSmsPart(receipt.parts, part, success) ?: return@synchronized
        if (parts != receipt.parts) dao.putSmsSendReceipt(receipt.copy(parts = parts))
        apply(smsReceiptOutcome(parts))
    }

    fun isCurrent(context: Context, messageId: Long, token: String?): Boolean = synchronized(this) {
        val current = MessagesDatabase.getInstance(context).MessagesDao().getSmsSendReceipt(messageId)
        current?.token == token && current?.parts?.contains('F') != true
    }
}

internal enum class SmsReceiptOutcome { WAITING, SENT, FAILED }

internal fun recordSmsPart(parts: String, part: Int, success: Boolean): String? {
    val previous = parts.getOrNull(part) ?: return null
    val result = if (success && previous != 'F') 'S' else 'F'
    return parts.replaceRange(part, part + 1, result.toString())
}

internal fun smsReceiptOutcome(parts: String): SmsReceiptOutcome = when {
    'F' in parts -> SmsReceiptOutcome.FAILED
    '?' in parts -> SmsReceiptOutcome.WAITING
    else -> SmsReceiptOutcome.SENT
}
