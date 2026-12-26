package com.raku.smsrelay.receiver

import android.content.Context
import android.content.Intent
import com.raku.smsrelay.RelayRuntime
import org.fossify.commons.models.SimpleContact
import org.fossify.messages.extensions.HistorySource
import org.fossify.messages.extensions.ProviderHistoryKey
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.insertOrUpdateConversation
import org.fossify.messages.helpers.ReceiverUtils
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.Draft
import org.fossify.messages.models.MessageIdentity

data class SupplementarySmsRow(
    val threadId: Long,
    val address: String,
    val body: String,
    val rawDate: Long,
    val read: Boolean,
    val isMms: Boolean = false,
    val peers: Set<String> = emptySet(),
)

internal data class ProviderConversationRow(
    val threadId: Long,
    val key: ProviderHistoryKey,
    val read: Boolean,
    val incoming: Boolean,
    val messageType: Int,
)

internal class SupplementaryConversationIndex(private val recycled: Set<MessageIdentity>) {
    val latestByThread = HashMap<Long, ProviderConversationRow>()
    val unreadCounts = HashMap<Long, Int>()
    val recycledThreads = HashSet<Long>()

    fun headsNeedingPreview(
        indexedThreads: Set<Long>,
        emptyOrRecycledThreads: Set<Long>,
    ): List<ProviderConversationRow> =
        latestByThread.values.filter { it.threadId !in indexedThreads || it.threadId in emptyOrRecycledThreads }

    fun add(row: ProviderConversationRow) {
        if (row.threadId <= 0) return
        val isMms = row.key.source == HistorySource.MMS
        if (MessageIdentity(row.key.id, isMms) in recycled) {
            recycledThreads.add(row.threadId)
            return
        }
        if (row.incoming && !row.read) {
            unreadCounts[row.threadId] = (unreadCounts[row.threadId] ?: 0) + 1
        }
        val previous = latestByThread[row.threadId]
        if (previous == null || row.key > previous.key) latestByThread[row.threadId] = row
    }
}

/**
 * Unified coordinator for SMS broadcast intake, fallback conversation synthesis,
 * and Telephony timestamp normalization across dual/OEM messaging providers.
 */
object SmsIntakeCoordinator {

    private const val MILLIS_THRESHOLD = 10_000_000_000L

    suspend fun handleFallbackBroadcast(context: Context, intent: Intent) {
        val relay = RelayRuntime.get(context)
        if (relay.smsRoleManager.isHeld()) return
        val parsed = SmsParser.parse(context, intent) ?: return
        if (ReceiverUtils.isBlockedSms(context, parsed.sender, parsed.body)) return
        relay.forwardIngress.accept(parsed)
    }

    fun upsertDeliveredConversation(
        context: Context,
        threadId: Long,
        address: String,
        body: String,
        dateMillis: Long,
        senderName: String,
        photoUri: String,
    ) {
        val resolved = context.getConversations(threadId).firstOrNull()
        val target = resolved ?: Conversation(
            threadId = threadId,
            snippet = body,
            date = normalizeTelephonySeconds(dateMillis),
            read = false,
            title = senderName.ifBlank { address },
            photoUri = photoUri,
            isGroupConversation = false,
            phoneNumber = address,
            isArchived = false,
            unreadCount = 1,
        )
        runCatching { context.insertOrUpdateConversation(target) }
    }

    internal fun normalizeTelephonySeconds(rawDate: Long): Int {
        if (rawDate <= 0L) return 0
        val seconds = if (rawDate >= MILLIS_THRESHOLD) rawDate / 1000L else rawDate
        return seconds.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    internal fun buildSupplementaryConversations(
        existingThreadIds: Set<Long>,
        latestRows: Collection<SupplementarySmsRow>,
        unreadCounts: Map<Long, Int>,
        draftsByThread: Map<Long, Draft>,
        isBlocked: (address: String) -> Boolean,
        resolveTitle: (address: String) -> String,
        resolvePhotoUri: (address: String) -> String,
    ): List<Conversation> {
        val result = ArrayList<Conversation>()
        for (row in latestRows) {
            val address = row.address.trim()
            val alreadyIndexed = row.threadId <= 0L || row.threadId in existingThreadIds
            if (alreadyIndexed || address.isEmpty() || isBlocked(address)) continue

            val unreadCount = unreadCounts[row.threadId] ?: 0
            val read = row.read && unreadCount == 0
            val draft = draftsByThread[row.threadId]
            val dateSec = if (draft != null) {
                normalizeTelephonySeconds(draft.date)
            } else {
                normalizeTelephonySeconds(row.rawDate)
            }
            val participants = row.peers.ifEmpty { setOf(address) }
            val title = participants.joinToString(", ") { resolveTitle(it).ifBlank { it } }
            val photoUri = if (participants.size == 1) resolvePhotoUri(participants.first()) else ""

            result.add(
                Conversation(
                    threadId = row.threadId,
                    snippet = row.body,
                    date = dateSec,
                    read = read,
                    title = title,
                    photoUri = photoUri,
                    isGroupConversation = participants.size > 1,
                    phoneNumber = participants.first(),
                    isArchived = false,
                    unreadCount = unreadCount,
                ),
            )
        }
        return result
    }

    fun resolveContactTitle(
        address: String,
        privateContacts: List<SimpleContact>,
        lookupName: (String) -> String,
    ): String {
        if (address.isBlank()) return ""
        val lookedUp = lookupName(address)
        if (lookedUp.isNotBlank() && lookedUp != address) return lookedUp
        val privateMatch = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }
        return privateMatch?.name?.takeIf { it.isNotBlank() } ?: address
    }
}
