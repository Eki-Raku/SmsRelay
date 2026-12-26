package org.fossify.messages.dialogs

import android.net.Uri
import android.view.View
import androidx.lifecycle.lifecycleScope
import com.raku.smsrelay.ui.RelayCheckboxView
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import kotlinx.coroutines.launch
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.MEDIUM_ALPHA
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.databinding.DialogImportMessagesBinding
import org.fossify.messages.extensions.config
import org.fossify.messages.helpers.MessagesImporter
import org.fossify.messages.helpers.messageResource

class ImportMessagesDialog(
    private val activity: SimpleActivity,
    private val uri: Uri,
    private val xml: Boolean,
) {

    private val config = activity.config

    init {
        var ignoreClicks = false
        val palette = RelayTokens.palette(activity)
        val binding = DialogImportMessagesBinding.inflate(activity.layoutInflater).apply {
            importSmsCheckbox.isChecked = config.importSms
            importMmsCheckbox.isChecked = config.importMms
        }

        binding.importProgress.setIndicatorColor(palette.primary)

        RelayDialogs.showCustomDialog(
            context = activity,
            palette = palette,
            title = activity.getString(R.string.import_messages),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
            negativeLabel = activity.getString(org.fossify.commons.R.string.cancel),
            onPositiveClick = { ctrl ->
                if (ignoreClicks) return@showCustomDialog

                if (!binding.importSmsCheckbox.isChecked && !binding.importMmsCheckbox.isChecked) {
                    activity.toast(R.string.no_option_selected)
                    return@showCustomDialog
                }

                ignoreClicks = true
                activity.toast(org.fossify.commons.R.string.importing)
                config.importSms = binding.importSmsCheckbox.isChecked
                config.importMms = binding.importMmsCheckbox.isChecked

                ctrl.dialog.setCancelable(false)
                ctrl.dialog.setCanceledOnTouchOutside(false)
                binding.importProgress.show()

                listOfNotNull<View>(
                    binding.importMmsCheckbox,
                    binding.importSmsCheckbox,
                    binding.root.findViewWithTag<RelayCheckboxView>(binding.importMmsCheckbox.id),
                    binding.root.findViewWithTag<RelayCheckboxView>(binding.importSmsCheckbox.id),
                    ctrl.positiveButton,
                    ctrl.negativeButton,
                ).forEach {
                    it.isEnabled = false
                    it.alpha = MEDIUM_ALPHA
                }

                val sms = config.importSms
                val mms = config.importMms
                activity.lifecycleScope.launch {
                    val result = MessagesImporter(activity).restore(uri, sms, mms, xml)
                    activity.toast(result.messageResource())
                    ctrl.dismiss()
                }
            },
        )
    }

}
