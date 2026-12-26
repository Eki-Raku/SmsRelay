package org.fossify.messages.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.core.content.IntentCompat
import com.android.mms.transaction.DownloadManager
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.net.Uri
import com.bumptech.glide.Glide
import com.klinker.android.send_message.MmsReceivedReceiver
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.getMMS
import org.fossify.messages.extensions.getNameFromAddress
import org.fossify.messages.extensions.insertOrUpdateConversation
import org.fossify.messages.extensions.shouldUnarchive
import org.fossify.messages.extensions.showReceivedMessageNotification
import org.fossify.messages.extensions.updateConversationArchivedStatus
import org.fossify.messages.helpers.ReceiverUtils.isMessageFilteredOut
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.models.Message
import java.util.concurrent.ExecutionException

private const val MMS_NOTIFICATION_IND = 130

class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MmsReceivedReceiver.MMS_RECEIVED) return
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                val location = intent.getStringExtra(MmsReceivedReceiver.EXTRA_LOCATION_URL)
                    ?: return@ensureBackgroundThread
                val transaction = intent.getStringExtra("transaction_id")
                val notificationUri = IntentCompat.getParcelableExtra(intent, "notification_ind_uri", Uri::class.java)
                if (!hasDownloadTransaction(context, notificationUri, location, transaction)) {
                    DownloadManager.finishDownload(location)
                    refreshMessages()
                    refreshConversations()
                    return@ensureBackgroundThread
                }
                val file = restrictedMmsDownload(
                    context.cacheDir, intent.getStringExtra(MmsReceivedReceiver.EXTRA_FILE_PATH),
                )
                if (file == null) {
                    DownloadManager.finishDownload(location)
                    context.showErrorToast(context.getString(R.string.couldnt_download_mms))
                    return@ensureBackgroundThread
                }
                val validated = Intent(intent).putExtra(MmsReceivedReceiver.EXTRA_FILE_PATH, file.path)
                val completion = CountDownLatch(1)
                Receiver(location, file, completion).onReceive(context.applicationContext, validated)
                completion.await(MMS_ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)
            } catch (_: Exception) {
                context.showErrorToast(context.getString(R.string.couldnt_download_mms))
            } finally {
                pending.finish()
            }
        }
    }

    private fun hasDownloadTransaction(context: Context, uri: Uri?, location: String, transaction: String?): Boolean {
        if (uri?.scheme != "content" || uri.authority != Telephony.Mms.CONTENT_URI.authority ||
            (uri.lastPathSegment?.toLongOrNull() ?: 0L) <= 0L) return false
        return context.contentResolver.query(
            uri,
            arrayOf(Telephony.Mms.MESSAGE_TYPE, Telephony.Mms.CONTENT_LOCATION, Telephony.Mms.TRANSACTION_ID),
            null, null, null,
        )?.use { row ->
            row.moveToFirst() && row.getInt(0) == MMS_NOTIFICATION_IND && row.getString(1) == location &&
                row.getString(2) == transaction
        } == true
    }

    private class Receiver(
        private val location: String,
        private val file: File,
        private val completion: CountDownLatch,
    ) : MmsReceivedReceiver() {
        override fun isAddressBlocked(context: Context, address: String?): Boolean =
            finishIfBlocked(org.fossify.messages.helpers.ReceiverUtils.isBlockedSms(context, address.orEmpty(), ""))

        override fun isContentBlocked(context: Context, content: String?): Boolean =
            finishIfBlocked(isMessageFilteredOut(context, content.orEmpty()))

        private fun finishIfBlocked(blocked: Boolean): Boolean {
            // mmslib's blocked-message branch closes the stream without clearing the transaction.
            if (blocked) {
                file.delete()
                DownloadManager.finishDownload(location)
                completion.countDown()
            }
            return blocked
        }

        override fun onMessageReceived(context: Context, messageUri: Uri?) {
            try {
                val mms = messageUri?.let(context::getMMS)
                if (mms == null) {
                    refreshMessages()
                    refreshConversations()
                    return
                }

                val address = mms.getSender()?.phoneNumbers?.firstOrNull()?.normalizedNumber ?: mms.senderPhoneNumber
                val size = context.resources.getDimension(R.dimen.notification_large_icon_size).toInt()
                handleMmsMessage(context, mms, size, address)
            } finally {
                completion.countDown()
            }
        }

        override fun onError(context: Context, error: String) {
            try {
                context.showErrorToast(context.getString(R.string.couldnt_download_mms))
            } finally {
                completion.countDown()
            }
        }

        private fun handleMmsMessage(
            context: Context,
            mms: Message,
            size: Int,
            address: String
        ) {
            val preview = mms.attachment?.attachments?.firstOrNull()
            val glideBitmap = try {
                preview?.let {
                    Glide.with(context).asBitmap().load(it.getUri()).centerCrop().submit(size, size).get()
                }
            } catch (_: ExecutionException) {
                null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            }

            val senderName = try {
                context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
                    context.getNameFromAddress(address, it)
                }
            } catch (_: SecurityException) {
                address
            }

            context.showReceivedMessageNotification(
                messageId = mms.id,
                isMms = true,
                address = address,
                senderName = senderName,
                body = mms.body,
                threadId = mms.threadId,
                bitmap = glideBitmap,
                subscriptionId = mms.subscriptionId,
            )

            val conversation = context.getConversations(mms.threadId).firstOrNull() ?: return
            runCatching { context.insertOrUpdateConversation(conversation) }
            if (context.shouldUnarchive()) {
                context.updateConversationArchivedStatus(mms.threadId, false)
            }
            refreshMessages()
            refreshConversations()
        }
    }

    private companion object {
        const val MMS_ASYNC_WAIT_SECONDS = 9L
    }
}


internal fun restrictedMmsDownload(cacheDir: File, path: String?): File? {
    if (path == null) return null
    val original = File(path)
    if (!original.isAbsolute || !MMS_DOWNLOAD_FILENAME.matches(original.name)) return null
    val canonical = original.canonicalFile
    return canonical.takeIf {
        it.parentFile == cacheDir.canonicalFile && it.name == original.name && it.isFile
    }
}

private val MMS_DOWNLOAD_FILENAME = Regex("""download\.-?\d+\.dat""")
