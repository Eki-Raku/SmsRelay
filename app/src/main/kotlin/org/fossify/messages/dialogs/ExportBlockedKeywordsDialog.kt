package org.fossify.messages.dialogs

import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.getCurrentFormattedDateTime
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isAValidFilename
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.databinding.DialogExportBlockedKeywordsBinding
import org.fossify.messages.extensions.config
import org.fossify.messages.helpers.BLOCKED_KEYWORDS_EXPORT_EXTENSION
import java.io.File

class ExportBlockedKeywordsDialog(
    val activity: BaseSimpleActivity,
    val path: String,
    val hidePath: Boolean,
    callback: (file: File) -> Unit,
) {
    private var realPath = path.ifEmpty { activity.internalStoragePath }
    private val config = activity.config

    init {
        val view =
            DialogExportBlockedKeywordsBinding.inflate(activity.layoutInflater, null, false).apply {
                exportBlockedKeywordsFolder.text = activity.humanizePath(realPath)
                exportBlockedKeywordsFilename.setText("${activity.getString(R.string.blocked_keywords)}_${activity.getCurrentFormattedDateTime()}")

                if (hidePath) {
                    exportBlockedKeywordsFolderLabel.beGone()
                    exportBlockedKeywordsFolder.beGone()
                } else {
                    exportBlockedKeywordsFolder.setOnClickListener {
                        FilePickerDialog(activity, realPath, false, showFAB = true) {
                            exportBlockedKeywordsFolder.text = activity.humanizePath(it)
                            realPath = it
                        }
                    }
                }
            }

        RelayDialogs.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            title = activity.getString(R.string.export_blocked_keywords),
            customView = view.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
            negativeLabel = activity.getString(org.fossify.commons.R.string.cancel),
            onPositiveClick = { ctrl ->
                val filename = view.exportBlockedKeywordsFilename.value
                when {
                    filename.isEmpty() -> activity.toast(org.fossify.commons.R.string.empty_name)
                    filename.isAValidFilename() -> {
                        val file =
                            File(realPath, "$filename$BLOCKED_KEYWORDS_EXPORT_EXTENSION")
                        if (!hidePath && file.exists()) {
                            activity.toast(org.fossify.commons.R.string.name_taken)
                            return@showCustomDialog
                        }

                        ensureBackgroundThread {
                            config.lastBlockedKeywordExportPath =
                                file.absolutePath.getParentPath()
                            callback(file)
                            activity.runOnUiThread { ctrl.dismiss() }
                        }
                    }

                    else -> activity.toast(org.fossify.commons.R.string.invalid_name)
                }
            },
        )
        view.exportBlockedKeywordsFilename.post {
            activity.showKeyboard(view.exportBlockedKeywordsFilename)
        }
    }
}
