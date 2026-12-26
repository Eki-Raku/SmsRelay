package org.fossify.messages.extensions

import org.fossify.messages.models.Conversation

private const val MAX_EXCLUDED_THREADS = 800

internal class SummarySelection(val sql: String, val args: Array<String>, val excludesComplete: Boolean)

/** Missing thread IDs must always be eligible for the supplementary provider scan. */
internal fun summarySelection(
    threadId: Long?,
    conversations: List<Conversation>,
    hasRecycleMarkers: Boolean,
): SummarySelection? {
    if (threadId != null) return SummarySelection("thread_id = ?", arrayOf(threadId.toString()), false)
    if (hasRecycleMarkers) return null
    val ids = conversations.asSequence().filter { it.read && it.snippet.isNotEmpty() }
        .map { it.threadId.toString() }.take(MAX_EXCLUDED_THREADS).toList()
    return ids.takeIf { it.isNotEmpty() }?.let {
        val placeholders = it.joinToString(",") { "?" }
        SummarySelection("thread_id NOT IN ($placeholders)", it.toTypedArray(), true)
    }
}
