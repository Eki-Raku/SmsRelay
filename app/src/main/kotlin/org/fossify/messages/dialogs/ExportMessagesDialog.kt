package org.fossify.messages.dialogs

import android.annotation.SuppressLint
import android.net.Uri
import android.provider.DocumentsContract
import androidx.appcompat.app.AlertDialog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getCurrentFormattedDateTime
import org.fossify.commons.extensions.isAValidFilename
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.databinding.DialogExportMessagesBinding
import org.fossify.messages.extensions.config
import org.fossify.messages.helpers.MessagesReader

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
        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(
                    view = binding.root,
                    dialog = this,
                    titleId = R.string.export_messages
                ) { alertDialog ->
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        config.exportSms = binding.exportSmsCheckbox.isChecked
                        config.exportMms = binding.exportMmsCheckbox.isChecked
                        val filename = binding.exportMessagesFilename.value
                        when {
                            filename.isEmpty() -> activity.toast(org.fossify.commons.R.string.empty_name)
                            !config.exportSms && !config.exportMms -> activity.toast(R.string.no_option_selected)
                            filename.isAValidFilename() -> {
                                alertDialog.dismiss()
                                callback(filename, config.exportSms, config.exportMms)
                            }
                            else -> activity.toast(org.fossify.commons.R.string.invalid_name)
                        }
                    }
                }
            }
    }

}

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
fun exportMessages(activity: SimpleActivity, uri: Uri, sms: Boolean, mms: Boolean) {
    ensureBackgroundThread {
        var success = false
        try {
            MessagesReader(activity).getMessagesToExport(sms, mms) { messages ->
                if (messages.isEmpty()) {
                    activity.toast(org.fossify.commons.R.string.no_entries_for_exporting)
                } else {
                    val json = Json { encodeDefaults = true }
                    checkNotNull(activity.contentResolver.openOutputStream(uri, "rwt")).buffered().use {
                        json.encodeToStream(messages, it)
                    }
                    success = true
                    activity.toast(org.fossify.commons.R.string.exporting_successful)
                }
            }
        } catch (error: Exception) {
            activity.showErrorToast(error)
        } finally {
            if (!success) runCatching { DocumentsContract.deleteDocument(activity.contentResolver, uri) }
        }
    }
}
