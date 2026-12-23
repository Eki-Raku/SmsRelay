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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.decodeToSequence
import org.fossify.commons.extensions.toast
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.dialogs.ImportMessagesDialog
import org.fossify.messages.models.ImportResult
import org.fossify.messages.models.MessagesBackup
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.SmsBackup

class MessagesImporter(private val activity: SimpleActivity) {
    fun importMessages(uri: Uri) {
        activity.lifecycleScope.launch {
            try {
                val xml = withContext(Dispatchers.IO) {
                    val type = activity.contentResolver.getType(uri)
                    type.equals("application/xml", true) || type.equals("text/xml", true) ||
                        (type != "application/json" && open(uri).buffered().use { it.hasXmlBackupPrefix() })
                }
                ImportMessagesDialog(activity, uri, xml)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                activity.toast(org.fossify.commons.R.string.invalid_file_format)
            }
        }
    }

    suspend fun restore(uri: Uri, importSms: Boolean, importMms: Boolean, xml: Boolean = false): ImportResult =
        withContext(Dispatchers.IO) {
            restoreLock.withLock { restoreFrom(uri, importSms, importMms, xml) }
        }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun restoreFrom(uri: Uri, importSms: Boolean, importMms: Boolean, xml: Boolean): ImportResult {
        val writer = MessagesWriter(activity)
        var imported = 0
        var failed = 0
        val coroutine = currentCoroutineContext()

        fun write(backup: MessagesBackup) {
            coroutine.ensureActive()
            try {
                val written = when (backup) {
                    is SmsBackup -> importSms && writer.writeSmsMessage(backup)
                    is MmsBackup -> importMms && writer.writeMmsMessage(backup)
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
                        val entry = try {
                            when {
                                importSms && name == "sms" -> readBackupSms()
                                importMms && name == "mms" -> readBackupMms()
                                else -> null
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            failed++
                            null
                        }
                        entry?.let(::write)
                    }
                } else {
                    backupJson.decodeToSequence<MessagesBackup>(input, DecodeSequenceMode.ARRAY_WRAPPED).forEach(::write)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed++
        } finally {
            if (imported > 0 || failed > 0) {
                if (runCatching { writer.fixConversationDates() }.isFailure) failed++
                refreshConversations()
            }
        }
        return when {
            failed > 0 && imported > 0 -> ImportResult.IMPORT_PARTIAL
            failed > 0 -> ImportResult.IMPORT_FAIL
            imported > 0 -> ImportResult.IMPORT_OK
            else -> ImportResult.IMPORT_NOTHING_NEW
        }
    }

    private fun open(uri: Uri) = checkNotNull(activity.contentResolver.openInputStream(uri))

    private companion object {
        val restoreLock = Mutex()
    }
}

internal fun ImportResult.messageResource() = when (this) {
    ImportResult.IMPORT_OK -> org.fossify.commons.R.string.importing_successful
    ImportResult.IMPORT_PARTIAL -> org.fossify.commons.R.string.importing_some_entries_failed
    ImportResult.IMPORT_FAIL -> org.fossify.commons.R.string.importing_failed
    else -> org.fossify.commons.R.string.no_items_found
}
