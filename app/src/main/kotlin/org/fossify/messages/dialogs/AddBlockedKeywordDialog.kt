package org.fossify.messages.dialogs

import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayDialogs
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.value
import org.fossify.messages.databinding.DialogAddBlockedKeywordBinding
import org.fossify.messages.extensions.config

class AddBlockedKeywordDialog(
    val activity: BaseSimpleActivity,
    private val originalKeyword: String? = null,
    val callback: () -> Unit,
) {
    init {
        val binding = DialogAddBlockedKeywordBinding.inflate(activity.layoutInflater).apply {
            if (originalKeyword != null) {
                addBlockedKeywordEdittext.setText(originalKeyword)
            }
        }

        RelayDialogs.showCustomDialog(
            context = activity,
            palette = RelayTokens.palette(activity),
            customView = binding.root,
            positiveLabel = activity.getString(org.fossify.commons.R.string.ok),
            negativeLabel = activity.getString(org.fossify.commons.R.string.cancel),
            onPositiveClick = { ctrl ->
                val newBlockedKeyword = binding.addBlockedKeywordEdittext.value
                if (originalKeyword != null && newBlockedKeyword != originalKeyword) {
                    activity.config.removeBlockedKeyword(originalKeyword)
                }
                if (newBlockedKeyword.isNotEmpty()) {
                    activity.config.addBlockedKeyword(newBlockedKeyword)
                }
                ctrl.dismiss(callback)
            },
        )
        binding.addBlockedKeywordEdittext.post {
            activity.showKeyboard(binding.addBlockedKeywordEdittext)
        }
    }
}
