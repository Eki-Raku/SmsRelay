package org.fossify.messages.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.util.Base64
import com.google.android.mms.pdu_alt.PduHeaders
import com.klinker.android.send_message.Utils
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.queryCursor
import org.fossify.commons.helpers.isRPlus
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.models.MmsAddress
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup

class MessagesWriter(private val context: Context) {
    private val INVALID_ID = -1L
    private val contentResolver = context.contentResolver
    private val modifiedThreadIds = mutableSetOf<Long>()

    fun writeSmsMessage(smsBackup: SmsBackup): Boolean {
        val contentValues = smsBackup.toContentValues()
        val threadId = Utils.getOrCreateThreadId(context, smsBackup.address)
        contentValues.put(Sms.THREAD_ID, threadId)
        if (smsExist(smsBackup)) return false
        checkNotNull(contentResolver.insert(Sms.CONTENT_URI, contentValues))
        modifiedThreadIds.add(threadId)
        return true
    }

    private fun smsExist(smsBackup: SmsBackup): Boolean {
        val uri = Sms.CONTENT_URI
        val projection = arrayOf(Sms._ID)
        val selection = "${Sms.DATE} = ? AND ${Sms.ADDRESS} = ? AND ${Sms.TYPE} = ?"
        val selectionArgs = arrayOf(
            smsBackup.date.toString(), smsBackup.address, smsBackup.type.toString()
        )

        var exists = false
        context.queryCursor(uri, projection, selection, selectionArgs) {
            exists = it.count > 0
        }
        return exists
    }

    fun writeMmsMessage(mmsBackup: MmsBackup): Boolean {
        val threadId = getMmsThreadId(mmsBackup)
        check(threadId != INVALID_ID)
        var messageId = getMmsId(mmsBackup)
        val created = messageId == INVALID_ID
        if (created) {
            val values = mmsBackup.toContentValues().apply { put(Mms.THREAD_ID, threadId) }
            val inserted = checkNotNull(contentResolver.insert(Mms.CONTENT_URI, values))
            messageId = checkNotNull(inserted.lastPathSegment?.toLongOrNull())
            modifiedThreadIds.add(threadId)
        }
        var written = created
        try {
            mmsBackup.parts.forEach { if (writeMmsPart(it, messageId)) written = true }
            mmsBackup.addresses.forEach { if (writeMmsAddress(it, messageId)) written = true }
        } catch (error: Exception) {
            if (created) {
                runCatching { contentResolver.delete(Uri.withAppendedPath(Mms.CONTENT_URI, messageId.toString()), null, null) }
            }
            throw error
        }
        return written
    }

    private fun getMmsThreadId(mmsBackup: MmsBackup): Long {
        val address = when (mmsBackup.messageBox) {
            Mms.MESSAGE_BOX_INBOX -> mmsBackup.addresses.firstOrNull { it.type == PduHeaders.FROM }?.address
            else -> mmsBackup.addresses.firstOrNull { it.type == PduHeaders.TO }?.address
        }
        return if (!address.isNullOrEmpty()) {
            Utils.getOrCreateThreadId(context, address)
        } else {
            INVALID_ID
        }
    }

    private fun getMmsId(mmsBackup: MmsBackup): Long {
        val threadId = getMmsThreadId(mmsBackup)
        val uri = Mms.CONTENT_URI
        val projection = arrayOf(Mms._ID)
        val selection = "${Mms.DATE} = ? AND ${Mms.DATE_SENT} = ? AND ${Mms.THREAD_ID} = ? AND ${Mms.MESSAGE_BOX} = ?"
        val selectionArgs = arrayOf(
            mmsBackup.date.toString(),
            mmsBackup.dateSent.toString(),
            threadId.toString(),
            mmsBackup.messageBox.toString()
        )
        var id = INVALID_ID
        context.queryCursor(uri, projection, selection, selectionArgs) {
            id = it.getLongValue(Mms._ID)
        }

        return id
    }

    @SuppressLint("NewApi")
    private fun mmsAddressExist(mmsAddress: MmsAddress, messageId: Long): Boolean {
        val addressUri = if (isRPlus()) {
            Mms.Addr.getAddrUriForMessage(messageId.toString())
        } else {
            Uri.parse("content://mms/$messageId/addr")
        }

        val projection = arrayOf(Mms.Addr._ID)
        val selection = "${Mms.Addr.TYPE} = ? AND ${Mms.Addr.ADDRESS} = ? AND ${Mms.Addr.MSG_ID} = ?"
        val selectionArgs = arrayOf(
            mmsAddress.type.toString(),
            mmsAddress.address,
            messageId.toString()
        )
        var exists = false
        context.queryCursor(addressUri, projection, selection, selectionArgs) {
            exists = it.count > 0
        }
        return exists
    }

    @SuppressLint("NewApi")
    private fun writeMmsAddress(mmsAddress: MmsAddress, messageId: Long): Boolean {
        if (!mmsAddressExist(mmsAddress, messageId)) {
            val addressUri = if (isRPlus()) {
                Mms.Addr.getAddrUriForMessage(messageId.toString())
            } else {
                Uri.parse("content://mms/$messageId/addr")
            }

            val contentValues = mmsAddress.toContentValues()
            contentValues.put(Mms.Addr.MSG_ID, messageId)
            checkNotNull(contentResolver.insert(addressUri, contentValues))
            return true
        }
        return false
    }

    private fun writeMmsPart(mmsPart: MmsPart, messageId: Long): Boolean {
        if (mmsPartExist(mmsPart, messageId)) return false
        val uri = Uri.parse("content://mms/${messageId}/part")
        val values = mmsPart.toContentValues().apply { put(Mms.Part.MSG_ID, messageId) }
        val partUri = checkNotNull(contentResolver.insert(uri, values))
        try {
            if (mmsPart.isNonText()) {
                checkNotNull(contentResolver.openOutputStream(partUri)).use {
                    it.write(Base64.decode(mmsPart.data, Base64.DEFAULT))
                }
            }
        } catch (error: Exception) {
            runCatching { contentResolver.delete(partUri, null, null) }
            throw error
        }
        return true
    }

    @SuppressLint("NewApi")
    private fun mmsPartExist(mmsPart: MmsPart, messageId: Long): Boolean {
        val uri = Uri.parse("content://mms/${messageId}/part")
        val projection = arrayOf(Mms.Part._ID)
        val selection = "${Mms.Part.CONTENT_LOCATION} = ? AND ${Mms.Part.CONTENT_TYPE} = ? AND ${Mms.Part.MSG_ID} = ? AND ${Mms.Part.CONTENT_ID} = ?"
        val selectionArgs = arrayOf(
            mmsPart.contentLocation.toString(),
            mmsPart.contentType,
            messageId.toString(),
            mmsPart.contentId.toString()
        )

        var exists = false
        context.queryCursor(uri, projection, selection, selectionArgs) {
            exists = it.count > 0
        }
        return exists
    }

    /** Fixes the timestamps of all conversations modified by previous writes. */
    fun fixConversationDates() {
        // This method should be called after messages are written, to set the correct conversation
        // timestamps.
        //
        // It is necessary because when we insert a message, Android's Telephony provider sets the
        // conversation date to the current time rather than the time of the message that was
        // inserted. Source code reference:
        // https://android.googlesource.com/platform/packages/providers/TelephonyProvider/+/android14-release/src/com/android/providers/telephony/MmsSmsDatabaseHelper.java#134
        context.updateLastConversationMessage(modifiedThreadIds)
    }
}
