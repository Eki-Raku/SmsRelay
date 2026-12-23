package com.raku.smsrelay.receiver

import org.fossify.messages.extensions.HistorySource
import org.fossify.messages.extensions.ProviderHistoryKey
import org.fossify.messages.models.Draft
import org.fossify.messages.models.MessageIdentity
import org.junit.Assert.assertEquals
import org.junit.Test

class SmsIntakeCoordinatorTest {

    @Test
    fun `normalizeTelephonySeconds handles millisecond and second timestamps`() {
        assertEquals(1_796_896_417, SmsIntakeCoordinator.normalizeTelephonySeconds(1_796_896_417_664L))
        assertEquals(1_796_896_417, SmsIntakeCoordinator.normalizeTelephonySeconds(1_796_896_417L))
        assertEquals(0, SmsIntakeCoordinator.normalizeTelephonySeconds(0L))
    }

    @Test
    fun `buildSupplementaryConversations recovers threads omitted by OEM provider`() {
        val rows = listOf(
            SupplementarySmsRow(
                threadId = 2855L,
                address = "106900001001",
                body = "Service notification sample A",
                rawDate = 1_796_896_417_664L,
                read = false,
            ),
            SupplementarySmsRow(
                threadId = 3434L, // Already returned by primary Threads cursor
                address = "13800138000",
                body = "Regular thread message",
                rawDate = 1_796_824_067_000L,
                read = true,
            ),
            SupplementarySmsRow(
                threadId = 3339L,
                address = "106900001002",
                body = "Service notification sample B",
                rawDate = 1_796_872_575_752L,
                read = false,
            ),
            SupplementarySmsRow(
                threadId = 9999L,
                address = " ", // Blank address must be skipped cleanly
                body = "ignored",
                rawDate = 1_796_800_000_000L,
                read = true,
            ),
        )

        val drafts = mapOf(
            3339L to Draft(threadId = 3339L, body = "draft reply", date = 1_796_900_000_000L),
        )
        val recovered = SmsIntakeCoordinator.buildSupplementaryConversations(
            existingThreadIds = setOf(3434L),
            latestRows = rows,
            unreadCounts = mapOf(2855L to 11, 3339L to 5),
            draftsByThread = drafts,
            isBlocked = { false },
            resolveTitle = { addr -> if (addr == "106900001001") "Demo Bank" else addr },
            resolvePhotoUri = { "" },
        )

        assertEquals(2, recovered.size)

        val cib = recovered[0]
        assertEquals(2855L, cib.threadId)
        assertEquals("Demo Bank", cib.title)
        assertEquals("106900001001", cib.phoneNumber)
        assertEquals(1_796_896_417, cib.date)
        assertEquals(false, cib.read)
        assertEquals(11, cib.unreadCount)

        val galaxy = recovered[1]
        assertEquals(3339L, galaxy.threadId)
        assertEquals(1_796_900_000, galaxy.date)
        assertEquals(5, galaxy.unreadCount)
    }
    @Test
    fun recoveredGroupSummaryShowsAllKnownMembers() {
        val row = SupplementarySmsRow(5, "101", "group MMS", 1000L, true, true, linkedSetOf("101", "102"))
        val conversation = SmsIntakeCoordinator.buildSupplementaryConversations(
            emptySet(), listOf(row), emptyMap(), emptyMap(), { false }, { "Contact $it" }, { "photo" },
        ).single()
        assertEquals("Contact 101, Contact 102", conversation.title)
        assertEquals(true, conversation.isGroupConversation)
        assertEquals("", conversation.photoUri)
    }

    @Test
    fun `complete index needs no previews and only missing or affected threads fetch a body`() {
        val index = SupplementaryConversationIndex(setOf(MessageIdentity(700, isMms = false)))
        fun row(threadId: Long, source: HistorySource, time: Long, id: Long, read: Boolean = true) =
            ProviderConversationRow(threadId, ProviderHistoryKey(source, time, id), read, true, 1)

        repeat(500) {
            index.add(row(10, HistorySource.SMS, 1_500_000L + it, it.toLong()))
        }
        assertEquals(emptyList<ProviderConversationRow>(), index.headsNeedingPreview(setOf(10), emptySet()))

        index.add(row(20, HistorySource.SMS, 1_600_009, 700, read = false))
        index.add(row(20, HistorySource.SMS, 1_600_000, 701))
        index.add(row(30, HistorySource.MMS, 1_600, 700, read = false))
        index.add(row(30, HistorySource.SMS, 1_600_001, 702))
        index.add(row(40, HistorySource.MMS, 1_700, 703, read = false))

        assertEquals(setOf(20L), index.recycledThreads)
        assertEquals(mapOf(30L to 1, 40L to 1), index.unreadCounts)
        assertEquals(
            mapOf(20L to 701L, 30L to 702L, 40L to 703L),
            index.headsNeedingPreview(setOf(10, 20), index.recycledThreads).associate { it.threadId to it.key.id },
        )
    }

}
