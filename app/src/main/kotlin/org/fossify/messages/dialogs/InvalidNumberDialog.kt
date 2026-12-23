package org.fossify.messages.dialogs

import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayUi
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.messages.databinding.DialogInvalidNumberBinding

class InvalidNumberDialog(val activity: BaseSimpleActivity, val text: String) {
    init {
        val binding = DialogInvalidNumberBinding.inflate(activity.layoutInflater).apply {
            dialogInvalidNumberDesc.text = text
        }

        RelayUi.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
        )
    }
}
