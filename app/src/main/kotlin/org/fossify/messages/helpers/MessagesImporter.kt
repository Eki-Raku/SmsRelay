package org.fossify.messages.helpers

import android.net.Uri
import android.util.Xml
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeToSequence
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.isUpsideDownCakePlus
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.dialogs.ImportMessagesDialog
import org.fossify.messages.extensions.config
import org.fossify.messages.models.ImportResult
import org.fossify.messages.models.MessagesBackup
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.SmsBackup
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

class MessagesImporter(private val activity: SimpleActivity) {
    fun importMessages(uri: Uri) {
        activity.lifecycleScope.launch {
            try {
                val xml = withContext(Dispatchers.IO) {
                    val type = activity.contentResolver.getType(uri)
                    type.equals("application/xml", true) || type.equals("text/xml", true) ||
                        (type != "application/json" && open(uri).buffered().use { sample ->
                            var first = sample.read()
                            while (first >= 0 && first.toChar().isWhitespace()) first = sample.read()
                            first == '<'.code
                        })
                }
                if (xml) {
                    activity.toast(org.fossify.commons.R.string.importing)
                    val result = restore(uri, activity.config.importSms, importMms = false, xml = true)
                    activity.toast(result.messageResource())
                } else {
                    ImportMessagesDialog(activity, uri)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                activity.toast(org.fossify.commons.R.string.invalid_file_format)
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    suspend fun restore(uri: Uri, importSms: Boolean, importMms: Boolean, xml: Boolean = false): ImportResult =
        withContext(Dispatchers.IO) {
            val writer = MessagesWriter(activity)
            var imported = 0
            var failed = 0
            val coroutine = currentCoroutineContext()

            fun write(backup: MessagesBackup) {
                coroutine.ensureActive()
                try {
                    val written = when (backup) {
                        is SmsBackup -> importSms && writer.writeSmsMessage(
                            if (isUpsideDownCakePlus()) backup.copy(subscriptionId = -1) else backup
                        )
                        is MmsBackup -> importMms && writer.writeMmsMessage(
                            if (isUpsideDownCakePlus()) backup.copy(subscriptionId = -1) else backup
                        )
                    }
                    if (written) imported++
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    failed++
                }
            }

            try {
                open(uri).buffered().use { input ->
                    if (xml) {
                        val parser = Xml.newPullParser().apply { setInput(input, null) }
                        parser.visitBackupEntries {
                            coroutine.ensureActive()
                            if (importSms && name == "sms") {
                                val entry = runCatching { readSms() }.getOrNull()
                                if (entry == null) failed++ else write(entry)
                            }
                        }
                    } else {
                        Json.decodeToSequence<MessagesBackup>(input, DecodeSequenceMode.ARRAY_WRAPPED).forEach(::write)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed++
            } finally {
                if (imported > 0 || failed > 0) {
                    runCatching { writer.fixConversationDates() }
                    refreshConversations()
                }
            }
            when {
                failed > 0 && imported > 0 -> ImportResult.IMPORT_PARTIAL
                failed > 0 -> ImportResult.IMPORT_FAIL
                imported > 0 -> ImportResult.IMPORT_OK
                else -> ImportResult.IMPORT_NOTHING_NEW
            }
        }

    private fun open(uri: Uri) = checkNotNull(activity.contentResolver.openInputStream(uri))

    private fun XmlPullParser.readSms() = SmsBackup(
        subscriptionId = -1,
        address = getAttributeValue(null, "address"),
        body = getAttributeValue(null, "body"),
        date = getAttributeValue(null, "date").toLong(),
        dateSent = getAttributeValue(null, "date").toLong(),
        locked = getAttributeValue(null, "locked").toInt(),
        protocol = getAttributeValue(null, "protocol"),
        read = getAttributeValue(null, "read").toInt(),
        status = getAttributeValue(null, "status").toInt(),
        type = getAttributeValue(null, "type").toInt(),
        serviceCenter = getAttributeValue(null, "service_center"),
    )
}

internal fun XmlPullParser.visitBackupEntries(visit: XmlPullParser.() -> Unit) {
    nextTag()
    require(XmlPullParser.START_TAG, null, "smses")
    val root = depth
    var closed = false
    while (next() != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.END_TAG && depth == root) closed = true
        if (eventType == XmlPullParser.START_TAG && depth == root + 1 && !closed) visit()
    }
    if (!closed) throw XmlPullParserException("Incomplete messages backup")
}

internal fun ImportResult.messageResource() = when (this) {
    ImportResult.IMPORT_OK -> org.fossify.commons.R.string.importing_successful
    ImportResult.IMPORT_PARTIAL -> org.fossify.commons.R.string.importing_some_entries_failed
    ImportResult.IMPORT_FAIL -> org.fossify.commons.R.string.importing_failed
    else -> org.fossify.commons.R.string.no_items_found
}
