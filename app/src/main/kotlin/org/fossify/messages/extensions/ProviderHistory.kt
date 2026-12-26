package org.fossify.messages.extensions

import org.fossify.messages.models.Message

internal enum class HistorySource(val millisPerUnit: Long) {
    SMS(1), MMS(1_000);
}

internal data class ProviderHistoryKey(
    val source: HistorySource,
    val rawDate: Long,
    val id: Long,
) : Comparable<ProviderHistoryKey> {
    val millis get() = rawDate * source.millisPerUnit

    override fun compareTo(other: ProviderHistoryKey): Int =
        compareValuesBy(this, other, { it.millis }, { it.source }, { it.id })

    fun cutoff() = HistoryCutoff(rawDate, id)
}

internal data class HistoryCutoff(val date: Long, val id: Long) {
    fun selection(dateColumn: String, idColumn: String): Pair<String, List<String>> =
        "($dateColumn < ? OR ($dateColumn = ? AND $idColumn < ?))" to
            listOf(date.toString(), date.toString(), id.toString())

    fun isAfter(row: ProviderHistoryKey): Boolean =
        row.rawDate < date || (row.rawDate == date && row.id < id)
}

internal data class ProviderHistoryRow(val key: ProviderHistoryKey, val message: Message?)

internal data class ProviderSourceCursor(
    val cutoff: HistoryCutoff? = null,
    val exhausted: Boolean = false,
)

internal data class ProviderHistoryCursor(
    val sms: ProviderSourceCursor = ProviderSourceCursor(),
    val mms: ProviderSourceCursor = ProviderSourceCursor(),
)

internal data class ProviderHistoryPage(val messages: List<Message>, val next: ProviderHistoryCursor?)

internal sealed interface ThreadHistoryCursor {
    data class Provider(val cursor: ProviderHistoryCursor) : ThreadHistoryCursor
    data class Cached(val date: Long, val isMms: Int, val id: Long) : ThreadHistoryCursor
}

internal data class ThreadHistoryPage(val messages: List<Message>, val next: ThreadHistoryCursor?)

private data class HistoryCandidate(val row: ProviderHistoryRow, val previousCutoff: HistoryCutoff?)

private data class HistorySourcePage(
    val candidates: List<HistoryCandidate>,
    val next: ProviderSourceCursor,
) {
    fun cursorAfter(consumed: Int): ProviderSourceCursor {
        // Every page checks current visibility, so leave unconsumed candidates for the next query.
        val firstUnconsumed = candidates.getOrNull(consumed) ?: return next
        return ProviderSourceCursor(firstUnconsumed.previousCutoff)
    }
}

internal fun loadProviderHistoryPage(
    before: ProviderHistoryCursor?,
    limit: Int,
    readBatch: (HistorySource, HistoryCutoff?, Int) -> List<ProviderHistoryRow>,
): ProviderHistoryPage {
    require(limit > 0)
    val cursor = before ?: ProviderHistoryCursor()
    val sms = collectHistoryCandidates(HistorySource.SMS, cursor.sms, limit, readBatch)
    val mms = collectHistoryCandidates(HistorySource.MMS, cursor.mms, limit, readBatch)
    val page = (sms.candidates + mms.candidates).sortedByDescending { it.row.key }.take(limit)
    val consumedSms = page.count { it.row.key.source == HistorySource.SMS }
    val next = ProviderHistoryCursor(sms.cursorAfter(consumedSms), mms.cursorAfter(page.size - consumedSms))
    return ProviderHistoryPage(
        messages = page.asReversed().map { checkNotNull(it.row.message) },
        next = next.takeUnless { it.sms.exhausted && it.mms.exhausted },
    )
}

private fun collectHistoryCandidates(
    source: HistorySource,
    cursor: ProviderSourceCursor,
    limit: Int,
    readBatch: (HistorySource, HistoryCutoff?, Int) -> List<ProviderHistoryRow>,
): HistorySourcePage {
    if (cursor.exhausted) return HistorySourcePage(emptyList(), cursor)

    val candidates = ArrayList<HistoryCandidate>(limit)
    var cutoff = cursor.cutoff
    var exhausted = false
    while (candidates.size < limit) {
        val previousCutoff = cutoff
        val rows = readBatch(source, cutoff, limit)
        val iterator = rows.iterator()
        while (candidates.size < limit && iterator.hasNext()) {
            val row = iterator.next()
            if (cutoff?.isAfter(row.key) == false) continue
            val before = cutoff
            cutoff = row.key.cutoff()
            if (row.message != null) candidates.add(HistoryCandidate(row, before))
        }
        // If a provider ignores the range, stop when its cursor stops advancing.
        exhausted = cutoff == previousCutoff || (rows.size < limit && cutoff == rows.lastOrNull()?.key?.cutoff())
        if (exhausted) break
    }
    return HistorySourcePage(candidates, ProviderSourceCursor(cutoff, exhausted))
}
