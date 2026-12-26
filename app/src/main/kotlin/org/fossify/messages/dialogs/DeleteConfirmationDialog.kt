package org.fossify.messages.dialogs

import android.app.Activity
import com.raku.smsrelay.ui.RelayDialogController
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import org.fossify.commons.extensions.beGoneIf
import org.fossify.messages.databinding.DialogDeleteConfirmationBinding

class DeleteConfirmationDialog(
    private val activity: Activity,
    private val message: String,
    private val showSkipRecycleBinOption: Boolean,
    private val callback: (skipRecycleBin: Boolean) -> Unit,
) {
    private var controller: RelayDialogController? = null
    val binding = DialogDeleteConfirmationBinding.inflate(activity.layoutInflater)

    init {
        binding.deleteRememberTitle.text = message
        binding.skipTheRecycleBinCheckbox.beGoneIf(!showSkipRecycleBinOption)
        controller = RelayDialogs.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.yes),
            negativeLabel = activity.getString(org.fossify.commons.R.string.no),
            onPositiveClick = { ctrl ->
                ctrl.dismiss {
                    callback(binding.skipTheRecycleBinCheckbox.isChecked)
                }
            },
        )
    }
}
