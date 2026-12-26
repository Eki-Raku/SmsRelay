package com.raku.smsrelay

import android.content.Intent
import android.net.Uri
import org.fossify.messages.helpers.SmsIntentParser
import org.fossify.messages.helpers.THREAD_ATTACHMENT_URI
import org.fossify.messages.helpers.copySharedAttachmentsTo
import org.fossify.messages.helpers.threadAttachments
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposeIntentTest {
    @Test
    fun singleAndMultipleSharesPreserveOrderAndMissingStreamsAreIgnored() {
        val a = Uri.parse("content://example.invalid/a")
        val b = Uri.parse("content://example.invalid/b")
        fun attachments(share: Intent): List<Uri> {
            val target = Intent()
            share.copySharedAttachmentsTo(target)
            return target.threadAttachments()
        }

        assertEquals(listOf(a), attachments(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, a)))
        val multi = Intent(Intent.ACTION_SEND_MULTIPLE)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(a, b))
        assertEquals(listOf(a, b), attachments(multi))
        assertEquals(emptyList<Uri>(), attachments(Intent(Intent.ACTION_SEND)))
        assertEquals(emptyList<Uri>(), Intent().putExtra(THREAD_ATTACHMENT_URI, null as String?).threadAttachments())
    }

    @Test
    fun opaqueSmsLinksKeepTheirDraftAndCountryCode() {
        val uri = Uri.parse("smsto:%2B15550100000?body=A%2BB%20%26%20C")
        assertEquals("A+B & C" to "+15550100000", SmsIntentParser.parse(Intent(Intent.ACTION_SENDTO, uri)))
    }

    @Test
    fun draftTextIsDecodedOnceAndExplicitExtrasStillWin() {
        val uri = Uri.parse("sms:123,456?subject=Ignored&body=100%25%20%252B")
        val intent = Intent(Intent.ACTION_VIEW, uri)
        assertEquals("100% %2B" to "123;456", SmsIntentParser.parse(intent))
        intent.putExtra("sms_body", "Manual")
        assertEquals("Manual" to "123;456", SmsIntentParser.parse(intent))
    }
}
