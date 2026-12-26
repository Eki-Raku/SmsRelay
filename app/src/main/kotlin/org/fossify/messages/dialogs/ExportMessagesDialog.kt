package org.fossify.messages.dialogs

import org.fossify.messages.messaging.reportMessageFailure
import android.annotation.SuppressLint
import android.net.Uri
import android.provider.DocumentsContract
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import org.fossify.commons.extensions.getCurrentFormattedDateTime
import org.fossify.commons.extensions.isAValidFilename
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.databinding.DialogExportMessagesBinding
import org.fossify.messages.extensions.config
import org.fossify.messages.helpers.BackupDocumentCleanupException
import org.fossify.messages.helpers.MessagesReader
import org.fossify.messages.helpers.writeBackupDocument

class ExportMessagesDialog(
    private val activity: SimpleActivity,
    private val callback: (fileName: String, sms: Boolean, mms: Boolean) -> Unit,
) {
    private val config = activity.config

    @SuppressLint("SetTextI18n")
    private val binding = DialogExportMessagesBinding.inflate(activity.layoutInflater).apply {
        exportSmsCheckbox.isChecked = config.exportSms
        exportMmsCheckbox.isChecked = config.exportMms
        exportMessagesFilename.setText(
            "${activity.getString(R.string.messages)}_${activity.getCurrentFormattedDateTime()}"
        )
    }

    init {
        RelayDialogs.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            title = activity.getString(R.string.export_messages),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
            negativeLabel = activity.getString(org.fossify.commons.R.string.cancel),
            onPositiveClick = { ctrl ->
                config.exportSms = binding.exportSmsCheckbox.isChecked
                config.exportMms = binding.exportMmsCheckbox.isChecked
                val filename = binding.exportMessagesFilename.value
                when {
                    filename.isEmpty() -> activity.toast(org.fossify.commons.R.string.empty_name)
                    !config.exportSms && !config.exportMms -> activity.toast(R.string.no_option_selected)
                    filename.isAValidFilename() -> {
                        ctrl.dismiss {
                            callback(filename, config.exportSms, config.exportMms)
                        }
                    }
                    else -> activity.toast(org.fossify.commons.R.string.invalid_name)
                }
            },
        )
    }

}

fun exportMessages(activity: SimpleActivity, uri: Uri, sms: Boolean, mms: Boolean) {
    ensureBackgroundThread {
        val resolver = activity.contentResolver
        activity.reportMessageFailure {
            try {
                val result = writeBackupDocument(
                    open = { checkNotNull(resolver.openOutputStream(uri, "rwt")).buffered() },
                    write = { output -> MessagesReader(activity).export(output, sms, mms) },
                    discard = {
                        val deleted = runCatching {
                            DocumentsContract.deleteDocument(resolver, uri)
                        }.getOrDefault(false)
                        if (!deleted) checkNotNull(resolver.openOutputStream(uri, "rwt")).close()
                    },
                )
                when {
                    result.omittedCached > 0 && result.exported == 0L -> activity.toast(
                        activity.resources.getQuantityString(
                            R.plurals.export_cached_messages_unavailable,
                            result.omittedCached.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            result.omittedCached,
                        )
                    )
                    result.omittedCached > 0 -> activity.toast(
                        activity.resources.getQuantityString(
                            R.plurals.export_messages_with_omissions,
                            result.omittedCached.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            result.omittedCached,
                        )
                    )
                    result.exported == 0L -> activity.toast(org.fossify.commons.R.string.no_entries_for_exporting)
                    else -> activity.toast(org.fossify.commons.R.string.exporting_successful)
                }
            } catch (_: BackupDocumentCleanupException) {
                activity.toast(R.string.export_incomplete_document)
            }
        }
    }
}
