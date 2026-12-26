package org.fossify.messages.extensions

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.core.net.toUri
import java.util.PriorityQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getBlockedNumbers
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.helpers.isQPlus
import org.fossify.messages.models.MessageIdentity
import org.fossify.messages.models.SearchResult

internal const val SEARCH_LIMIT = 200
private const val ADDRESS_COLUMN = 3
private const val BODY_COLUMN = 4
private const val MMS_BATCH = 100
private const val PREVIEW_PREFIX = 6
private const val PREVIEW_SUFFIX = 60

internal fun literalPattern(text: String) =
    "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"

internal fun matchPreview(text: String, term: String): String {
    val match = text.indexOf(term, ignoreCase = true).coerceAtLeast(0)
    val start = (match - PREVIEW_PREFIX).coerceAtLeast(0)
    val end = (match + term.length + PREVIEW_SUFFIX).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end).replace('\n', ' ')
}

internal data class SearchPage(val results: ArrayList<SearchResult>, val partial: Boolean, val limited: Boolean)

private data class Hit(
    val identity: MessageIdentity,
    val thread: Long,
    val millis: Long,
    val address: String,
    val snippet: String,
)

private val oldestFirst = compareBy<Hit>({ it.millis }, { it.identity.isMms }, { it.identity.id })

/** Search system history without importing full conversations into Room or decoding MMS attachments. */
internal class MessageSearch(private val context: Context, private val term: String) {
    private val pattern = literalPattern(term)
    private val hits = PriorityQueue(oldestFirst)
    private val blocked = context.getBlockedNumbers()
    private val blockedByAddress = HashMap<String, Boolean>()
    private val recycled = context.messagesDB.getRecycleBinEntries().mapTo(HashSet()) {
        MessageIdentity(it.id, it.source == 1)
    }

    suspend fun run(): SearchPage {
        val smsRead = tryProvider { searchSms() }
        val mmsRead = tryProvider { searchMms() }
        // Scheduled messages live only in Room. Failed providers fall back to visible cache.
        context.messagesDB.getMessagesWithText(pattern, !smsRead, !mmsRead, SEARCH_LIMIT + 1).forEach {
            add(Hit(it.identity, it.threadId, it.millis(), it.senderPhoneNumber, matchPreview(it.body, term)))
        }
        return render(!smsRead || !mmsRead)
    }

    private fun add(hit: Hit) {
        if (hit.identity in recycled || hit.thread <= 0) return
        if (hit.address.isNotBlank() && blockedByAddress.getOrPut(hit.address) {
                context.isNumberBlocked(hit.address, blocked)
            }) return
        hits.add(hit)
        if (hits.size > SEARCH_LIMIT + 1) hits.remove()
    }

    private suspend fun searchSms() {
        val projection = arrayOf(Sms._ID, Sms.THREAD_ID, Sms.DATE, Sms.ADDRESS, Sms.BODY)
        val cursor = context.contentResolver.query(
            Sms.CONTENT_URI, projection, "body LIKE ? ESCAPE '!'", arrayOf(pattern), "date DESC, _id DESC"
        )
        checkNotNull(cursor).use {
            while (it.moveToNext() && hits.size <= SEARCH_LIMIT) {
                currentCoroutineContext().ensureActive()
                val address = it.getString(ADDRESS_COLUMN)?.takeIf(String::isNotBlank) ?: continue
                add(Hit(MessageIdentity(it.getLong(0), false), it.getLong(1), it.getLong(2), address,
                    matchPreview(it.getString(BODY_COLUMN), term)))
            }
        }
    }

    private suspend fun searchMms() {
        val uri = if (isQPlus()) Mms.Part.CONTENT_URI else "content://mms/part".toUri()
        val parts = context.contentResolver.query(
            uri, arrayOf(Mms.Part.MSG_ID, Mms.Part.TEXT), "ct = ? AND text LIKE ? ESCAPE '!'",
            arrayOf("text/plain", pattern), "mid DESC"
        )
        checkNotNull(parts).use {
            val batch = linkedMapOf<Long, String>()
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val id = it.getLong(0)
                if (batch.size >= MMS_BATCH && id !in batch) {
                    addMmsBatch(batch)
                    batch.clear()
                }
                batch[id] = matchPreview(it.getString(1), term)
            }
            if (batch.isNotEmpty()) addMmsBatch(batch)
        }
    }

    private fun addMmsBatch(parts: Map<Long, String>) {
        val args = parts.keys.map { it.toString() }.toTypedArray()
        val cursor = context.contentResolver.query(
            Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.THREAD_ID, Mms.DATE),
            "_id IN (" + args.joinToString(",") { "?" } + ")", args, null,
        )
        checkNotNull(cursor).use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                val address = if (blocked.isEmpty()) "" else context.getMMSSender(id)
                add(Hit(MessageIdentity(id, true), it.getLong(1), it.getLong(2) * 1000, address, parts.getValue(id)))
            }
        }
    }

    private fun render(partial: Boolean): SearchPage {
        val dao = context.conversationsDB
        val conversations = dao.getConversationsWithText(pattern, SEARCH_LIMIT + 1)
        val results = ArrayList<SearchResult>()
        conversations.take(SEARCH_LIMIT).forEach {
            results.add(SearchResult(-1, it.title, it.phoneNumber, date(it.date * 1000L), it.threadId, it.photoUri))
        }
        val ordered = hits.sortedWith(oldestFirst.reversed()).distinctBy { it.identity }
        val threads = dao.getConversationsById(ordered.map { it.thread }.distinct()).associateBy { it.threadId }
        ordered.take(SEARCH_LIMIT).forEach {
            val thread = threads[it.thread]
            val title = thread?.title ?: it.address.takeIf(String::isNotBlank) ?: context.getMMSSender(it.identity.id)
            results.add(SearchResult(
                it.identity.id, title, it.snippet, date(it.millis), it.thread, thread?.photoUri.orEmpty(),
                it.identity.isMms, it.identity.isScheduled,
            ))
        }
        return SearchPage(results, partial, ordered.size > SEARCH_LIMIT || conversations.size > SEARCH_LIMIT)
    }

    private fun date(millis: Long) =
        millis.formatDateOrTime(context = context, hideTimeOnOtherDays = true, showCurrentYear = true)

    private inline fun tryProvider(query: () -> Unit): Boolean = try {
        query()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        false
    }
}
