package org.fossify.messages.extensions

import android.annotation.SuppressLint
import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import com.raku.smsrelay.receiver.ProviderConversationRow
import com.raku.smsrelay.receiver.SmsIntakeCoordinator
import com.raku.smsrelay.receiver.SupplementaryConversationIndex
import com.raku.smsrelay.receiver.SupplementarySmsRow
import android.provider.OpenableColumns
import android.provider.Telephony.Mms
import android.provider.Telephony.MmsSms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.provider.Telephony.ThreadsColumns
import android.telephony.SubscriptionManager
import androidx.core.net.toUri
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.mms.pdu_alt.PduHeaders
import org.fossify.commons.extensions.areDigitsOnly
import org.fossify.commons.extensions.getBlockedNumbers
import org.fossify.commons.extensions.getIntValue
import org.fossify.commons.extensions.getIntValueOr
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getStringValue
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.queryCursor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.trimToComparableNumber
import org.fossify.commons.helpers.DAY_SECONDS
import org.fossify.commons.helpers.MONTH_SECONDS
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isQPlus
import org.fossify.commons.models.BlockedNumber
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.SimpleContact
import org.fossify.messages.R
import org.fossify.messages.databases.MessagesDatabase
import org.fossify.messages.helpers.AttachmentUtils.parseAttachmentNames
import org.fossify.messages.helpers.Config
import org.fossify.messages.helpers.FILE_SIZE_NONE
import org.fossify.messages.helpers.MAX_MESSAGE_LENGTH
import org.fossify.messages.helpers.MESSAGES_LIMIT
import org.fossify.messages.helpers.MessagingCache
import org.fossify.messages.helpers.NotificationHelper
import org.fossify.messages.helpers.ShortcutHelper
import org.fossify.messages.helpers.generateRandomId
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.interfaces.AttachmentsDao
import org.fossify.messages.interfaces.ConversationsDao
import org.fossify.messages.interfaces.DraftsDao
import org.fossify.messages.interfaces.MessageAttachmentsDao
import org.fossify.messages.interfaces.MessagesDao
import org.fossify.messages.messaging.MessagingUtils
import org.fossify.messages.messaging.MessagingUtils.Companion.ADDRESS_SEPARATOR
import org.fossify.messages.messaging.SmsSender
import org.fossify.messages.messaging.scheduleMessage
import org.fossify.messages.messaging.cancelScheduleSendPendingIntent
import org.fossify.messages.helpers.mmsAddressesOfType
import org.fossify.messages.helpers.resolveMmsPeers
import org.fossify.messages.helpers.mmsAddressMatcher
import org.fossify.messages.messaging.activeSmsSubscriptionIds
import org.fossify.messages.models.MmsAddress
import org.fossify.messages.models.Attachment
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.Draft
import org.fossify.messages.models.Message
import org.fossify.messages.models.MessageAttachment
import org.fossify.messages.models.NamePhoto
import org.fossify.messages.models.MessageIdentity
import org.xmlpull.v1.XmlPullParserException
import java.io.FileNotFoundException
import kotlin.time.Duration.Companion.minutes

val Context.config: Config
    get() = Config.newInstance(applicationContext)

fun Context.getMessagesDB() = MessagesDatabase.getInstance(this)

val Context.conversationsDB: ConversationsDao
    get() = getMessagesDB().ConversationsDao()

val Context.attachmentsDB: AttachmentsDao
    get() = getMessagesDB().AttachmentsDao()

val Context.messageAttachmentsDB: MessageAttachmentsDao
    get() = getMessagesDB().MessageAttachmentsDao()

val Context.messagesDB: MessagesDao
    get() = getMessagesDB().MessagesDao()

val Context.draftsDB: DraftsDao
    get() = getMessagesDB().DraftsDao()

val Context.notificationHelper
    get() = NotificationHelper(this)

val Context.messagingUtils
    get() = MessagingUtils(this)

val Context.smsSender
    get() = SmsSender.getInstance(applicationContext as Application)

val Context.shortcutHelper get() = ShortcutHelper(this)

fun Context.getMessages(
    threadId: Long,
    includeScheduledMessages: Boolean = true,
    limit: Int = MESSAGES_LIMIT,
): ArrayList<Message> {
    val provider = getProviderHistoryPage(threadId, limit = limit).messages
    val scheduled = if (includeScheduledMessages) messagesDB.getScheduledThreadMessages(threadId) else emptyList()
    return (provider + scheduled).toSortedMessages().takeLast(limit).toArrayList()
}

private val smsHistoryProjection = arrayOf(
    Sms._ID, Sms.BODY, Sms.TYPE, Sms.ADDRESS, Sms.DATE, Sms.READ, Sms.THREAD_ID, Sms.SUBSCRIPTION_ID, Sms.STATUS,
)
private val mmsHistoryProjection = arrayOf(
    Mms._ID, Mms.DATE, Mms.READ, Mms.MESSAGE_BOX, Mms.THREAD_ID, Mms.SUBSCRIPTION_ID, Mms.STATUS,
)

private fun Context.queryHistoryBatch(
    uri: Uri, projection: Array<String>, selection: String, args: Array<String>, order: String, batchSize: Int,
): Cursor? = try {
    contentResolver.query(uri, projection, selection, args, "$order LIMIT $batchSize")
} catch (_: IllegalArgumentException) {
    contentResolver.query(uri, projection, selection, args, order)
} catch (_: SQLiteException) {
    contentResolver.query(uri, projection, selection, args, order)
}

internal fun Context.getProviderHistoryPage(
    threadId: Long,
    before: ProviderHistoryCursor? = null,
    limit: Int = MESSAGES_LIMIT,
): ProviderHistoryPage {
    val recycled = messagesDB.getRecycleBinEntries().mapTo(HashSet()) { MessageIdentity(it.id, it.source == 1) }
    val blockedNumbers = getBlockedNumbers()
    val blockStatus = HashMap<String, Boolean>()
    val smsContacts = HashMap<String, NamePhoto>()
    val mmsContacts = HashMap<Int, SimpleContact>()

    fun smsForRow(cursor: Cursor): Message? {
        val number = cursor.getStringValue(Sms.ADDRESS)
        if (number.isNullOrBlank()) return null
        if (blockStatus.getOrPut(number) { isNumberBlocked(number, blockedNumbers) }) return null
        return readSmsMessage(cursor, number, smsContacts)
    }

    return loadProviderHistoryPage(before, limit) { source, cutoff, batchSize ->
        val isMms = source == HistorySource.MMS
        val uri = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
        val projection = if (isMms) mmsHistoryProjection else smsHistoryProjection
        val (range, rangeArgs) = cutoff?.selection(Sms.DATE, Sms._ID) ?: ("1 = 1" to emptyList())
        val selection = "${Sms.THREAD_ID} = ? AND $range"
        val args = (listOf(threadId.toString()) + rangeArgs).toTypedArray()
        val order = "${Sms.DATE} DESC, ${Sms._ID} DESC"
        val rows = ArrayList<ProviderHistoryRow>(batchSize)

        try {
            val cursor = queryHistoryBatch(uri, projection, selection, args, order, batchSize)
            cursor?.use {
                while (rows.size < batchSize && it.moveToNext()) {
                    val id = it.getLongValue(Sms._ID)
                    val key = ProviderHistoryKey(source, it.getLongValue(Sms.DATE), id)
                    val message = when {
                        MessageIdentity(id, isMms) in recycled -> null
                        isMms -> readMmsMessage(it, mmsContacts)
                        else -> smsForRow(it)
                    }
                    rows.add(ProviderHistoryRow(key, message?.takeIf { row -> row.participants.isNotEmpty() }))
                }
            }
        } catch (e: Exception) {
            showErrorToast(e)
        }
        rows
    }
}

internal fun Context.getThreadHistoryPage(
    threadId: Long,
    recycled: Boolean,
    before: ThreadHistoryCursor? = null,
): ThreadHistoryPage {
    if (!recycled && before !is ThreadHistoryCursor.Cached) {
        val page = getProviderHistoryPage(threadId, (before as? ThreadHistoryCursor.Provider)?.cursor)
        if (page.messages.isNotEmpty() || before != null) {
            return ThreadHistoryPage(page.messages, page.next?.let { ThreadHistoryCursor.Provider(it) })
        }
    }
    return getCachedThreadHistoryPage(threadId, recycled, before as? ThreadHistoryCursor.Cached)
}

internal fun Context.getCachedThreadHistoryPage(
    threadId: Long,
    recycled: Boolean,
    before: ThreadHistoryCursor.Cached? = null,
): ThreadHistoryPage {
    val newestFirst = messagesDB.getCachedHistoryPage(
        threadId, recycled, before?.date ?: Long.MAX_VALUE, before?.isMms ?: 1,
        before?.id ?: Long.MAX_VALUE, MESSAGES_LIMIT,
    )
    val next = newestFirst.lastOrNull()?.takeIf { newestFirst.size == MESSAGES_LIMIT }?.let {
        ThreadHistoryCursor.Cached(it.date.toLong(), if (it.isMMS) 1 else 0, it.id)
    }
    return ThreadHistoryPage(newestFirst.asReversed(), next)
}

private fun Context.readSmsMessage(
    cursor: Cursor,
    senderNumber: String,
    contacts: MutableMap<String, NamePhoto>,
): Message {
    val namePhoto = contacts.getOrPut(senderNumber) { getNameAndPhotoFromPhoneNumber(senderNumber) }
    val photoUri = namePhoto.photoUri.orEmpty()
    val participants = senderNumber.split(ADDRESS_SEPARATOR).map { number ->
        val phoneNumber = PhoneNumber(number, 0, "", number)
        val participant = contacts.getOrPut(number) { getNameAndPhotoFromPhoneNumber(number) }
        SimpleContact(
            rawId = 0,
            contactId = 0,
            name = participant.name,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(phoneNumber),
            birthdays = ArrayList(),
            anniversaries = ArrayList(),
        )
    }
    return Message(
        id = cursor.getLongValue(Sms._ID),
        body = cursor.getStringValue(Sms.BODY).orEmpty(),
        type = cursor.getIntValue(Sms.TYPE),
        status = cursor.getIntValue(Sms.STATUS),
        participants = ArrayList(participants),
        date = (cursor.getLongValue(Sms.DATE) / 1_000L).toInt(),
        read = cursor.getIntValue(Sms.READ) == 1,
        threadId = cursor.getLongValue(Sms.THREAD_ID),
        isMMS = false,
        attachment = null,
        senderPhoneNumber = senderNumber,
        senderName = namePhoto.name,
        senderPhotoUri = photoUri,
        subscriptionId = cursor.getIntValueOr(Sms.SUBSCRIPTION_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID),
    )
}

// as soon as a message contains multiple recipients it counts as an MMS instead of SMS
fun Context.getMMS(
    threadId: Long? = null,
    sortOrder: String? = null,
    dateFrom: Int = -1,
    uri: Uri = Mms.CONTENT_URI,
): ArrayList<Message> {
    var selection: String? = null
    var selectionArgs: Array<String>? = null

    if (threadId == null && dateFrom != -1) {
        selection = "${Mms.DATE} < ${dateFrom.toLong()}"
    } else if (threadId != null && dateFrom == -1) {
        selection = "${Sms.THREAD_ID} = ?"
        selectionArgs = arrayOf(threadId.toString())
    } else if (threadId != null) {
        selection = "${Sms.THREAD_ID} = ? AND ${Sms.DATE} < ${dateFrom.toLong()}"
        selectionArgs = arrayOf(threadId.toString())
    }

    val messages = ArrayList<Message>()
    val contactsMap = HashMap<Int, SimpleContact>()
    queryCursor(uri, mmsHistoryProjection, selection, selectionArgs, sortOrder, showErrors = true) { cursor ->
        messages.add(readMmsMessage(cursor, contactsMap))
    }
    return messages
}

private fun Context.readMmsMessage(cursor: Cursor, contactsMap: HashMap<Int, SimpleContact>): Message {
    val mmsId = cursor.getLongValue(Mms._ID)
    val type = cursor.getIntValue(Mms.MESSAGE_BOX)
    val threadId = cursor.getLongValue(Mms.THREAD_ID)
    val participants = getThreadParticipants(threadId, contactsMap)
    val attachment = getMmsAttachment(mmsId)
    val senderNumber = if (type != Mms.MESSAGE_BOX_SENT && type != Mms.MESSAGE_BOX_FAILED) getMMSSender(mmsId) else ""
    val sender = if (senderNumber.isNotEmpty()) getNameAndPhotoFromPhoneNumber(senderNumber) else NamePhoto("", null)

    participants.forEach { contactsMap[it.rawId] = it }
    return Message(
        id = mmsId,
        body = attachment.text,
        type = type,
        status = cursor.getIntValue(Mms.STATUS),
        participants = participants,
        date = cursor.getLongValue(Mms.DATE).toInt(),
        read = cursor.getIntValue(Mms.READ) == 1,
        threadId = threadId,
        isMMS = true,
        attachment = attachment,
        senderPhoneNumber = senderNumber,
        senderName = sender.name,
        senderPhotoUri = sender.photoUri.orEmpty(),
        subscriptionId = cursor.getIntValueOr(Mms.SUBSCRIPTION_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID),
    )
}

fun Context.getMMSSender(msgId: Long): String {
    val uri = "${Mms.CONTENT_URI}/$msgId/addr".toUri()
    val projection = arrayOf(
        Mms.Addr.ADDRESS
    )

    val selection = "${Mms.Addr.TYPE} = ?"
    val selectionArgs = arrayOf(PduHeaders.FROM.toString())

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getStringValue(Mms.Addr.ADDRESS)
            }
        }
    } catch (_: Exception) {
    }
    return ""
}

fun Context.getConversations(
    threadId: Long? = null,
    privateContacts: ArrayList<SimpleContact> = ArrayList(),
): ArrayList<Conversation> {
    val archiveAvailable = config.isArchiveAvailable

    val uri = "${Threads.CONTENT_URI}?simple=true".toUri()
    val projection = mutableListOf(
        Threads._ID,
        Threads.SNIPPET,
        Threads.DATE,
        Threads.READ,
        Threads.RECIPIENT_IDS,
    )

    if (archiveAvailable) {
        projection += Threads.ARCHIVED
    }

    var selection = "${Threads.MESSAGE_COUNT} > 0"
    var selectionArgs = arrayOf<String>()
    if (threadId != null) {
        selection += " AND ${Threads._ID} = ?"
        selectionArgs += threadId.toString()
    }

    val sortOrder = "${Threads.DATE} DESC"

    val conversations = ArrayList<Conversation>()
    val simpleContactHelper = SimpleContactsHelper(this)
    val blockedNumbers = getBlockedNumbers()
    val draftsByThread = if (threadId == null) {
        draftsDB.getAll().associateBy { it.threadId }
    } else {
        draftsDB.getDraftById(threadId)?.let { mapOf(it.threadId to it) }.orEmpty()
    }
    val canonicalAddresses = if (threadId == null) loadCanonicalAddresses() else emptyMap()
    val addressCache = HashMap<Int, String>()
    val contactIndex = if (threadId == null) runCatching { loadBatchContactIndex() }.getOrNull() else null
    val contactCache = HashMap<String, NamePhoto>()
    val indexedThreadIds = HashSet<Long>()

    fun resolveContact(address: String): NamePhoto = contactCache.getOrPut(address) {
        val public = if (contactIndex != null) {
            lookupContactFromIndex(contactIndex, address) ?: NamePhoto(address, null)
        } else {
            getNameAndPhotoFromPhoneNumber(address)
        }
        val title = SmsIntakeCoordinator.resolveContactTitle(address, privateContacts) { public.name }
        val photo = public.photoUri ?: privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }?.photoUri
            ?: if (contactIndex == null) simpleContactHelper.getPhotoUriFromPhoneNumber(address) else ""
        NamePhoto(title, photo)
    }

    try {
        queryCursorUnsafe(
            uri,
            projection.toTypedArray(),
            selection,
            selectionArgs,
            sortOrder
        ) { cursor ->
            val id = cursor.getLongValue(Threads._ID)
            val snippet = cursor.getStringValue(Threads.SNIPPET).orEmpty()
            val rawDate = draftsByThread[id]?.date ?: cursor.getLongValue(Threads.DATE)
            val recipientIds = cursor.getStringValue(Threads.RECIPIENT_IDS).orEmpty().split(" ")
                .mapNotNull { it.toIntOrNull() }
            val phoneNumbers = recipientIds.map { recipientId ->
                canonicalAddresses[recipientId] ?: addressCache.getOrPut(recipientId) {
                    getPhoneNumberFromAddressId(recipientId)
                }
            }.filter { it.isNotBlank() }
            if (phoneNumbers.isEmpty()) return@queryCursorUnsafe
            indexedThreadIds.add(id)
            if (phoneNumbers.any {
                    isNumberBlocked(
                        it,
                        blockedNumbers
                    )
                }) {
                return@queryCursorUnsafe
            }

            val contacts = phoneNumbers.map(::resolveContact)
            val title = contacts.joinToString(", ") { it.name }
            val photoUri = contacts.singleOrNull()?.photoUri.orEmpty()
            val isGroupConversation = phoneNumbers.size > 1
            val read = cursor.getIntValue(Threads.READ) == 1
            val archived =
                if (archiveAvailable) cursor.getIntValue(Threads.ARCHIVED) == 1 else false
            val conversation = Conversation(
                threadId = id,
                snippet = snippet,
                date = SmsIntakeCoordinator.normalizeTelephonySeconds(rawDate),
                read = read,
                title = title,
                photoUri = photoUri,
                isGroupConversation = isGroupConversation,
                phoneNumber = phoneNumbers.first(),
                isArchived = archived,
            )
            conversations.add(conversation)
        }
    } catch (sqliteException: SQLiteException) {
        if (
            sqliteException.message?.contains("no such column: archived") == true
            && archiveAvailable
        ) {
            config.isArchiveAvailable = false
            return getConversations(threadId, privateContacts)
        } else {
            showErrorToast(sqliteException)
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }

    completeConversations(
        threadId, conversations, indexedThreadIds, draftsByThread,
        isBlocked = { isNumberBlocked(it, blockedNumbers) },
        resolveContact = ::resolveContact,
    )
    conversations.sortByDescending { it.date }
    return conversations
}

private fun Context.completeConversations(
    threadId: Long?,
    conversations: ArrayList<Conversation>,
    indexedThreadIds: Set<Long>,
    draftsByThread: Map<Long, Draft>,
    isBlocked: (String) -> Boolean,
    resolveContact: (String) -> NamePhoto,
) {
    val provider = loadProviderConversationIndex(threadId, conversations)
    val affectedThreadIds = provider.recycledThreads.apply {
        if (threadId == null) addAll(messagesDB.getThreadIdsWithRecycledMessages())
        else if (messagesDB.getRecycleBinEntriesForThread(threadId).isNotEmpty()) add(threadId)
    }
    val needingPreview = conversations.filter { it.snippet.isEmpty() || it.threadId in affectedThreadIds }
        .mapTo(HashSet()) { it.threadId }
    val providerHeads = provider.headsNeedingPreview(indexedThreadIds, needingPreview)
    val smsPreviews = loadSmsConversationPreviews(providerHeads.filter { it.key.source == HistorySource.SMS })
    val mmsPreviews = loadMmsConversationPreviews(providerHeads.filter { it.key.source == HistorySource.MMS })

    updatePreviews(conversations, provider, affectedThreadIds, needingPreview, smsPreviews, mmsPreviews)
    val supplementary = missingPreviews(providerHeads, indexedThreadIds, smsPreviews, mmsPreviews)
    mergeCachedPreviews(threadId, indexedThreadIds, supplementary, provider)

    // Resolve membership only for missing summaries. Use the same evidence as the compose flow.
    val summaries = supplementary.values.map { row ->
        if (row.isMms || ADDRESS_SEPARATOR in row.address) {
            row.copy(peers = resolveThreadRecipients(row.threadId).orEmpty())
        } else row
    }
    val blockedCache = HashMap<String, Boolean>()
    conversations.addAll(
        SmsIntakeCoordinator.buildSupplementaryConversations(
            existingThreadIds = indexedThreadIds,
            latestRows = summaries,
            unreadCounts = provider.unreadCounts,
            draftsByThread = draftsByThread,
            isBlocked = { address -> blockedCache.getOrPut(address) { isBlocked(address) } },
            resolveTitle = { resolveContact(it).name },
            resolvePhotoUri = { resolveContact(it).photoUri.orEmpty() },
        ),
    )
}

private fun updatePreviews(
    conversations: List<Conversation>,
    provider: SupplementaryConversationIndex,
    affectedThreadIds: Set<Long>,
    needingPreview: Set<Long>,
    smsPreviews: Map<Long, Pair<String, String>>,
    mmsPreviews: Map<Long, String>,
) {
    for (conversation in conversations) {
        val id = conversation.threadId
        val unread = provider.unreadCounts[id] ?: 0
        conversation.unreadCount = if (!conversation.read || id in affectedThreadIds) unread else 0
        if (id in affectedThreadIds) conversation.read = unread == 0
        if (id in needingPreview) {
            val head = provider.latestByThread[id]
            conversation.snippet = when (head?.key?.source) {
                HistorySource.SMS -> smsPreviews[head.key.id]?.second.orEmpty()
                HistorySource.MMS -> mmsPreviews[head.key.id].orEmpty()
                null -> ""
            }
        }
    }
}

private fun Context.missingPreviews(
    providerHeads: List<ProviderConversationRow>,
    indexedThreadIds: Set<Long>,
    smsPreviews: Map<Long, Pair<String, String>>,
    mmsPreviews: Map<Long, String>,
): MutableMap<Long, SupplementarySmsRow> {
    val supplementary = HashMap<Long, SupplementarySmsRow>()
    for (head in providerHeads) {
        if (head.threadId in indexedThreadIds) continue
        val id = head.key.id
        val isMms = head.key.source == HistorySource.MMS
        val (address, body) = if (isMms) {
            val address = if (head.messageType == Mms.MESSAGE_BOX_SENT || head.messageType == Mms.MESSAGE_BOX_FAILED) {
                getMmsRecipientAddress(id)
            } else {
                getMMSSender(id)
            }
            address to mmsPreviews[id].orEmpty()
        } else {
            smsPreviews[id] ?: ("" to "")
        }
        if (address.isNotBlank()) {
            supplementary[head.threadId] = SupplementarySmsRow(
                head.threadId, address, body, head.key.millis / 1_000, head.read, isMms,
            )
        }
    }
    return supplementary
}

private fun Context.mergeCachedPreviews(
    threadId: Long?,
    indexedThreadIds: Set<Long>,
    supplementary: MutableMap<Long, SupplementarySmsRow>,
    provider: SupplementaryConversationIndex,
) {
    val cacheCandidates = (threadId?.let { listOf(it) } ?: messagesDB.getCachedThreadIds())
        .filter { it > 0 && it !in indexedThreadIds }
    for (batch in cacheCandidates.chunked(CONVERSATION_QUERY_BATCH)) {
        for (row in messagesDB.getLatestCachedConversationMessages(batch)) {
            val previous = supplementary[row.threadId]
            val previousDate = previous?.let { SmsIntakeCoordinator.normalizeTelephonySeconds(it.rawDate) }
            if (previousDate != null && row.date <= previousDate) continue
            val address = row.senderPhoneNumber.ifBlank {
                row.participants?.firstOrNull()?.phoneNumbers?.firstOrNull()?.normalizedNumber.orEmpty()
            }
            if (address.isNotBlank()) {
                supplementary[row.threadId] = SupplementarySmsRow(
                    row.threadId, address, row.body, row.date.toLong(), row.read, row.isMms,
                )
            }
        }
        for (unread in messagesDB.getCachedUnreadCounts(batch)) {
            val count = provider.unreadCounts[unread.threadId] ?: 0
            provider.unreadCounts[unread.threadId] = maxOf(count, unread.count)
        }
    }
}

private const val CONTACT_SUFFIX_DIGITS = 9
private const val RECENT_MMS_SAMPLE = 5
private const val RECENT_SMS_SAMPLE = 10
private const val CONVERSATION_QUERY_BATCH = 100

private fun Context.loadProviderConversationIndex(
    threadId: Long?,
    conversations: List<Conversation>,
): SupplementaryConversationIndex {
    val recycled = messagesDB.getRecycleBinEntries().mapTo(HashSet()) { MessageIdentity(it.id, it.source == 1) }
    val selection = summarySelection(threadId, conversations, recycled.isNotEmpty())
    // Rebuild from scratch if an OEM rejects the exclusion. Never double-count a partially read cursor.
    if (selection?.excludesComplete == true) {
        try {
            return readProviderIndex(recycled, selection)
        } catch (_: IllegalArgumentException) {
            // Retry without the optional predicate.
        } catch (_: SQLiteException) {
            // Some providers limit SQL expressions or bound arguments.
        }
        return readProviderIndex(recycled, null)
    }
    return readProviderIndex(recycled, selection)
}

private fun Context.readProviderIndex(
    recycled: Set<MessageIdentity>,
    selection: SummarySelection?,
): SupplementaryConversationIndex {
    val index = SupplementaryConversationIndex(recycled)
    for (source in HistorySource.entries) {
        val isMms = source == HistorySource.MMS
        val typeColumn = if (isMms) Mms.MESSAGE_BOX else Sms.TYPE
        val inboxType = if (isMms) Mms.MESSAGE_BOX_INBOX else Sms.MESSAGE_TYPE_INBOX
        val projection = arrayOf(Sms._ID, Sms.THREAD_ID, Sms.DATE, Sms.READ, typeColumn)
        val uri = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
        val addRow = { cursor: Cursor ->
            val key = ProviderHistoryKey(source, cursor.getLongValue(Sms.DATE), cursor.getLongValue(Sms._ID))
            val type = cursor.getIntValue(typeColumn)
            val thread = cursor.getLongValue(Sms.THREAD_ID)
            index.add(ProviderConversationRow(thread, key, cursor.getIntValue(Sms.READ) == 1, type == inboxType, type))
        }
        if (selection?.excludesComplete == true) {
            queryCursorUnsafe(uri, projection, selection.sql, selection.args, callback = addRow)
        } else {
            queryCursor(uri, projection, selection?.sql, selection?.args, showErrors = false) { addRow(it) }
        }
    }
    return index
}

private fun Context.loadSmsConversationPreviews(rows: List<ProviderConversationRow>): Map<Long, Pair<String, String>> {
    val previews = HashMap<Long, Pair<String, String>>()
    val projection = arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY)
    for (batch in rows.chunked(CONVERSATION_QUERY_BATCH)) {
        val placeholders = batch.joinToString(",") { "?" }
        val args = batch.map { it.key.id.toString() }.toTypedArray()
        queryCursor(Sms.CONTENT_URI, projection, "${Sms._ID} IN ($placeholders)", args, showErrors = false) { cursor ->
            previews[cursor.getLongValue(Sms._ID)] =
                cursor.getStringValue(Sms.ADDRESS).orEmpty() to
                    cursor.getStringValue(Sms.BODY).orEmpty().take(MAX_MESSAGE_LENGTH)
        }
    }
    return previews
}

private fun Context.loadMmsConversationPreviews(rows: List<ProviderConversationRow>): Map<Long, String> {
    val previews = HashMap<Long, String>()
    val uri = if (isQPlus()) Mms.Part.CONTENT_URI else "content://mms/part".toUri()
    val projection = arrayOf(Mms.Part.MSG_ID, Mms.Part.TEXT)
    for (batch in rows.chunked(CONVERSATION_QUERY_BATCH)) {
        val placeholders = batch.joinToString(",") { "?" }
        val args = batch.map { it.key.id.toString() }.toTypedArray()
        val selection = "${Mms.Part.CONTENT_TYPE} = 'text/plain' AND ${Mms.Part.MSG_ID} IN ($placeholders)"
        queryCursor(uri, projection, selection, args, "${Mms._ID} ASC", showErrors = false) { cursor ->
            previews[cursor.getLongValue(Mms.Part.MSG_ID)] =
                cursor.getStringValue(Mms.Part.TEXT).orEmpty().take(MAX_MESSAGE_LENGTH)
        }
    }
    return previews
}

private fun Context.loadCanonicalAddresses(): Map<Int, String> {
    val addresses = HashMap<Int, String>()
    val uri = Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses")
    val projection = arrayOf(Mms._ID, Mms.Addr.ADDRESS)
    queryCursor(uri, projection, null, null, showErrors = false) { cursor ->
        addresses[cursor.getIntValue(Mms._ID)] = cursor.getStringValue(Mms.Addr.ADDRESS).orEmpty()
    }
    return addresses
}

private fun Context.getMmsRecipientAddress(msgId: Long): String {
    val uri = "${Mms.CONTENT_URI}/$msgId/addr".toUri()
    val projection = arrayOf(Mms.Addr.ADDRESS, Mms.Addr.TYPE)
    return try {
        contentResolver.query(uri, projection, null, null, null)?.use { it.firstMmsRecipient() }.orEmpty()
    } catch (_: SQLiteException) {
        ""
    } catch (_: SecurityException) {
        ""
    } catch (_: IllegalArgumentException) {
        ""
    }
}

private fun Cursor.firstMmsRecipient(): String {
    while (moveToNext()) {
        val type = getIntValue(Mms.Addr.TYPE)
        val address = getStringValue(Mms.Addr.ADDRESS).trim()
        if (address.isNotEmpty() && address != "insert-address-token" && type != PduHeaders.FROM) return address
    }
    return ""
}

private fun Context.loadBatchContactIndex(): Map<String, NamePhoto>? {
    if (!hasPermission(PERMISSION_READ_CONTACTS)) return null
    val index = HashMap<String, NamePhoto>(256)
    val projection = arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME, Phone.PHOTO_URI)
    queryCursorUnsafe(Phone.CONTENT_URI, projection, null, null, null) { cursor ->
        val rawNumber = cursor.getStringValue(Phone.NUMBER).trim()
        val name = cursor.getStringValue(Phone.DISPLAY_NAME).trim()
        if (rawNumber.isEmpty() || name.isEmpty()) return@queryCursorUnsafe
        val photo = cursor.getStringValue(Phone.PHOTO_URI).orEmpty()
        val entry = NamePhoto(name, photo)
        index.putIfAbsent(rawNumber, entry)
        val digits = rawNumber.filter { it.isDigit() }
        if (digits.isNotEmpty()) {
            index.putIfAbsent(digits, entry)
            if (digits.length >= CONTACT_SUFFIX_DIGITS) {
                index.putIfAbsent(digits.takeLast(CONTACT_SUFFIX_DIGITS), entry)
            }
        }
    }
    return index
}

private fun lookupContactFromIndex(index: Map<String, NamePhoto>, address: String): NamePhoto? {
    index[address]?.let { return it }
    val digits = address.filter { it.isDigit() }
    if (digits.isNotEmpty()) {
        index[digits]?.let { return it }
        if (digits.length >= CONTACT_SUFFIX_DIGITS) {
            index[digits.takeLast(CONTACT_SUFFIX_DIGITS)]?.let { return it }
        }
    }
    return null
}

private fun Context.queryCursorUnsafe(
    uri: Uri,
    projection: Array<String>,
    selection: String? = null,
    selectionArgs: Array<String>? = null,
    sortOrder: String? = null,
    callback: (cursor: Cursor) -> Unit,
) {
    val cursor = contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
    cursor?.use {
        if (cursor.moveToFirst()) {
            do {
                callback(cursor)
            } while (cursor.moveToNext())
        }
    }
}

fun Context.getConversationIds(): List<Long> {
    val uri = "${Threads.CONTENT_URI}?simple=true".toUri()
    val projection = arrayOf(Threads._ID)
    val selection = "${Threads.MESSAGE_COUNT} > 0"
    val sortOrder = "${Threads.DATE} ASC"
    val conversationIds = mutableListOf<Long>()
    queryCursor(uri, projection, selection, null, sortOrder, true) { cursor ->
        val id = cursor.getLongValue(Threads._ID)
        conversationIds.add(id)
    }
    return conversationIds
}

// based on https://stackoverflow.com/a/6446831/1967672
@SuppressLint("NewApi")
fun Context.getMmsAttachment(id: Long): MessageAttachment {
    val uri = if (isQPlus()) {
        Mms.Part.CONTENT_URI
    } else {
        "content://mms/part".toUri()
    }

    val projection = arrayOf(
        Mms._ID,
        Mms.Part.CONTENT_TYPE,
        Mms.Part.TEXT
    )
    val selection = "${Mms.Part.MSG_ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    val messageAttachment = MessageAttachment(id, "", arrayListOf())

    var attachmentNames: List<String>? = null
    var attachmentCount = 0
    queryCursor(uri, projection, selection, selectionArgs, showErrors = true) { cursor ->
        val partId = cursor.getLongValue(Mms._ID)
        val mimetype = cursor.getStringValue(Mms.Part.CONTENT_TYPE)
        if (mimetype == "text/plain") {
            messageAttachment.text = cursor
                .getStringValue(Mms.Part.TEXT)
                ?.take(MAX_MESSAGE_LENGTH)
                .orEmpty()
        } else if (mimetype.startsWith("image/") || mimetype.startsWith("video/")) {
            val fileUri = Uri.withAppendedPath(uri, partId.toString())
            messageAttachment.attachments.add(
                Attachment(
                    id = partId,
                    messageId = id,
                    uriString = fileUri.toString(),
                    mimetype = mimetype,
                    width = 0,
                    height = 0,
                    filename = ""
                )
            )
        } else if (mimetype != "application/smil") {
            val attachmentName = attachmentNames?.getOrNull(attachmentCount) ?: ""
            val attachment = Attachment(
                id = partId,
                messageId = id,
                uriString = Uri.withAppendedPath(uri, partId.toString()).toString(),
                mimetype = mimetype,
                width = 0,
                height = 0,
                filename = attachmentName
            )
            messageAttachment.attachments.add(attachment)
            attachmentCount++
        } else {
            val text = cursor.getStringValue(Mms.Part.TEXT)
            attachmentNames = try {
                parseAttachmentNames(text)
            } catch (e: XmlPullParserException) {
                e.printStackTrace()
                null
            }
        }
    }

    return messageAttachment
}

fun Context.getMMS(messageUri: Uri): Message? {
    return getMMS(uri = messageUri).firstOrNull()
}

fun Context.getMessageRecipientAddress(messageId: Long): String {
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.ADDRESS
    )

    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(messageId.toString())

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getStringValue(Sms.ADDRESS)
            }
        }
    } catch (_: Exception) {
    }

    return ""
}

fun Context.getThreadParticipants(
    threadId: Long,
    contactsMap: HashMap<Int, SimpleContact>?,
): ArrayList<SimpleContact> {
    val recipientIds = getThreadRecipientIds(threadId)
    val pairs = recipientIds.zip(getThreadPhoneNumbers(recipientIds)).filter { it.second.isNotBlank() }
    val phoneNumbers = pairs.map { it.second }
    if (phoneNumbers.isEmpty() || phoneNumbers.size != recipientIds.size) {
        return getFallbackThreadParticipants(threadId, contactsMap)
    }
    val cachedPhoneNumbers = ArrayList(phoneNumbers)
    MessagingCache.participantsCache.get(threadId, cachedPhoneNumbers)?.let {
        return it
    }

    val participants = ArrayList<SimpleContact>()
    pairs.forEach { (addressId, number) ->
        val cachedContact = contactsMap?.get(addressId)
        val threadPhoneNumber = cachedContact
            ?.phoneNumbers
            ?.firstOrNull { it.normalizedNumber == number }
        if (cachedContact != null && threadPhoneNumber != null) {
            participants.add(
                cachedContact.copy(
                    phoneNumbers = arrayListOf(threadPhoneNumber.copy()),
                    birthdays = ArrayList(cachedContact.birthdays),
                    anniversaries = ArrayList(cachedContact.anniversaries)
                )
            )
            return@forEach
        }

        val namePhoto = getNameAndPhotoFromPhoneNumber(number)
        val name = namePhoto.name
        val photoUri = namePhoto.photoUri ?: ""
        val phoneNumber = PhoneNumber(number, 0, "", number)
        val contact = SimpleContact(
            rawId = addressId,
            contactId = addressId,
            name = name,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(phoneNumber),
            birthdays = ArrayList(),
            anniversaries = ArrayList()
        )
        participants.add(contact)
    }

    MessagingCache.participantsCache.put(threadId, cachedPhoneNumbers, participants)
    return participants
}

private fun Context.getThreadRecipientIds(threadId: Long): List<Int> {
    val recipientIds = ArrayList<Int>()
    queryCursor(
        uri = "${MmsSms.CONTENT_CONVERSATIONS_URI}?simple=true".toUri(),
        projection = arrayOf(ThreadsColumns.RECIPIENT_IDS),
        selection = "${Mms._ID} = ?",
        selectionArgs = arrayOf(threadId.toString()),
        showErrors = true
    ) { cursor ->
        cursor.getStringValue(ThreadsColumns.RECIPIENT_IDS)
            .split(" ")
            .filter { it.areDigitsOnly() }
            .forEach { recipientIds.add(it.toInt()) }
    }

    return recipientIds
}

private fun Context.getFallbackThreadParticipants(
    threadId: Long,
    contactsMap: HashMap<Int, SimpleContact>?,
): ArrayList<SimpleContact> {
    val addresses = resolveThreadRecipients(threadId).orEmpty()
    if (addresses.isEmpty()) {
        return runCatching {
            messagesDB.getNonRecycledThreadMessages(threadId)
                .firstOrNull { it.participants.isNotEmpty() }?.participants?.let(::ArrayList)
        }.getOrNull() ?: arrayListOf()
    }
    val result = ArrayList<SimpleContact>(addresses.size)
    addresses.forEachIndexed { index, number ->
        val cached = contactsMap?.values?.firstOrNull { contact ->
            contact.phoneNumbers.any { it.normalizedNumber == number }
        }
        if (cached != null) {
            val matched = cached.phoneNumbers.first { it.normalizedNumber == number }
            result.add(cached.copy(rawId = -(index + 1), phoneNumbers = arrayListOf(matched.copy())))
            return@forEachIndexed
        }
        val namePhoto = getNameAndPhotoFromPhoneNumber(number)
        val phoneNumber = PhoneNumber(number, 0, "", number)
        result.add(
            SimpleContact(
                rawId = -(index + 1),
                contactId = -(index + 1),
                name = namePhoto.name.ifBlank { number },
                photoUri = namePhoto.photoUri.orEmpty(),
                phoneNumbers = arrayListOf(phoneNumber),
                birthdays = ArrayList(),
                anniversaries = ArrayList(),
            ),
        )
    }
    return result
}

// An empty set means the provider has no messages, as in a new conversation.
// Null means address evidence is missing, incomplete or conflicting.
internal fun Context.resolveThreadRecipients(threadId: Long): Set<String>? = runCatching {
    val recipientIds = getThreadRecipientIds(threadId)
    val indexed = getThreadPhoneNumbers(recipientIds).filter { it.isNotBlank() }.toSet()
    val completeIndex = indexed.isNotEmpty() && indexed.size == recipientIds.size
    val expectedGroup = conversationsDB.getConversationWithThreadId(threadId)?.isGroupConversation == true
    val sameAddress = mmsAddressMatcher(activeSmsSubscriptionIds()?.singleOrNull())
    val evidence = recentRecipientEvidence(threadId, includeSms = !completeIndex)
    if (completeIndex) {
        // A populated OEM index can still omit group members. Confirm it against
        // recent MMS envelopes before using it as the send target.
        if (expectedGroup && indexed.size < 2) return null
        return indexed.takeIf { addresses ->
            evidence.all { peers -> peers != null && sameThreadRecipients(addresses, peers, sameAddress) }
        }
    }

    val peers = consistentThreadRecipients(evidence, expectedGroup || recipientIds.size > 1, sameAddress)
        ?: return null
    if (peers.size < recipientIds.size || indexed.any { index -> peers.none { sameAddress(index, it) } }) {
        return null
    }
    peers
}.getOrNull()

private fun Context.recentRecipientEvidence(threadId: Long, includeSms: Boolean): List<Set<String>?> {
    val evidence = mutableListOf<Set<String>?>()
    val selection = "${Sms.THREAD_ID} = ?"
    val args = arrayOf(threadId.toString())
    checkNotNull(contentResolver.query(
        Mms.CONTENT_URI.buildUpon().appendQueryParameter("limit", RECENT_MMS_SAMPLE.toString()).build(),
        arrayOf(Mms._ID, Mms.MESSAGE_BOX, Mms.SUBSCRIPTION_ID), selection, args, "${Mms.DATE} DESC",
    )).use { cursor ->
        while (cursor.position + 1 < RECENT_MMS_SAMPLE && cursor.moveToNext()) {
            evidence.add(resolveProviderMmsRecipients(cursor.getLong(0), cursor.getInt(1), cursor.getInt(2)))
        }
    }
    if (!includeSms) return evidence
    checkNotNull(contentResolver.query(
        Sms.CONTENT_URI.buildUpon().appendQueryParameter("limit", RECENT_SMS_SAMPLE.toString()).build(),
        arrayOf(Sms.ADDRESS), selection, args, "${Sms.DATE} DESC",
    )).use { cursor ->
        while (cursor.position + 1 < RECENT_SMS_SAMPLE && cursor.moveToNext()) {
            evidence.add(cursor.getString(0)?.split(ADDRESS_SEPARATOR)?.map(String::trim)
                ?.takeIf { numbers -> numbers.none(String::isBlank) }?.toSet())
        }
    }
    return evidence
}

internal fun consistentThreadRecipients(
    evidence: List<Set<String>?>,
    expectedGroup: Boolean,
    sameAddress: (String, String) -> Boolean,
): Set<String>? {
    if (evidence.isEmpty()) return emptySet<String>().takeUnless { expectedGroup }
    val first = evidence.first()?.takeIf { it.isNotEmpty() } ?: return null
    if (expectedGroup && first.size < 2) return null
    return first.takeIf { evidence.all { peers -> peers != null && sameThreadRecipients(first, peers, sameAddress) } }
}

internal fun sameThreadRecipients(
    first: Collection<String>,
    second: Collection<String>,
    sameAddress: (String, String) -> Boolean,
): Boolean = first.size == second.size &&
    first.all { item -> second.count { sameAddress(item, it) } == 1 } &&
    second.all { item -> first.count { sameAddress(it, item) } == 1 }

internal fun Context.resolveProviderMmsRecipients(messageId: Long, box: Int, subscriptionId: Int): Set<String>? {
    val uri = "${Mms.CONTENT_URI}/$messageId/addr".toUri()
    val projection = arrayOf(Mms.Addr.ADDRESS, Mms.Addr.TYPE)
    val addresses = runCatching {
        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val address = cursor.getString(0) ?: continue
                    add(MmsAddress(address, cursor.getInt(1), 0))
                }
            }
        }
    }.getOrNull() ?: return null
    if (box == Mms.MESSAGE_BOX_INBOX) {
        val senders = addresses.mmsAddressesOfType(PduHeaders.FROM)
        val recipients = addresses.mmsAddressesOfType(PduHeaders.TO, PduHeaders.CC, PduHeaders.BCC)
        // FROM alone does not establish a single-person conversation. A sender
        // listed as a recipient may also be our own line.
        val sameAddress = mmsAddressMatcher(subscriptionId)
        if (recipients.isEmpty() || senders.any { sender -> recipients.any { sameAddress(sender, it) } }) {
            return null
        }
    }
    return resolveMmsPeers(box, addresses, subscriptionId)
}

fun Context.getThreadPhoneNumbers(recipientIds: List<Int>): ArrayList<String> {
    val numbers = ArrayList<String>()
    recipientIds.forEach {
        numbers.add(getPhoneNumberFromAddressId(it))
    }
    return numbers
}

fun Context.getThreadContactNames(
    phoneNumbers: List<String>,
    privateContacts: ArrayList<SimpleContact>,
): ArrayList<String> {
    val names = ArrayList<String>()
    phoneNumbers.forEach { number ->
        if (number.isBlank()) return@forEach
        val name = runCatching {
            SimpleContactsHelper(this).getNameFromPhoneNumber(number)
        }.getOrDefault(number)
        if (name != number) {
            names.add(name)
        } else {
            val privateContact = privateContacts.firstOrNull { it.doesHavePhoneNumber(number) }
            if (privateContact == null) {
                names.add(name)
            } else {
                names.add(privateContact.name)
            }
        }
    }
    return names
}

fun Context.getPhoneNumberFromAddressId(canonicalAddressId: Int): String {
    if (canonicalAddressId <= 0) return ""
    val uri = Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses")
    val projection = arrayOf(
        Mms.Addr.ADDRESS
    )

    val selection = "${Mms._ID} = ?"
    val selectionArgs = arrayOf(canonicalAddressId.toString())
    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getStringValue(Mms.Addr.ADDRESS)
            }
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }
    return ""
}

fun Context.getSuggestedContacts(
    privateContacts: ArrayList<SimpleContact>,
): ArrayList<SimpleContact> {
    val contacts = ArrayList<SimpleContact>()
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.ADDRESS
    )

    val sortOrder = "${Sms.DATE} DESC LIMIT 50"
    val blockedNumbers = getBlockedNumbers()

    queryCursor(uri, projection, null, null, sortOrder, showErrors = true) { cursor ->
        val senderNumber = cursor.getStringValue(Sms.ADDRESS) ?: return@queryCursor
        val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
        var senderName = namePhoto.name
        var photoUri = namePhoto.photoUri ?: ""
        if (isNumberBlocked(senderNumber, blockedNumbers)) {
            return@queryCursor
        } else if (namePhoto.name == senderNumber) {
            if (privateContacts.isNotEmpty()) {
                val privateContact = privateContacts.firstOrNull {
                    it.phoneNumbers.first().normalizedNumber == senderNumber
                }
                if (privateContact != null) {
                    senderName = privateContact.name
                    photoUri = privateContact.photoUri
                } else {
                    return@queryCursor
                }
            } else {
                return@queryCursor
            }
        }

        val phoneNumber = PhoneNumber(senderNumber, 0, "", senderNumber)
        val contact = SimpleContact(
            rawId = 0,
            contactId = 0,
            name = senderName,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(phoneNumber),
            birthdays = ArrayList(),
            anniversaries = ArrayList()
        )
        if (!contacts.map { it.phoneNumbers.first().normalizedNumber.trimToComparableNumber() }
                .contains(senderNumber.trimToComparableNumber())) {
            contacts.add(contact)
        }
    }

    return contacts
}

fun Context.getNameAndPhotoFromPhoneNumber(number: String): NamePhoto {
    if (number.isBlank()) return NamePhoto("", null)
    MessagingCache.namePhoto.get(number)?.let { return it }
    if (!hasPermission(PERMISSION_READ_CONTACTS)) {
        return NamePhoto(number, null)
    }

    val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
    val projection = arrayOf(
        PhoneLookup.DISPLAY_NAME,
        PhoneLookup.PHOTO_URI
    )

    val result = try {
        val cursor = contentResolver.query(uri, projection, null, null, null)
        cursor.use {
            if (cursor?.moveToFirst() == true) {
                val name = cursor.getStringValue(PhoneLookup.DISPLAY_NAME)
                val photoUri = cursor.getStringValue(PhoneLookup.PHOTO_URI)
                NamePhoto(name, photoUri)
            } else {
                NamePhoto(number, null)
            }
        }
    } catch (_: Exception) {
        NamePhoto(number, null)
    }

    MessagingCache.namePhoto.put(number, result)
    return result
}

sealed interface SmsInsertResult {
    data class Saved(val id: Long) : SmsInsertResult
    data object Failed : SmsInsertResult
}

internal fun smsInsertResult(providerId: String?): SmsInsertResult =
    providerId?.toLongOrNull()?.takeIf { it > 0 }?.let(SmsInsertResult::Saved) ?: SmsInsertResult.Failed

fun Context.insertNewSMS(
    address: String,
    subject: String,
    body: String,
    date: Long,
    read: Int,
    threadId: Long,
    type: Int,
    subscriptionId: Int,
): SmsInsertResult {
    val uri = Sms.CONTENT_URI
    val contentValues = ContentValues().apply {
        put(Sms.ADDRESS, address)
        put(Sms.SUBJECT, subject)
        put(Sms.BODY, body)
        put(Sms.DATE, date)
        put(Sms.READ, read)
        put(Sms.THREAD_ID, threadId)
        put(Sms.TYPE, type)
        put(Sms.SUBSCRIPTION_ID, subscriptionId)
    }

    return try {
        val newUri = contentResolver.insert(uri, contentValues)
        smsInsertResult(newUri?.lastPathSegment)
    } catch (_: Exception) {
        SmsInsertResult.Failed
    }
}

fun Context.removeAllArchivedConversations(callback: (() -> Unit)? = null) {
    ensureBackgroundThread {
        try {
            for (conversation in conversationsDB.getAllArchived()) {
                deleteConversation(conversation.threadId)
            }
            toast(R.string.archive_emptied_successfully)
            callback?.invoke()
        } catch (_: Exception) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
        }
    }
}

fun Context.deleteConversation(threadId: Long) {
    var uri = Sms.CONTENT_URI
    val selection = "${Sms.THREAD_ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    try {
        contentResolver.delete(uri, selection, selectionArgs)
    } catch (e: Exception) {
        showErrorToast(e)
    }

    uri = Mms.CONTENT_URI
    try {
        contentResolver.delete(uri, selection, selectionArgs)
    } catch (e: Exception) {
        e.printStackTrace()
    }

    conversationsDB.deleteThreadId(threadId)
    messagesDB.deleteThreadMessages(threadId)
    MessagingCache.participantsCache.remove(threadId)

    if (config.customNotifications.contains(threadId.toString())) {
        config.removeCustomNotificationsByThreadId(threadId)
        notificationManager.deleteNotificationChannel(threadId.toString())
    }
    if(shortcutHelper.getShortcut(threadId) != null) {
        shortcutHelper.removeShortcutForThread(threadId)
    }
}

fun Context.checkAndDeleteOldRecycleBinMessages(callback: (() -> Unit)? = null) {
    if (
        config.useRecycleBin
        && config.lastRecycleBinCheck < System.currentTimeMillis() - DAY_SECONDS * 1000
    ) {
        config.lastRecycleBinCheck = System.currentTimeMillis()
        ensureBackgroundThread {
            try {
                messagesDB.getOldRecycleBinEntriesWithMessages(
                    timestamp = System.currentTimeMillis() - MONTH_SECONDS * 1000L
                ).forEach { entry ->
                    deleteMessage(entry.id, entry.source == 1)
                }
                callback?.invoke()
            } catch (_: Exception) {
            }
        }
    }
}

fun Context.emptyMessagesRecycleBin() {
    for (entry in messagesDB.getAllRecycleBinEntriesWithMessages()) {
        deleteMessage(entry.id, entry.source == 1)
    }
}

fun Context.emptyMessagesRecycleBinForConversation(threadId: Long) {
    for (entry in messagesDB.getRecycleBinEntriesForThread(threadId)) {
        deleteMessage(entry.id, entry.source == 1)
    }
}

fun Context.restoreAllMessagesFromRecycleBinForConversation(threadId: Long) {
    messagesDB.deleteThreadMessagesFromRecycleBin(threadId)
}

fun Context.moveMessageToRecycleBin(message: Message) {
    try {
        messagesDB.moveToRecycleBin(message, System.currentTimeMillis())
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.restoreMessageFromRecycleBin(id: Long, isMms: Boolean) {
    try {
        messagesDB.deleteFromRecycleBin(id, isMms)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.updateConversationArchivedStatus(threadId: Long, archived: Boolean) {
    val uri = Threads.CONTENT_URI
    val values = ContentValues().apply {
        put(Threads.ARCHIVED, archived)
    }
    val selection = "${Threads._ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    try {
        contentResolver.update(uri, values, selection, selectionArgs)
    } catch (sqliteException: SQLiteException) {
        if (
            sqliteException.message?.contains("no such column: archived") == true
            && config.isArchiveAvailable
        ) {
            config.isArchiveAvailable = false
            return
        } else {
            throw sqliteException
        }
    }
    if (archived) {
        conversationsDB.moveToArchive(threadId)
    } else {
        conversationsDB.unarchive(threadId)
    }
}

fun Context.deleteMessage(id: Long, isMMS: Boolean) {
    val uri = if (isMMS) Mms.CONTENT_URI else Sms.CONTENT_URI
    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    try {
        contentResolver.delete(uri, selection, selectionArgs)
        messagesDB.delete(id, isMMS)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.deleteScheduledMessage(messageId: Long) {
    try {
        synchronized(org.fossify.messages.messaging.scheduleMutationLock) {
            messagesDB.deleteScheduled(messageId)
            cancelScheduleSendPendingIntent(messageId)
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.markMessageRead(id: Long, isMMS: Boolean) {
    val uri = if (isMMS) Mms.CONTENT_URI else Sms.CONTENT_URI
    val contentValues = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    contentResolver.update(uri, contentValues, selection, selectionArgs)
    messagesDB.markRead(id, isMMS)
}

fun Context.markThreadMessagesRead(threadId: Long) {
    val id = threadId.toString()

    val smsValues = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    val smsSelection = "${Sms.THREAD_ID}=? AND ${Sms.TYPE}=? AND (${Sms.READ}=? OR ${Sms.SEEN}=?)"
    val smsArgs = arrayOf(id, Sms.MESSAGE_TYPE_INBOX.toString(), "0", "0")
    contentResolver.update(Sms.CONTENT_URI, smsValues, smsSelection, smsArgs)

    val mmsValues = ContentValues().apply {
        put(Mms.READ, 1)
        put(Mms.SEEN, 1)
    }
    val mmsSelection = "${Mms.THREAD_ID}=? AND ${Mms.MESSAGE_BOX}=? AND (${Mms.READ}=? OR ${Mms.SEEN}=?)"
    val mmsArgs = arrayOf(id, Mms.MESSAGE_BOX_INBOX.toString(), "0", "0")
    contentResolver.update(Mms.CONTENT_URI, mmsValues, mmsSelection, mmsArgs)

    messagesDB.markThreadRead(threadId)
    conversationsDB.markRead(threadId)
}

fun Context.markThreadMessagesUnread(threadId: Long) {
    arrayOf(Sms.CONTENT_URI, Mms.CONTENT_URI).forEach { uri ->
        val contentValues = ContentValues().apply {
            put(Sms.READ, 0)
            put(Sms.SEEN, 0)
        }
        val selection = "${Sms.THREAD_ID} = ?"
        val selectionArgs = arrayOf(threadId.toString())
        contentResolver.update(uri, contentValues, selection, selectionArgs)
    }
    conversationsDB.markUnread(threadId)
} 

@SuppressLint("NewApi")
fun Context.getThreadId(address: String): Long {
    return try {
        Threads.getOrCreateThreadId(this, address)
    } catch (_: Exception) {
        0L
    }
}

@SuppressLint("NewApi")
fun Context.getThreadId(addresses: Set<String>): Long {
    return try {
        Threads.getOrCreateThreadId(this, addresses)
    } catch (_: Exception) {
        0L
    }
}

fun Context.showReceivedMessageNotification(
    messageId: Long,
    isMms: Boolean,
    address: String,
    senderName: String,
    body: String,
    threadId: Long,
    bitmap: Bitmap?,
    subscriptionId: Int = -1,
) {
    Handler(Looper.getMainLooper()).post {
        notificationHelper.showMessageNotification(
            messageId = messageId,
            isMms = isMms,
            address = address,
            body = body,
            threadId = threadId,
            bitmap = bitmap,
            sender = senderName,
            subscriptionId = subscriptionId,
        )
    }
}

fun Context.getNameFromAddress(address: String, privateCursor: Cursor?): String {
    var sender = getNameAndPhotoFromPhoneNumber(address).name
    if (address == sender) {
        val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
        sender = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }?.name ?: address
    }
    return sender
}

fun Context.getContactFromAddress(address: String, callback: ((contact: SimpleContact?) -> Unit)) {
    val privateCursor = getMyContactsCursor(false, true)
    SimpleContactsHelper(this).getAvailableContacts(false) {
        val contact = it.firstOrNull { it.doesHavePhoneNumber(address) }
        if (contact == null) {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            val privateContact = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }
            callback(privateContact)
        } else {
            callback(contact)
        }
    }
}

fun Context.getNotificationBitmap(photoUri: String): Bitmap? {
    val size = resources.getDimension(R.dimen.notification_large_icon_size).toInt()
    if (photoUri.isEmpty()) {
        return null
    }

    val options = RequestOptions()
        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
        .centerCrop()

    return try {
        Glide.with(this)
            .asBitmap()
            .load(photoUri)
            .apply(options)
            .apply(RequestOptions.circleCropTransform())
            .into(size, size)
            .get()
    } catch (_: Exception) {
        null
    }
}

fun Context.removeDiacriticsIfNeeded(text: String): String {
    return if (config.useSimpleCharacters) text.normalizeString() else text
}

fun Context.getSmsDraft(threadId: Long): String {
    val draft = try {
        draftsDB.getDraftById(threadId)
    } catch (_: Exception) {
        null
    }

    return draft?.body.orEmpty()
}

fun Context.getAllDrafts(): HashMap<Long, String> {
    val drafts = HashMap<Long, String>()
    try {
        draftsDB.getAll().forEach {
            drafts[it.threadId] = it.body
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }

    return drafts
}

fun Context.saveSmsDraft(body: String, threadId: Long) {
    val draft = Draft(
        threadId = threadId,
        body = body,
        date = System.currentTimeMillis()
    )

    try {
        draftsDB.insertOrUpdate(draft)
    } catch (e: Exception) {
        e.printStackTrace()
        showErrorToast(e)
    }
}

fun Context.deleteSmsDraft(threadId: Long) {
    try {
        draftsDB.delete(threadId)
    } catch (e: Exception) {
        e.printStackTrace()
        showErrorToast(e)
    }
}

fun Context.updateLastConversationMessage(threadId: Long) {
    updateLastConversationMessage(setOf(threadId))
}

fun Context.updateLastConversationMessage(threadIds: Iterable<Long>) {
    // update the date and the snippet of the threads, by triggering the
    // following Android code (which runs even if no messages are deleted):
    // https://android.googlesource.com/platform/packages/providers/TelephonyProvider/+/android14-release/src/com/android/providers/telephony/MmsSmsProvider.java#1409
    val uri = Threads.CONTENT_URI
    val selection =
        "1 = 0" // always-false condition, because we don't actually want to delete any messages
    try {
        contentResolver.delete(uri, selection, null)
        for (threadId in threadIds) {
            getConversations(threadId).firstOrNull()?.let { insertOrUpdateConversation(it) }
        }
    } catch (_: Exception) {
    }
}

fun Context.getFileSizeFromUri(uri: Uri): Long {
    val assetFileDescriptor = try {
        contentResolver.openAssetFileDescriptor(uri, "r")
    } catch (_: FileNotFoundException) {
        null
    }

    // uses ParcelFileDescriptor#getStatSize underneath if failed
    val length = assetFileDescriptor?.use { it.length } ?: FILE_SIZE_NONE
    if (length != -1L) {
        return length
    }

    // if "content://" uri scheme, try contentResolver table
    if (uri.scheme.equals(ContentResolver.SCHEME_CONTENT)) {
        return contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                // maybe shouldn't trust ContentResolver for size:
                // https://stackoverflow.com/questions/48302972/content-resolver-returns-wrong-size
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex == -1) {
                    return@use FILE_SIZE_NONE
                }
                cursor.moveToFirst()
                return try {
                    cursor.getLong(sizeIndex)
                } catch (_: Throwable) {
                    FILE_SIZE_NONE
                }
            } ?: FILE_SIZE_NONE
    } else {
        return FILE_SIZE_NONE
    }
}

// fix a glitch at enabling Release version minifying from 5.12.3
// reset messages in 5.14.3 again, as PhoneNumber is no longer minified
// reset messages in 5.19.1 again, as SimpleContact is no longer minified
fun Context.clearAllMessagesIfNeeded(callback: () -> Unit) {
    if (!config.wasDbCleared) {
        ensureBackgroundThread {
            messagesDB.deleteAll()
            config.wasDbCleared = true
            Handler(Looper.getMainLooper()).post(callback)
        }
    } else {
        callback()
    }
}

fun Context.subscriptionManagerCompat(): SubscriptionManager {
    return getSystemService(SubscriptionManager::class.java)
}

fun Context.insertOrUpdateConversation(
    conversation: Conversation,
    cachedConv: Conversation? = conversationsDB.getConversationWithThreadId(conversation.threadId),
) {
    var updatedConv = conversation
    if (cachedConv != null && cachedConv.usesCustomTitle) {
        updatedConv = updatedConv.copy(
            title = cachedConv.title,
            usesCustomTitle = true
        )
    }
    conversationsDB.insertOrUpdate(updatedConv)
}

fun Context.renameConversation(conversation: Conversation, newTitle: String): Conversation {
    val updatedConv = conversation.copy(title = newTitle, usesCustomTitle = true)
    try {
        conversationsDB.insertOrUpdate(updatedConv)
        ensureBackgroundThread {
            shortcutHelper.createOrUpdateShortcut(updatedConv)
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return updatedConv
}

fun Context.createTemporaryThread(
    message: Message,
    threadId: Long = generateRandomId(),
    cachedConv: Conversation?,
) {
    val simpleContactHelper = SimpleContactsHelper(this)
    val addresses = message.participants.getAddresses()
    val photoUri = if (addresses.size == 1) {
        simpleContactHelper.getPhotoUriFromPhoneNumber(addresses.first())
    } else {
        ""
    }

    val title = if (cachedConv != null && cachedConv.usesCustomTitle) {
        cachedConv.title
    } else {
        message.participants.getThreadTitle()
    }

    val conversation = Conversation(
        threadId = threadId,
        snippet = message.body,
        date = message.date,
        read = true,
        title = title,
        photoUri = photoUri,
        isGroupConversation = addresses.size > 1,
        phoneNumber = addresses.first(),
        isScheduled = true,
        usesCustomTitle = cachedConv?.usesCustomTitle == true,
        isArchived = false,
        unreadCount = 0,
    )
    try {
        conversationsDB.insertOrUpdate(conversation)
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

fun Context.updateScheduledMessagesThreadId(messages: List<Message>, newThreadId: Long) {
    synchronized(org.fossify.messages.messaging.scheduleMutationLock) {
        messages.filter { it.isScheduled }.forEach { message ->
            messagesDB.moveScheduledMessage(message.id, message.threadId, newThreadId)
        }
    }
}

fun Context.recoverOrphanedScheduledOutbox() {
    val changedOutbox = synchronized(org.fossify.messages.messaging.scheduleMutationLock) {
        val scheduledMessages = try {
            messagesDB.getAllScheduledMessages()
        } catch (_: Exception) {
            return
        }

        var updated = false
        scheduledMessages
            .filter { org.fossify.messages.messaging.shouldRecoverOrphanedOutbox(it) }
            .forEach { message ->
                if (messagesDB.changeScheduledType(
                        message.id,
                        message.threadId,
                        Sms.MESSAGE_TYPE_OUTBOX,
                        Sms.MESSAGE_TYPE_FAILED,
                    ) > 0
                ) {
                    updated = true
                }
            }
        updated
    }
    if (changedOutbox) {
        refreshMessages()
        refreshConversations()
    }
}

fun Context.rescheduleAllScheduledMessages() {
    synchronized(org.fossify.messages.messaging.scheduleMutationLock) {
        val scheduled = runCatching { messagesDB.getAllScheduledMessages() }.getOrElse { return }
        scheduled.filter { it.type == Sms.MESSAGE_TYPE_QUEUED }.forEach { message ->
            runCatching { scheduleMessage(message) }
        }
    }
}

fun Context.getDefaultKeyboardHeight(): Int {
    return resources.getDimensionPixelSize(R.dimen.default_keyboard_height)
}

fun Context.shouldUnarchive(): Boolean {
    return config.isArchiveAvailable && !config.keepConversationsArchived
}

fun Context.copyToUri(src: Uri, dst: Uri) {
    checkNotNull(contentResolver.openInputStream(src)).use { input ->
        checkNotNull(contentResolver.openOutputStream(dst, "rwt")).use { output ->
            input.copyTo(output)
        }
    }
}
