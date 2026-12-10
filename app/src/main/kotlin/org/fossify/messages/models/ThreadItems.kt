package org.fossify.messages.models

/**
 * Thread item representations for the main thread recyclerview. [Message] is also a [ThreadItem]
 */
sealed class ThreadItem {
    data class ThreadDateTime(val date: Int, val simID: String) : ThreadItem()
    data class ThreadError(val identity: MessageIdentity, val messageText: String) : ThreadItem()
    data class ThreadSent(val identity: MessageIdentity, val delivered: Boolean) : ThreadItem()
    data class ThreadSending(val identity: MessageIdentity) : ThreadItem()
}
