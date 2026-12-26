package org.fossify.messages.dialogs

import android.app.Activity
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import org.fossify.messages.R
import org.fossify.messages.databinding.DialogGroupMessageSendBinding

class GroupMessageSendDialog(
    activity: Activity,
    callback: (sendAsGroupMms: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    init {
        var selectedChoice: Boolean? = null
        val binding = DialogGroupMessageSendBinding.inflate(activity.layoutInflater)
        val controller = RelayDialogs.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            title = activity.getString(R.string.send_group_message),
            customView = binding.root,
            positiveLabel = activity.getString(R.string.group_mms),
            negativeLabel = activity.getString(R.string.separate_messages),
            onPositiveClick = { ctrl ->
                selectedChoice = true
                ctrl.dismiss()
            },
            onNegativeClick = { ctrl ->
                selectedChoice = false
                ctrl.dismiss()
            },
        )
        controller.dialog.setOnDismissListener {
            val choice = selectedChoice
            onDismiss()
            choice?.let(callback)
        }
    }
}
