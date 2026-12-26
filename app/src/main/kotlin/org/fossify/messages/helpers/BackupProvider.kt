package org.fossify.messages.helpers

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony.Mms
import androidx.core.net.toUri
import com.google.android.mms.pdu_alt.PduHeaders
import org.fossify.messages.models.MmsAddress

internal fun Context.queryBackupRows(
    uri: Uri,
    projection: Array<String>,
    selection: String? = null,
    args: Array<String>? = null,
    order: String? = null,
): Cursor = checkNotNull(contentResolver.query(uri, projection, selection, args, order)) {
    "Messages provider did not return a cursor"
}

internal fun mmsPartUri(messageId: Long) = "content://mms/$messageId/part".toUri()

internal fun mmsAddressUri(messageId: Long) = "content://mms/$messageId/addr".toUri()

internal fun Context.readBackupMmsAddresses(messageId: Long): List<MmsAddress> = queryBackupRows(
    mmsAddressUri(messageId),
    arrayOf(Mms.Addr.ADDRESS, Mms.Addr.TYPE, Mms.Addr.CHARSET),
).use { cursor ->
    buildList {
        while (cursor.moveToNext()) {
            val address = cursor.getString(0) ?: continue
            add(MmsAddress(address, cursor.getInt(1), cursor.getInt(2)))
        }
    }
}

internal fun indexedMmsPeers(
    messageBox: Int,
    addresses: List<MmsAddress>,
    indexed: List<String>,
    sameAddress: (String, String) -> Boolean,
): Set<String>? {
    val peers = indexed.map { it.usableMmsAddress() ?: return null }.distinctAddresses(sameAddress)
    if (peers.isEmpty()) return null
    val senders = addresses.mmsAddressesOfType(PduHeaders.FROM).distinctAddresses(sameAddress)
    val recipients = addresses.mmsAddressesOfType(PduHeaders.TO, PduHeaders.CC, PduHeaders.BCC)
        .distinctAddresses(sameAddress)
    val valid = if (messageBox == Mms.MESSAGE_BOX_INBOX) {
        val sender = senders.singleOrNull() ?: return null
        val hasSender = peers.any { sameAddress(it, sender) }
        val missing = recipients.count { recipient -> peers.none { sameAddress(it, recipient) } }
        // A sender-only index cannot recover a group when multiple participants are missing.
        hasSender && missing <= 1 && peers.all { peer ->
            recipients.isEmpty() || sameAddress(peer, sender) || recipients.any { sameAddress(it, peer) }
        }
    } else {
        outgoingIndexMatches(peers, recipients, senders, sameAddress)
    }
    return peers.toSet().takeIf { valid }
}

private fun outgoingIndexMatches(
    peers: List<String>,
    recipients: List<String>,
    senders: List<String>,
    sameAddress: (String, String) -> Boolean,
): Boolean {
    fun List<String>.containsAddress(address: String) = any { sameAddress(it, address) }
    return (recipients.isEmpty() || peers.all { recipients.containsAddress(it) }) &&
        recipients.all { peers.containsAddress(it) || senders.containsAddress(it) }
}
