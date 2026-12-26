package org.fossify.messages.helpers

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.core.net.toUri

internal fun Intent.copySharedAttachmentsTo(thread: Intent) {
    when (action) {
        Intent.ACTION_SEND -> {
            val uri = IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
            if (uri != null) thread.putExtra(THREAD_ATTACHMENT_URI, uri.toString())
        }
        Intent.ACTION_SEND_MULTIPLE -> {
            val uris = attachmentList(Intent.EXTRA_STREAM)
            if (uris.isNotEmpty()) thread.putParcelableArrayListExtra(THREAD_ATTACHMENT_URIS, ArrayList(uris))
        }
    }
}

internal fun Intent.threadAttachments(): List<Uri> {
    val single = getStringExtra(THREAD_ATTACHMENT_URI)
    return if (!single.isNullOrBlank()) listOf(single.toUri()) else attachmentList(THREAD_ATTACHMENT_URIS)
}

private fun Intent.attachmentList(key: String): List<Uri> {
    // Older Android versions do not check the type of each Parcelable in the list.
    val values: List<*>? = IntentCompat.getParcelableArrayListExtra(this, key, Uri::class.java)
    return values.orEmpty().filterIsInstance<Uri>()
}
