package org.fossify.messages.adapters

import android.view.Menu
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyRecyclerView
import org.fossify.messages.R
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.extensions.emptyMessagesRecycleBinForConversation
import org.fossify.messages.extensions.restoreAllMessagesFromRecycleBinForConversation
import org.fossify.messages.helpers.refreshConversations

class RecycleBinConversationsAdapter(
    activity: SimpleActivity, recyclerView: MyRecyclerView, onRefresh: () -> Unit, itemClick: (Any) -> Unit
) : BaseConversationsAdapter(activity, recyclerView, onRefresh, itemClick, showDrafts = false) {
    override fun getActionMenuId() = R.menu.cab_recycle_bin_conversations

    override fun prepareActionMode(menu: Menu) {}

    override fun actionItemPressed(id: Int) {
        if (selectedKeys.isEmpty()) {
            return
        }

        when (id) {
            R.id.cab_delete -> askConfirmDelete()
            R.id.cab_restore -> askConfirmRestore()
            R.id.cab_select_all -> selectAll()
        }
    }

    private fun askConfirmDelete() {
        val selected = getSelectedItems()
        if (selected.isEmpty()) return
        val question = resources.getString(R.string.delete_recycled_selection_confirmation)
        ConfirmationDialog(activity, question) {
            ensureBackgroundThread {
                selected.forEach { activity.emptyMessagesRecycleBinForConversation(it.threadId) }
                refreshAfterAction()
            }
        }
    }

    private fun askConfirmRestore() {
        val selected = getSelectedItems()
        if (selected.isEmpty()) return
        val question = resources.getString(R.string.restore_recycled_selection_confirmation)
        ConfirmationDialog(activity, question) {
            ensureBackgroundThread {
                selected.forEach { activity.restoreAllMessagesFromRecycleBinForConversation(it.threadId) }
                refreshAfterAction()
            }
        }
    }

    private fun refreshAfterAction() {
        activity.runOnUiThread {
            finishActMode()
            refreshConversations()
        }
    }
}
