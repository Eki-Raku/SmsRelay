package org.fossify.messages.dialogs

import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayUi
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.messages.databinding.DialogSelectTextBinding

// helper dialog for selecting just a part of a message, not copying the whole into clipboard
class SelectTextDialog(val activity: BaseSimpleActivity, val text: String) {
    init {
        val binding = DialogSelectTextBinding.inflate(activity.layoutInflater).apply {
            dialogSelectTextValue.text = text
        }

        RelayUi.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
        )
    }
}
