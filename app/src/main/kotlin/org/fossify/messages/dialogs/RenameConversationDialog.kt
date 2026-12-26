package org.fossify.messages.dialogs

import android.app.Activity
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.messages.R
import org.fossify.messages.databinding.DialogRenameConversationBinding
import org.fossify.messages.models.Conversation

class RenameConversationDialog(
    private val activity: Activity,
    private val conversation: Conversation,
    private val callback: (name: String) -> Unit,
) {
    init {
        val binding = DialogRenameConversationBinding.inflate(activity.layoutInflater).apply {
            renameConvEditText.apply {
                if (conversation.usesCustomTitle) {
                    setText(conversation.title)
                }
                hint = conversation.title
            }
        }

        RelayDialogs.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            title = activity.getString(R.string.rename_conversation),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
            negativeLabel = activity.getString(org.fossify.commons.R.string.cancel),
            onPositiveClick = { ctrl ->
                val newTitle = binding.renameConvEditText.text.toString()
                if (newTitle.isEmpty()) {
                    activity.toast(org.fossify.commons.R.string.empty_name)
                } else {
                    ctrl.dismiss { callback(newTitle) }
                }
            },
        )
        binding.renameConvEditText.post { activity.showKeyboard(binding.renameConvEditText) }
    }
}
