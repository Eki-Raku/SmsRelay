package org.fossify.messages.adapters

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.os.Parcelable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.qtalk.recyclerviewfastscroller.RecyclerViewFastScroller
import org.fossify.commons.adapters.MyRecyclerViewListAdapter
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.setupViewBackground
import org.fossify.commons.helpers.FontHelper
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyRecyclerView
import org.fossify.messages.activities.SimpleActivity
import org.fossify.messages.databinding.ItemConversationBinding
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.getAllDrafts
import org.fossify.messages.models.Conversation

@Suppress("LeakingThis")
abstract class BaseConversationsAdapter(
    activity: SimpleActivity,
    recyclerView: MyRecyclerView,
    onRefresh: () -> Unit,
    itemClick: (Any) -> Unit,
    private val showDrafts: Boolean = true,
) : MyRecyclerViewListAdapter<Conversation>(
    activity = activity,
    recyclerView = recyclerView,
    diffUtil = ConversationDiffCallback(),
    itemClick = itemClick,
    onRefresh = onRefresh
),
    RecyclerViewFastScroller.OnPopupTextUpdate {
    private var fontSize = activity.getTextSize()
    private var drafts = HashMap<Long, String>()

    private var recyclerViewState: Parcelable? = null

    init {
        setupDragListener(true)
        setHasStableIds(true)
        updateDrafts()

        registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = restoreRecyclerViewState()
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) =
                restoreRecyclerViewState()

            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) =
                restoreRecyclerViewState()
        })
    }

    @SuppressLint("NotifyDataSetChanged")
    fun updateFontSize() {
        fontSize = activity.getTextSize()
        notifyDataSetChanged()
    }

    fun updateConversations(
        newConversations: ArrayList<Conversation>,
        commitCallback: (() -> Unit)? = null,
    ) {
        saveRecyclerViewState()
        submitList(newConversations.toList(), commitCallback)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun updateDrafts() {
        if (!showDrafts) return
        ensureBackgroundThread {
            val newDrafts = HashMap<Long, String>()
            fetchDrafts(newDrafts)
            activity.runOnUiThread {
                if (drafts.hashCode() != newDrafts.hashCode()) {
                    drafts = newDrafts
                    notifyDataSetChanged()
                }
            }
        }
    }

    private val selectionIds = mutableMapOf<Long, Int>()

    private fun selectionKey(threadId: Long): Int =
        selectionIds.getOrPut(threadId) { selectionIds.size + 1 }

    override fun getSelectableItemCount() = itemCount

    protected fun getSelectedItems() = currentList.filter {
        selectedKeys.contains(selectionKey(it.threadId))
    } as ArrayList<Conversation>

    override fun getIsItemSelectable(position: Int) = true

    override fun getItemSelectionKey(position: Int) = currentList.getOrNull(position)?.let { selectionKey(it.threadId) }

    override fun getItemKeyPosition(key: Int) = currentList.indexOfFirst { selectionKey(it.threadId) == key }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemConversationBinding.inflate(layoutInflater, parent, false)
        return createViewHolder(binding.root)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val conversation = getItem(position)
        holder.bindView(
            conversation,
            allowSingleClick = true,
            allowLongClick = true
        ) { itemView, _ ->
            setupView(itemView, conversation)
        }
        bindViewHolder(holder)
    }

    override fun getItemId(position: Int) = getItem(position).threadId

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        com.raku.smsrelay.ui.RelayMotion.resetInteractivePress(ItemConversationBinding.bind(holder.itemView).conversationFrame)
        if (!activity.isDestroyed && !activity.isFinishing) {
            val itemView = ItemConversationBinding.bind(holder.itemView)
            Glide.with(activity).clear(itemView.conversationImage)
        }
    }

    private fun fetchDrafts(drafts: HashMap<Long, String>) {
        drafts.clear()
        for ((threadId, draft) in activity.getAllDrafts()) {
            drafts[threadId] = draft
        }
    }

    private fun setupView(view: View, conversation: Conversation) {
        ItemConversationBinding.bind(view).apply {
            val palette = com.raku.smsrelay.ui.RelayTokens.palette(activity)
            val selected = selectedKeys.contains(selectionKey(conversation.threadId))
            // conversationFrame is the root. Keep the ripple above the selection fill.
            root.foreground = com.raku.smsrelay.ui.RelayDrawables.insetRowRipple(activity, palette)
            root.setBackgroundColor(if (selected) palette.secondaryContainer else android.graphics.Color.TRANSPARENT)
            root.isSelected = selected

            val smsDraft = drafts[conversation.threadId]
            draftIndicator.beVisibleIf(!smsDraft.isNullOrEmpty())
            draftIndicator.setTextColor(palette.warning)

            pinIndicator.beVisibleIf(
                activity.config.pinnedConversations.contains(conversation.threadId.toString())
            )
            pinIndicator.applyColorFilter(palette.onSurfaceVariant)

            conversationDivider.setBackgroundColor(palette.separator)

            conversationAddress.apply {
                text = conversation.title
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
            }

            conversationBodyShort.apply {
                text = smsDraft ?: conversation.snippet
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.875f)
            }

            conversationDate.apply {
                text = formatConversationTimestamp(conversation)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.75f)
            }

            val isUnread = !conversation.read
            val titleStyle = when {
                isUnread && conversation.isScheduled -> Typeface.BOLD_ITALIC
                isUnread -> Typeface.BOLD
                conversation.isScheduled -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            val bodyStyle = when {
                isUnread && conversation.isScheduled -> Typeface.BOLD_ITALIC
                isUnread -> Typeface.BOLD
                conversation.isScheduled -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            val customTypeface = FontHelper.getTypeface(activity)
            conversationAddress.setTypeface(customTypeface, titleStyle)
            conversationAddress.setTextColor(palette.label)
            conversationBodyShort.setTypeface(customTypeface, bodyStyle)
            conversationBodyShort.setTextColor(if (isUnread) palette.label else palette.onSurfaceVariant)
            conversationBodyShort.alpha = 1f
            conversationDate.setTypeface(customTypeface, if (isUnread) Typeface.BOLD else Typeface.NORMAL)
            conversationDate.setTextColor(if (isUnread) palette.primary else palette.onSurfaceVariant)

            setupBadgeCount(unreadCountBadge, isUnread, conversation.unreadCount)
            val placeholder = if (conversation.isGroupConversation) {
                SimpleContactsHelper(activity).getColoredGroupIcon(conversation.title)
            } else {
                null
            }

            SimpleContactsHelper(activity).loadContactImage(
                path = conversation.photoUri,
                imageView = conversationImage,
                placeholderName = conversation.title,
                placeholderImage = placeholder
            )
        }
    }

    private fun setupBadgeCount(view: TextView, isUnread: Boolean, count: Int) {
        view.apply {
            beVisibleIf(isUnread)
            if (isUnread) {
                val palette = com.raku.smsrelay.ui.RelayTokens.palette(activity)
                text = when {
                    count > MAX_UNREAD_BADGE_COUNT -> "$MAX_UNREAD_BADGE_COUNT+"
                    count <= 0 -> "1"
                    else -> count.toString()
                }
                setTextColor(palette.onPrimary)
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = com.raku.smsrelay.ui.RelayTokens.BUTTON_MINI_HEIGHT_DP *
                        resources.displayMetrics.density
                    setColor(palette.primary)
                }
            }
        }
    }

    override fun onChange(position: Int): CharSequence =
        currentList.getOrNull(position)?.takeIf { it.date > 0 }?.let(::formatConversationTimestamp).orEmpty()

    private fun formatConversationTimestamp(conversation: Conversation): String =
        (conversation.date * 1000L).formatDateOrTime(
            context = activity,
            hideTimeOnOtherDays = true,
            showCurrentYear = false,
        )

    private fun saveRecyclerViewState() {
        recyclerViewState = recyclerView.layoutManager?.onSaveInstanceState()
    }

    private fun restoreRecyclerViewState() {
        recyclerView.layoutManager?.onRestoreInstanceState(recyclerViewState)
    }

    private class ConversationDiffCallback : DiffUtil.ItemCallback<Conversation>() {
        override fun areItemsTheSame(oldItem: Conversation, newItem: Conversation): Boolean {
            return Conversation.areItemsTheSame(oldItem, newItem)
        }

        override fun areContentsTheSame(oldItem: Conversation, newItem: Conversation): Boolean {
            return Conversation.areContentsTheSame(oldItem, newItem)
        }
    }

    companion object {
        private const val MAX_UNREAD_BADGE_COUNT = 99
    }
}
