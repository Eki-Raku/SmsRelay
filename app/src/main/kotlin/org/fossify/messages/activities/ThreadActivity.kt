package org.fossify.messages.activities

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
import android.content.res.ColorStateList
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Telephony
import android.provider.Telephony.Sms.MESSAGE_TYPE_QUEUED
import android.provider.Telephony.Sms.STATUS_NONE
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.telephony.SubscriptionInfo
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.DateUtils.FORMAT_NO_YEAR
import android.text.format.DateUtils.FORMAT_SHOW_DATE
import android.text.format.DateUtils.FORMAT_SHOW_TIME
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import com.raku.smsrelay.ui.RelayMotion
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.darkenColor
import org.fossify.commons.extensions.formatDate
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFilenameFromUri
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getMyFileUri
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.insetsController
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.maybeShowNumberPickerDialog
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.commons.extensions.openRequestExactAlarmSettings
import org.fossify.commons.extensions.realScreenSize
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.ExportResult
import org.fossify.commons.helpers.KEY_PHONE
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_READ_PHONE_STATE
import org.fossify.commons.helpers.PERMISSION_READ_SMS
import org.fossify.commons.helpers.PERMISSION_SEND_SMS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.VcfExporter
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isSPlus
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.SimpleContact
import org.fossify.messages.BuildConfig
import org.fossify.messages.R
import org.fossify.messages.adapters.AttachmentsAdapter
import org.fossify.messages.adapters.AutoCompleteTextViewAdapter
import org.fossify.messages.adapters.ThreadAdapter
import org.fossify.messages.databinding.ActivityThreadBinding
import org.fossify.messages.databinding.ItemSelectedContactBinding
import org.fossify.messages.dialogs.GroupMessageSendDialog
import org.fossify.messages.dialogs.InvalidNumberDialog
import org.fossify.messages.dialogs.RenameConversationDialog
import org.fossify.messages.dialogs.ScheduleMessageDialog
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.copyToUri
import org.fossify.messages.extensions.createTemporaryThread
import org.fossify.messages.extensions.deleteConversation
import org.fossify.messages.extensions.deleteMessage
import org.fossify.messages.extensions.deleteScheduledMessage
import org.fossify.messages.extensions.deleteSmsDraft
import org.fossify.messages.extensions.dialNumber
import org.fossify.messages.extensions.emptyMessagesRecycleBinForConversation
import org.fossify.messages.extensions.filterNotInByKey
import org.fossify.messages.extensions.getAddresses
import org.fossify.messages.extensions.getCachedThreadHistoryPage
import org.fossify.messages.extensions.getDefaultKeyboardHeight
import org.fossify.messages.extensions.getFileSizeFromUri
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.extensions.getSmsDraft
import org.fossify.messages.extensions.getThreadHistoryPage
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.extensions.getThreadParticipants
import org.fossify.messages.extensions.getThreadTitle
import org.fossify.messages.extensions.indexOfFirstOrNull
import org.fossify.messages.extensions.isGifMimeType
import org.fossify.messages.extensions.isImageMimeType
import org.fossify.messages.extensions.launchConversationDetails
import org.fossify.messages.extensions.markMessageRead
import org.fossify.messages.extensions.markThreadMessagesRead
import org.fossify.messages.extensions.markThreadMessagesUnread
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.moveMessageToRecycleBin
import org.fossify.messages.extensions.onScroll
import org.fossify.messages.extensions.removeDiacriticsIfNeeded
import org.fossify.messages.extensions.renameConversation
import org.fossify.messages.extensions.restoreAllMessagesFromRecycleBinForConversation
import org.fossify.messages.extensions.restoreMessageFromRecycleBin
import org.fossify.messages.extensions.saveSmsDraft
import org.fossify.messages.extensions.shouldUnarchive
import org.fossify.messages.extensions.showWithAnimation
import org.fossify.messages.extensions.subscriptionManagerCompat
import org.fossify.messages.extensions.ThreadHistoryCursor
import org.fossify.messages.extensions.toArrayList
import org.fossify.messages.extensions.toSortedMessages
import org.fossify.messages.extensions.updateConversationArchivedStatus
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.extensions.updateScheduledMessagesThreadId
import org.fossify.messages.helpers.AudioPlayerManager
import org.fossify.messages.helpers.CAPTURE_AUDIO_INTENT
import org.fossify.messages.helpers.CAPTURE_PHOTO_INTENT
import org.fossify.messages.helpers.CAPTURE_VIDEO_INTENT
import org.fossify.messages.helpers.FILE_SIZE_NONE
import org.fossify.messages.helpers.IS_LAUNCHED_FROM_SHORTCUT
import org.fossify.messages.helpers.IS_RECYCLE_BIN
import org.fossify.messages.helpers.PICK_CONTACT_INTENT
import org.fossify.messages.helpers.PICK_DOCUMENT_INTENT
import org.fossify.messages.helpers.PICK_PHOTO_INTENT
import org.fossify.messages.helpers.PICK_SAVE_DIR_INTENT
import org.fossify.messages.helpers.PICK_SAVE_FILE_INTENT
import org.fossify.messages.helpers.PICK_VIDEO_INTENT
import org.fossify.messages.helpers.SEARCHED_MESSAGE_ID
import org.fossify.messages.helpers.THREAD_ATTACHMENT_URI
import org.fossify.messages.helpers.THREAD_ATTACHMENT_URIS
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_NUMBER
import org.fossify.messages.helpers.THREAD_RECIPIENTS_SELECTED
import org.fossify.messages.helpers.THREAD_TEXT
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.helpers.generateRandomId
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.messaging.isLongMmsMessage
import org.fossify.messages.messaging.isShortCodeWithLetters
import org.fossify.messages.messaging.scheduleMessage
import org.fossify.messages.messaging.sendMessageCompat
import org.fossify.messages.messaging.submitScheduledMessage
import org.fossify.messages.messaging.scheduleMutationLock
import org.fossify.messages.messaging.requireActiveSmsSubscription
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.fossify.messages.extensions.messagingUtils
import org.fossify.messages.extensions.resolveThreadRecipients
import org.fossify.messages.extensions.sameThreadRecipients
import org.fossify.messages.helpers.mmsAddressMatcher
import org.fossify.messages.messaging.GroupRecipientOutcome
import org.fossify.messages.messaging.SmsGroupRecipient
import org.fossify.messages.messaging.outcome
import org.fossify.messages.messaging.retryable
import org.fossify.messages.messaging.savedSmsSubscription
import org.fossify.messages.messaging.usableSmsSubscription
import org.fossify.messages.messaging.activeSmsSubscriptions
import org.fossify.messages.models.Attachment
import org.fossify.messages.models.AttachmentSelection
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.Events
import org.fossify.messages.models.Message
import org.fossify.messages.models.MessageIdentity
import org.fossify.messages.models.MessageAttachment
import org.fossify.messages.models.SIMCard
import org.fossify.messages.models.ThreadItem
import org.fossify.messages.models.ThreadItem.ThreadDateTime
import org.fossify.messages.models.ThreadItem.ThreadError
import org.fossify.messages.models.ThreadItem.ThreadSending
import org.fossify.messages.models.ThreadItem.ThreadSent
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.joda.time.DateTime
import java.io.File

class ThreadActivity : SimpleActivity() {
    private data class HistoryPosition(val threadId: Long, val cursor: ThreadHistoryCursor)

    private var threadId = 0L
    private var currentSIMCardIndex = 0
    private var isActivityVisible = false
    private var refreshedSinceSent = false
    private var threadItems: List<ThreadItem> = emptyList()
    private var bus: EventBus? = null
    private var conversation: Conversation? = null
    private var participants = ArrayList<SimpleContact>()
    private var privateContacts = ArrayList<SimpleContact>()
    private var messages: List<Message> = emptyList()
    private val availableSIMCards = ArrayList<SIMCard>()
    private var pendingAttachmentsToSave: List<Attachment>? = null
    private var capturedImageUri: Uri? = null
    private var loadingOlderMessages = false
    private val historyLock = Any()
    @Volatile private var historyPosition: HistoryPosition? = null
    private var isJumpingToMessage = false
    private var isRecycleBin = false
    private var isLaunchedFromShortcut = false

    private var isScheduledMessage: Boolean = false
    private var isGroupMessageConfirmationVisible = false
    private var messageToResend: MessageIdentity? = null
    private var scheduledMessage: Message? = null
    private var scheduledDraftId: Long? = null
    private var editingSchedule = false
    private var sendInProgress = false
    private lateinit var scheduledDateTime: DateTime

    private var isAttachmentPickerVisible = false

    private val binding by viewBinding(ActivityThreadBinding::inflate)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        finish()
        startActivity(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupOptionsMenu()
        refreshMenuItems()
        setupEdgeToEdge(
            padBottomImeAndSystem = listOf(
                binding.messageHolder.root,
                binding.shortCodeHolder.root
            )
        )
        setupMessagingEdgeToEdge()
        setupMaterialScrollListener(null, binding.threadAppbar)

        val extras = intent.extras
        if (extras == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            finish()
            return
        }

        threadId = savedInstanceState?.getLong(THREAD_ID) ?: intent.getLongExtra(THREAD_ID, 0L)
        restorePendingAttachments(savedInstanceState)
        scheduledDraftId = savedInstanceState?.getLong("schedule-draft-id")?.takeIf { it != 0L }
        editingSchedule = savedInstanceState?.getBoolean("schedule-editing") == true
        savedInstanceState?.getLong("schedule-draft-at")?.takeIf { it > 0 }?.let {
            scheduledDateTime = DateTime(it)
            showScheduleMessageDialog()
        }
        intent.getStringExtra(THREAD_TITLE)?.let {
            binding.threadToolbar.title = it
        }
        isRecycleBin = intent.getBooleanExtra(IS_RECYCLE_BIN, false)
        isLaunchedFromShortcut = intent.getBooleanExtra(IS_LAUNCHED_FROM_SHORTCUT, false)

        bus = EventBus.getDefault()
        bus!!.register(this)

        loadConversation()
        setupAttachmentPickerView()
        hideAttachmentPicker()
        maybeSetupRecycleBinView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(THREAD_ID, threadId)
        scheduledDraftId?.let { outState.putLong("schedule-draft-id", it) }
        outState.putBoolean("schedule-editing", editingSchedule)
        if (isScheduledMessage) outState.putLong("schedule-draft-at", scheduledDateTime.millis)
        savePendingAttachments(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(
            topAppBar = binding.threadAppbar,
            navigationIcon = NavigationIcon.Arrow,
            topBarColor = getProperBackgroundColor()
        )
        val palette = applyRelayBar(
            appBar = binding.threadAppbar,
            toolbar = binding.threadToolbar,
            rootView = binding.threadCoordinator,
        )

        isActivityVisible = true

        if (!isRecycleBin) notificationManager.cancel(threadId.hashCode())

        ensureBackgroundThread {
            val newConv = conversationsDB.getConversationWithThreadId(threadId)
            if (newConv != null) {
                conversation = newConv
                runOnUiThread {
                    setupThreadTitle()
                }
            }

            val smsDraft = if (isRecycleBin) "" else getSmsDraft(threadId)
            if (smsDraft.isNotEmpty()) {
                runOnUiThread {
                    if (binding.messageHolder.threadTypeMessage.text.isNullOrEmpty()) {
                        binding.messageHolder.threadTypeMessage.setText(smsDraft)
                        binding.messageHolder.threadTypeMessage.setSelection(smsDraft.length)
                    }
                }
            }

            if (!isRecycleBin && hasPermission(PERMISSION_READ_SMS)) runCatching { markThreadMessagesRead(threadId) }
        }

        binding.messageHolder.root.setBackgroundColor(palette.surface)
        binding.shortCodeHolder.root.setBackgroundColor(palette.surface)
    }

    override fun onPause() {
        super.onPause()
        saveDraftMessage()
        bus?.post(Events.RefreshConversations())
        isActivityVisible = false
    }

    override fun onStop() {
        super.onStop()
        AudioPlayerManager.release()
        saveDraftMessage()
    }

    override fun onBackPressedCompat(): Boolean {
        isAttachmentPickerVisible = false
        return if (binding.messageHolder.attachmentPickerHolder.isVisible()) {
            hideAttachmentPicker()
            true
        } else {
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bus?.unregister(this)
    }

    private fun saveDraftMessage() {
        val draftMessage = binding.messageHolder.threadTypeMessage.value
        val draftThread = threadId
        ensureBackgroundThread {
            if (draftMessage.isNotEmpty()) {
                saveSmsDraft(draftMessage, draftThread)
            } else {
                deleteSmsDraft(draftThread)
            }
        }
    }

    private fun refreshMenuItems() {
        val firstPhoneNumber = participants.firstOrNull()?.phoneNumbers?.firstOrNull()?.value
        val archiveAvailable = config.isArchiveAvailable
        binding.threadToolbar.menu.apply {
            findItem(R.id.delete).isVisible = threadItems.isNotEmpty()
            findItem(R.id.restore).isVisible = threadItems.isNotEmpty() && isRecycleBin
            findItem(R.id.archive).isVisible =
                threadItems.isNotEmpty() && conversation?.isArchived == false && !isRecycleBin && archiveAvailable
            findItem(R.id.unarchive).isVisible =
                threadItems.isNotEmpty() && conversation?.isArchived == true && !isRecycleBin && archiveAvailable
            findItem(R.id.rename_conversation).isVisible =
                participants.size > 1 && conversation != null && !isRecycleBin
            findItem(R.id.conversation_details).isVisible = conversation != null && !isRecycleBin
            findItem(R.id.block_number).title =
                getString(org.fossify.commons.R.string.block_number)
            findItem(R.id.block_number).isVisible = !isRecycleBin
            findItem(R.id.dial_number).isVisible =
                participants.size == 1 && !isSpecialNumber() && !isRecycleBin
            findItem(R.id.manage_people).isVisible = !isSpecialNumber() && !isRecycleBin
            findItem(R.id.mark_as_unread).isVisible = threadItems.isNotEmpty() && !isRecycleBin

            // allow saving number in cases when we don't have it stored yet
            findItem(R.id.add_number_to_contact).isVisible =
                participants.size == 1 && participants.first().name == firstPhoneNumber && !isRecycleBin
            findItem(R.id.copy_number).isVisible =
                participants.size == 1 && !firstPhoneNumber.isNullOrEmpty() && !isRecycleBin
        }
    }

    private fun setupOptionsMenu() {
        binding.threadToolbar.setOnMenuItemClickListener { menuItem ->
            if (participants.isEmpty()) return@setOnMenuItemClickListener true
            return@setOnMenuItemClickListener handleMenuItemAction(menuItem)
        }
    }

    private fun handleMenuItemAction(menuItem: MenuItem): Boolean {
        when (menuItem.itemId) {
            R.id.block_number -> blockNumber()
            R.id.delete -> askConfirmDelete()
            R.id.restore -> askConfirmRestoreAll()
            R.id.archive -> archiveConversation()
            R.id.unarchive -> unarchiveConversation()
            R.id.rename_conversation -> renameConversation()
            R.id.conversation_details -> launchConversationDetails(threadId)
            R.id.add_number_to_contact -> addNumberToContact()
            R.id.copy_number -> copyNumberToClipboard()
            R.id.dial_number -> dialNumber()
            R.id.manage_people -> managePeople()
            R.id.mark_as_unread -> markAsUnread()
            else -> return false
        }

        return true
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (resultCode != Activity.RESULT_OK) {
            if (requestCode == PICK_SAVE_FILE_INTENT || requestCode == PICK_SAVE_DIR_INTENT) pendingAttachmentsToSave = null
            return
        }
        val data = resultData?.data
        messageToResend = null

        if (requestCode == CAPTURE_PHOTO_INTENT && capturedImageUri != null) {
            addAttachment(capturedImageUri!!)
        } else if (data != null) {
            when (requestCode) {
                CAPTURE_VIDEO_INTENT,
                PICK_DOCUMENT_INTENT,
                CAPTURE_AUDIO_INTENT,
                PICK_PHOTO_INTENT,
                PICK_VIDEO_INTENT -> addAttachment(data)

                PICK_CONTACT_INTENT -> addContactAttachment(data)
                PICK_SAVE_FILE_INTENT -> saveAttachments(resultData)
                PICK_SAVE_DIR_INTENT -> saveAttachments(resultData)
            }
        }
    }

    private fun setupCachedMessages(callback: () -> Unit) {
        ensureBackgroundThread {
            synchronized(historyLock) {
                messages = try {
                    val page = getCachedThreadHistoryPage(threadId, isRecycleBin)
                    historyPosition = page.next?.let { HistoryPosition(threadId, it) }
                    val scheduled = if (isRecycleBin) emptyList() else messagesDB.getScheduledThreadMessages(threadId)
                    (page.messages + scheduled).toSortedMessages()
                } catch (_: Exception) {
                    emptyList()
                }
            }

            setupParticipants()
            setupAdapter()

            runOnUiThread {
                if (!isRecycleBin && messages.isEmpty() && !isSpecialNumber()) {
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
                    binding.messageHolder.threadTypeMessage.requestFocus()
                }

                setupThreadTitle()
                setupSIMSelector()
                updateMessageType()
                callback()
            }
        }
    }

    private fun setupThread(callback: () -> Unit) {
        if (conversation == null && isLaunchedFromShortcut) {
            if (isTaskRoot) {
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    startActivity(this)
                }
            }
            finish()
            return
        }
        val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        ensureBackgroundThread {
            privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)

            val cachedMessagesCode = synchronized(historyLock) {
                val cachedCode = messages.hashCode()
                if (!isRecycleBin) {
                    val page = getThreadHistoryPage(threadId, recycled = false)
                    historyPosition = page.next?.let { HistoryPosition(threadId, it) }
                    messages = (page.messages + messagesDB.getScheduledThreadMessages(threadId)).toSortedMessages()
                }
                cachedCode
            }

            val providerParticipantsChanged = reconcileProviderParticipants()
            val hasParticipantWithoutName = participants.any { contact ->
                contact.phoneNumbers.map { it.normalizedNumber }.contains(contact.name)
            }

            try {
                if (canReuseLoadedThread(providerParticipantsChanged, cachedMessagesCode, hasParticipantWithoutName)) {
                    setupAdapter()
                    runOnUiThread { callback() }
                    return@ensureBackgroundThread
                }
            } catch (ignored: Exception) {
            }

            setupParticipants()

            // check if no participant came from a privately stored contact in Simple Contacts
            if (privateContacts.isNotEmpty()) {
                val senderNumbersToReplace = HashMap<String, String>()
                participants.filter { it.doesHavePhoneNumber(it.name) }.forEach { participant ->
                    privateContacts.firstOrNull { it.doesHavePhoneNumber(participant.phoneNumbers.first().normalizedNumber) }
                        ?.apply {
                            senderNumbersToReplace[participant.phoneNumbers.first().normalizedNumber] =
                                name
                            participant.name = name
                            participant.photoUri = photoUri
                        }
                }

                messages.forEach { message ->
                    if (senderNumbersToReplace.keys.contains(message.senderName)) {
                        message.senderName = senderNumbersToReplace[message.senderName]!!
                    }
                }
            }

            if (participants.isEmpty()) {
                val numbers = getPhoneNumbersFromIntent()
                if (numbers.isEmpty()) {
                    toast(R.string.relay_confirm_recipients)
                    finish()
                    return@ensureBackgroundThread
                }
                participants = contactsForSelectedNumbers(numbers)
            }

            if (!isRecycleBin) {
                messages.chunked(30).forEach { currentMessages ->
                    messagesDB.insertMessages(*currentMessages.toTypedArray())
                }
            }

            setupAdapter()
            runOnUiThread {
                setupThreadTitle()
                setupSIMSelector()
                callback()
            }
        }
    }

    private fun canReuseLoadedThread(
        providerParticipantsChanged: Boolean,
        cachedMessagesCode: Int,
        hasParticipantWithoutName: Boolean,
    ): Boolean {
        if (providerParticipantsChanged || participants.isEmpty() || hasParticipantWithoutName) {
            return false
        }

        return messages.hashCode() == cachedMessagesCode
    }

    private fun getOrCreateThreadAdapter(): ThreadAdapter {
        var currAdapter = binding.threadMessagesList.adapter
        if (currAdapter == null) {
            currAdapter = ThreadAdapter(
                activity = this,
                recyclerView = binding.threadMessagesList,
                itemClick = { handleItemClick(it) },
                isRecycleBin = isRecycleBin,
                deleteMessages = { messages, toRecycleBin, fromRecycleBin ->
                    deleteMessages(
                        messages,
                        toRecycleBin,
                        fromRecycleBin
                    )
                }
            )

            binding.threadMessagesList.adapter = currAdapter
        }
        return currAdapter as ThreadAdapter
    }

    private fun setupAdapter() {
        val latestThreadItems = getThreadItems()

        runOnUiThread {
            threadItems = latestThreadItems
            refreshMenuItems()
            getOrCreateThreadAdapter().apply {
                val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
                val lastPosition = itemCount - 1
                val lastVisiblePosition = layoutManager.findLastVisibleItemPosition()
                val shouldScrollToBottom =
                    currentList.lastOrNull() != latestThreadItems.lastOrNull() &&
                            lastPosition - lastVisiblePosition == 1
                updateMessages(latestThreadItems, if (shouldScrollToBottom) lastPosition else -1)
            }
        }

        SimpleContactsHelper(this).getAvailableContacts(false) { contacts ->
            contacts.addAll(privateContacts)
            runOnUiThread {
                val adapter = AutoCompleteTextViewAdapter(this, contacts)
                binding.addContactOrNumber.setAdapter(adapter)
                binding.addContactOrNumber.imeOptions = EditorInfo.IME_ACTION_NEXT
                binding.addContactOrNumber.setOnItemClickListener { _, _, position, _ ->
                    val currContacts =
                        (binding.addContactOrNumber.adapter as AutoCompleteTextViewAdapter).resultList
                    val selectedContact = currContacts[position]
                    maybeShowNumberPickerDialog(selectedContact.phoneNumbers) { phoneNumber ->
                        val contactWithSelectedNumber = selectedContact.copy(
                            phoneNumbers = arrayListOf(phoneNumber)
                        )
                        addSelectedContact(contactWithSelectedNumber)
                    }
                }

                binding.addContactOrNumber.onTextChangeListener {
                    binding.confirmInsertedNumber.beVisibleIf(it.length > 2)
                }
            }
        }

        runOnUiThread {
            binding.confirmInsertedNumber.setOnClickListener {
                val number = binding.addContactOrNumber.value
                val phoneNumber = PhoneNumber(number, 0, "", number)
                val contact = SimpleContact(
                    rawId = number.hashCode(),
                    contactId = number.hashCode(),
                    name = number,
                    photoUri = "",
                    phoneNumbers = arrayListOf(phoneNumber),
                    birthdays = ArrayList(),
                    anniversaries = ArrayList()
                )
                addSelectedContact(contact)
            }
        }
    }

    private fun scrollToBottom() {
        val position = getOrCreateThreadAdapter().currentList.lastIndex
        if (position >= 0) {
            binding.threadMessagesList.smoothScrollToPosition(position)
        }
    }

    private fun setupScrollListener() {
        binding.threadMessagesList.onScroll(
            onScrolled = { dx, dy ->
                tryLoadMoreMessages()
                val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
                val lastVisibleItemPosition = layoutManager.findLastCompletelyVisibleItemPosition()
                val isCloseToBottom =
                    lastVisibleItemPosition >= getOrCreateThreadAdapter().itemCount - SCROLL_TO_BOTTOM_FAB_LIMIT
                val fab = binding.scrollToBottomFab
                if (isCloseToBottom) fab.hide() else fab.show()
            },
            onScrollStateChanged = { newState ->
                if (newState == RecyclerView.SCROLL_STATE_IDLE) tryLoadMoreMessages()
            }
        )
    }

    private fun handleItemClick(any: Any) {
        when {
            any is Message && any.isScheduled -> showScheduledMessageInfo(any)
            any is Message && !any.isMMS && !any.isReceivedMessage() -> showSmsSendResults(any.identity, any.body)
            any is ThreadError -> showSmsSendResults(any.identity, any.messageText, prepareResend = true)
        }
    }

    private fun showSmsSendResults(identity: MessageIdentity, body: String, prepareResend: Boolean = false) {
        ensureBackgroundThread {
            val recipients = if (identity.isMms || identity.isScheduled) emptyList()
                else messagingUtils.groupRecipientsForRetry(identity.id)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (recipients.isEmpty()) {
                    if (prepareResend) {
                        binding.messageHolder.threadTypeMessage.setText(body)
                        messageToResend = identity
                    }
                    return@runOnUiThread
                }
                val results = recipients.joinToString("\n") {
                    getString(R.string.relay_group_send_recipient, it.address, getString(groupRecipientStatus(it)))
                }
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.relay_group_send_results)
                    .setMessage(results)
                    .setNegativeButton(android.R.string.cancel, null)
                if (recipients.any { it.retryable }) {
                    dialog.setPositiveButton(R.string.relay_retry_unsubmitted_sms) { _, _ ->
                        retryGroupSms(identity, body, recipients.map { it.address })
                    }
                }
                dialog.show()
            }
        }
    }

    private fun groupRecipientStatus(recipient: SmsGroupRecipient): Int = when (recipient.outcome) {
        GroupRecipientOutcome.READY -> R.string.relay_group_sms_ready
        GroupRecipientOutcome.WAITING -> R.string.relay_group_sms_waiting
        GroupRecipientOutcome.FAILED -> R.string.relay_group_sms_failed
        GroupRecipientOutcome.PARTIAL -> R.string.relay_group_sms_partial
        GroupRecipientOutcome.SENT -> when {
            'F' in recipient.delivery -> R.string.relay_group_sms_delivery_failed
            recipient.delivery.isNotEmpty() && '?' !in recipient.delivery -> R.string.relay_group_sms_delivered
            else -> R.string.relay_group_sms_sent
        }
    }

    private fun retryGroupSms(identity: MessageIdentity, body: String, addresses: List<String>) {
        if (sendInProgress) return
        if (!hasPermission(PERMISSION_SEND_SMS)) {
            handlePermission(PERMISSION_SEND_SMS) { granted ->
                if (granted) retryGroupSms(identity, body, addresses) else toast(R.string.relay_send_permission_needed)
            }
            return
        }
        val subscriptionId = selectComposerSubscription(addresses) { retryGroupSms(identity, body, addresses) } ?: return
        sendInProgress = true
        checkSendMessageAvailability()
        ensureBackgroundThread {
            try {
                requireActiveSmsSubscription(subscriptionId)
                messagingUtils.retryGroupSms(body, identity.id, subscriptionId, config.enableDeliveryReports)
            } catch (error: Exception) {
                showErrorToast(error)
            } finally {
                runOnUiThread {
                    sendInProgress = false
                    if (!isDestroyed) checkSendMessageAvailability()
                }
            }
        }
    }

    private fun deleteMessages(
        messagesToRemove: List<Message>,
        toRecycleBin: Boolean,
        fromRecycleBin: Boolean,
    ) {
        val messagesToRemoveSet = messagesToRemove.toSet()
        val deletePosition = threadItems.indexOf(messagesToRemove.first())
        messages = messages.toSortedMessages()
            .filterNot { it in messagesToRemoveSet }
        val latestThreadItems = getThreadItems()
        val hasMessages = messages.isNotEmpty()

        runOnUiThread {
            messagesToRemove.forEach { message ->
                message.attachment?.attachments?.forEach { AudioPlayerManager.release(it.getUri()) }
            }
            threadItems = latestThreadItems
            if (!hasMessages) {
                finish()
            } else {
                getOrCreateThreadAdapter().apply {
                    updateMessages(latestThreadItems, scrollPosition = deletePosition)
                    finishActMode()
                }
            }
        }

        messagesToRemove.forEach { message ->
            val messageId = message.id
            if (message.isScheduled) {
                deleteScheduledMessage(messageId)
            } else {
                if (toRecycleBin) {
                    moveMessageToRecycleBin(message)
                } else if (fromRecycleBin) {
                    restoreMessageFromRecycleBin(messageId, message.isMMS)
                } else {
                    deleteMessage(messageId, message.isMMS)
                }
            }
        }
        updateLastConversationMessage(threadId)

        // move all scheduled messages to a temporary thread when there are no real messages left
        if (messages.isNotEmpty() && messages.all { it.isScheduled }) {
            val scheduledMessage = messages.last()
            val fakeThreadId = generateRandomId()
            createTemporaryThread(scheduledMessage, fakeThreadId, conversation)
            updateScheduledMessagesThreadId(messages, fakeThreadId)
            threadId = fakeThreadId
        }
    }

    private fun jumpToMessage(identity: MessageIdentity) {
        if (loadingOlderMessages) return
        loadingOlderMessages = true
        isJumpingToMessage = true
        ensureBackgroundThread {
            val latestThreadItems = synchronized(historyLock) {
                val seen = messages.mapTo(HashSet()) { it.identity }
                val olderPages = ArrayDeque<List<Message>>()
                while (identity !in seen && historyPosition != null) {
                    olderPages.addFirst(readOlderMessages(seen))
                }
                if (olderPages.isNotEmpty()) {
                    messages = (olderPages.flatten() + messages).toSortedMessages()
                }
                getThreadItems()
            }
            runOnUiThread {
                threadItems = latestThreadItems
                val index = latestThreadItems.indexOfFirst { (it as? Message)?.identity == identity }
                getOrCreateThreadAdapter().updateMessages(
                    newMessages = latestThreadItems, scrollPosition = index, smoothScroll = true
                )
                loadingOlderMessages = false
                isJumpingToMessage = false
            }
        }
    }

    private fun tryLoadMoreMessages() {
        if (isJumpingToMessage) return
        val layoutManager = binding.threadMessagesList.layoutManager as LinearLayoutManager
        val firstVisiblePosition = layoutManager.findFirstVisibleItemPosition()
        if (firstVisiblePosition in 0..PREFETCH_THRESHOLD) {
            loadMoreMessages()
        }
    }

    private fun loadMoreMessages() {
        if (historyPosition == null || loadingOlderMessages) return
        loadingOlderMessages = true
        ensureBackgroundThread {
            val latestThreadItems = synchronized(historyLock) {
                val older = readOlderMessages(messages.mapTo(HashSet()) { it.identity })
                messages = (older + messages).toSortedMessages()
                getThreadItems()
            }
            runOnUiThread {
                threadItems = latestThreadItems
                loadingOlderMessages = false
                getOrCreateThreadAdapter().updateMessages(latestThreadItems)
            }
        }
    }

    private fun readOlderMessages(seen: MutableSet<MessageIdentity>): List<Message> {
        val position = historyPosition ?: return emptyList()
        val page = getThreadHistoryPage(position.threadId, isRecycleBin, position.cursor)
        historyPosition = page.next?.let { HistoryPosition(position.threadId, it) }
        return page.messages.filter { seen.add(it.identity) }
    }

    private fun loadConversation() {
        setupButtons()
        setupConversation()
        setupCachedMessages {
            setupThread {
                val searchedMessageId = intent.getLongExtra(SEARCHED_MESSAGE_ID, -1L)
                intent.removeExtra(SEARCHED_MESSAGE_ID)
                if (searchedMessageId != -1L) {
                    jumpToMessage(MessageIdentity(
                        searchedMessageId,
                        intent.getBooleanExtra("searched_is_mms", false),
                        intent.getBooleanExtra("searched_is_scheduled", false),
                    ))
                }
            }
            setupScrollListener()
        }
    }

    private fun setupConversation() {
        ensureBackgroundThread {
            conversation = conversationsDB.getConversationWithThreadId(threadId)
        }
    }

    private fun setupButtons() = binding.apply {
        updateTextColors(threadHolder)
        val palette = com.raku.smsrelay.ui.RelayTokens.palette(this@ThreadActivity)
        com.raku.smsrelay.ui.RelayTheme.applyEdgeToEdgeBars(this@ThreadActivity, palette)
        threadCoordinator.setBackgroundColor(palette.surface)
        threadHolder.setBackgroundColor(palette.surface)
        val textColor = palette.label

        binding.messageHolder.apply {
            updateSendButtonDrawable()
            com.raku.smsrelay.ui.RelayMotion.attachInteractivePress(
                threadSendMessage,
                com.raku.smsrelay.ui.RelayMotion.SCALE_PILL_PRESS,
            )
            confirmManageContacts.applyColorFilter(textColor)
            com.raku.smsrelay.ui.RelayTheme.styleFloatingButton(
                threadAddAttachment,
                color = 0,
                sizeDp = 48f,
            )
            threadAddAttachment.applyColorFilter(palette.onSecondaryContainer)
            threadTypeMessage.background =
                com.raku.smsrelay.ui.RelayDrawables.composerCapsule(this@ThreadActivity, palette)
            threadTypeMessage.setTextColor(palette.label)
            threadTypeMessage.setHintTextColor(palette.hintColor)

            val properPrimaryColor = palette.primary
            threadMessagesFastscroller.updateColors(properPrimaryColor)

            threadCharacterCounter.beVisibleIf(config.showCharacterCounter)
            threadCharacterCounter.setTextSize(TypedValue.COMPLEX_UNIT_PX, getTextSize())

            threadTypeMessage.setTextSize(TypedValue.COMPLEX_UNIT_PX, getTextSize())
            threadSendMessage.setOnClickListener {
                sendMessage()
            }

            threadSendMessage.setOnLongClickListener {
                if (!isScheduledMessage) {
                    launchScheduleSendDialog()
                }
                true
            }

            threadSendMessage.isClickable = false
            checkSendMessageAvailability()
            threadTypeMessage.onTextChangeListener {
                messageToResend = null
                checkSendMessageAvailability()
                val messageString = if (config.useSimpleCharacters) {
                    it.normalizeString()
                } else {
                    it
                }
                val messageLength = SmsMessage.calculateLength(messageString, false)
                @SuppressLint("SetTextI18n")
                threadCharacterCounter.text = "${messageLength[2]}/${messageLength[0]}"
            }

            if (config.sendOnEnter) {
                threadTypeMessage.inputType = EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES
                threadTypeMessage.imeOptions = EditorInfo.IME_ACTION_SEND
                threadTypeMessage.setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_SEND) {
                        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                        return@setOnEditorActionListener true
                    }
                    false
                }

                threadTypeMessage.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP) {
                        sendMessage()
                        return@setOnKeyListener true
                    }
                    false
                }
            }

            confirmManageContacts.setOnClickListener {
                hideKeyboard()
                threadAddContacts.beGone()

                val numbers = HashSet<String>()
                participants.forEach { contact ->
                    contact.phoneNumbers.forEach {
                        numbers.add(it.normalizedNumber)
                    }
                }

                val newThreadId = getThreadId(numbers)
                if (threadId != newThreadId) {
                    hideKeyboard()
                    Intent(this@ThreadActivity, ThreadActivity::class.java).apply {
                        putExtra(THREAD_ID, newThreadId)
                        putExtra(THREAD_NUMBER, Gson().toJson(numbers))
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        startActivity(this)
                    }
                }
            }

            threadTypeMessage.setText(intent.getStringExtra(THREAD_TEXT))
            threadAddAttachment.setOnClickListener {
                if (attachmentPickerHolder.isVisible()) {
                    isAttachmentPickerVisible = false
                    hideAttachmentPicker()
                    window.insetsController(binding.messageHolder.threadTypeMessage)
                        .show(WindowInsetsCompat.Type.ime())
                } else {
                    isAttachmentPickerVisible = true
                    showAttachmentPicker()
                    window.insetsController(binding.messageHolder.threadTypeMessage)
                        .hide(WindowInsetsCompat.Type.ime())
                }
                binding.messageHolder.threadTypeMessage.requestApplyInsets()
            }

            if (intent.extras?.containsKey(THREAD_ATTACHMENT_URI) == true) {
                val uri = intent.getStringExtra(THREAD_ATTACHMENT_URI)!!.toUri()
                addAttachment(uri)
            } else if (intent.extras?.containsKey(THREAD_ATTACHMENT_URIS) == true) {
                (intent.getSerializableExtra(THREAD_ATTACHMENT_URIS) as? ArrayList<Uri>)?.forEach {
                    addAttachment(it)
                }
            }
            scrollToBottomFab.setOnClickListener {
                scrollToBottom()
            }
            scrollToBottomFab.backgroundTintList = ColorStateList.valueOf(palette.surfaceContainerHigh)
            scrollToBottomFab.applyColorFilter(textColor)
        }

        setupScheduleSendUi()
    }

    private fun askForExactAlarmPermissionIfNeeded(callback: () -> Unit = {}) {
        if (isSPlus()) {
            val alarmManager: AlarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
            if (alarmManager.canScheduleExactAlarms()) {
                callback()
            } else {
                PermissionRequiredDialog(
                    activity = this,
                    textId = org.fossify.commons.R.string.allow_alarm_scheduled_messages,
                    positiveActionCallback = {
                        openRequestExactAlarmSettings(BuildConfig.APPLICATION_ID)
                    },
                )
            }
        } else {
            callback()
        }
    }

    private fun hasOnlyScheduledMessages(): Boolean {
        return messages.isNotEmpty() && messages.all { it.isScheduled }
    }

    private fun getProviderThreadParticipants(): ArrayList<SimpleContact>? {
        if (isRecycleBin || threadId <= 0L || hasOnlyScheduledMessages()) {
            return null
        }

        val explicitlySelected = explicitlySelectedRecipients()
        if (explicitlySelected.isNotEmpty() && resolveThreadRecipients(threadId).isNullOrEmpty()) {
            return contactsForSelectedNumbers(explicitlySelected)
        }
        return getThreadParticipants(threadId, null).takeIf { it.isNotEmpty() }
    }

    private fun reconcileProviderParticipants(): Boolean {
        val providerParticipants = getProviderThreadParticipants() ?: return false
        val participantsChanged = participants.getAddresses() != providerParticipants.getAddresses()
        participants = providerParticipants

        if (participantsChanged) {
            runOnUiThread {
                maybeDisableShortCodeReply()
            }
        }

        return participantsChanged
    }

    private fun setupParticipants() {
        if (participants.isEmpty()) {
            participants = if (messages.isEmpty()) {
                val intentNumbers = getPhoneNumbersFromIntent()
                val participants = getThreadParticipants(threadId, null)
                fixParticipantNumbers(participants, intentNumbers)
            } else {
                getProviderThreadParticipants() ?: messages.first().participants
            }
            runOnUiThread {
                maybeDisableShortCodeReply()
            }
        }
    }

    private fun isSpecialNumber(): Boolean {
        val addresses = participants.getAddresses()
        return addresses.any { isShortCodeWithLetters(it) }
    }

    private fun maybeDisableShortCodeReply() {
        if (isSpecialNumber() && !isRecycleBin) {
            currentFocus?.clearFocus()
            hideKeyboard()
            binding.messageHolder.threadTypeMessage.text?.clear()
            binding.messageHolder.root.beGone()
            binding.shortCodeHolder.root.beVisible()
            val textColor = getProperTextColor()
            binding.shortCodeHolder.replyDisabledText.setTextColor(textColor)
            binding.shortCodeHolder.replyDisabledInfo.apply {
                applyColorFilter(textColor)
                setOnClickListener {
                    InvalidNumberDialog(
                        activity = this@ThreadActivity,
                        text = getString(R.string.invalid_short_code_desc)
                    )
                }
                tooltipText = getString(org.fossify.commons.R.string.more_info)
            }
        }
    }

    private fun setupThreadTitle() {
        val title = conversation?.title
        binding.threadToolbar.title = if (!title.isNullOrEmpty()) {
            title
        } else {
            participants.getThreadTitle()
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupSIMSelector() {
        availableSIMCards.clear()
        currentSIMCardIndex = -1
        binding.messageHolder.threadSelectSimIcon.beGone()
        binding.messageHolder.threadSelectSimNumber.beGone()
        val availableSIMs = activeSmsSubscriptions().orEmpty()
        if (availableSIMs.size > 1) {
            availableSIMs.forEach { subscriptionInfo ->
                var label = subscriptionInfo.displayName?.toString() ?: ""
                if (subscriptionInfo.number?.isNotEmpty() == true) {
                    label += " (${subscriptionInfo.number})"
                }
                val simCard = SIMCard(subscriptionInfo.simSlotIndex + 1, subscriptionInfo.subscriptionId, label)
                availableSIMCards.add(simCard)
            }

            val numbers = ArrayList<String>()
            participants.forEach { contact ->
                contact.phoneNumbers.forEach {
                    numbers.add(it.normalizedNumber)
                }
            }

            if (numbers.isEmpty()) {
                return
            }

            currentSIMCardIndex = getProperSimIndex(availableSIMs, numbers)
            binding.messageHolder.threadSelectSimIcon.applyColorFilter(getProperTextColor())
            binding.messageHolder.threadSelectSimIcon.beVisible()
            binding.messageHolder.threadSelectSimNumber.beVisible()

            if (availableSIMCards.isNotEmpty()) {
                binding.messageHolder.threadSelectSimIcon.setOnClickListener {
                    currentSIMCardIndex = (currentSIMCardIndex + 1) % availableSIMCards.size
                    val currentSIMCard = availableSIMCards[currentSIMCardIndex]
                    @SuppressLint("SetTextI18n")
                    binding.messageHolder.threadSelectSimNumber.text = currentSIMCard.id.toString()
                    val currentSubscriptionId = currentSIMCard.subscriptionId
                    numbers.forEach {
                        config.saveUseSIMIdAtNumber(it, currentSubscriptionId)
                    }
                    toast(currentSIMCard.label)
                }
            }

            binding.messageHolder.threadSelectSimNumber.setTextColor(
                getProperTextColor().getContrastColor()
            )
            binding.messageHolder.threadSelectSimNumber.text =
                availableSIMCards.getOrNull(currentSIMCardIndex)?.id?.toString() ?: "?"
        }
    }

    @SuppressLint("MissingPermission")
    private fun getProperSimIndex(
        availableSIMs: List<SubscriptionInfo>,
        numbers: List<String>,
    ): Int {
        val preferences = savedSmsSubscription(numbers)
        if (preferences.size > 1) return -1
        val lastMessage = messages.lastOrNull()
        val requested = preferences.singleOrNull() ?: lastMessage
            ?.takeIf { it.isReceivedMessage() && it.subscriptionId >= 0 }
            ?.subscriptionId
        val selected = usableSmsSubscription(
            availableSIMs.map { it.subscriptionId }, requested, SmsManager.getDefaultSmsSubscriptionId(),
        )
        return availableSIMs.indexOfFirst { it.subscriptionId == selected }
    }

    private fun blockNumber() {
        val numbers = participants.getAddresses()
        val numbersString = TextUtils.join(", ", numbers)
        val question = String.format(
            resources.getString(org.fossify.commons.R.string.block_confirmation),
            numbersString
        )

        ConfirmationDialog(this, question) {
            ensureBackgroundThread {
                numbers.forEach {
                    addBlockedNumber(it)
                }
                refreshConversations()
                finish()
            }
        }
    }

    private fun askConfirmDelete() {
        val confirmationMessage = if (isRecycleBin) R.string.delete_recycled_selection_confirmation else R.string.delete_whole_conversation_confirmation
        ConfirmationDialog(this, getString(confirmationMessage)) {
            ensureBackgroundThread {
                if (isRecycleBin) {
                    emptyMessagesRecycleBinForConversation(threadId)
                } else {
                    deleteConversation(threadId)
                }
                runOnUiThread {
                    refreshConversations()
                    finish()
                }
            }
        }
    }

    private fun askConfirmRestoreAll() {
        ConfirmationDialog(this, getString(R.string.restore_recycled_selection_confirmation)) {
            ensureBackgroundThread {
                restoreAllMessagesFromRecycleBinForConversation(threadId)
                runOnUiThread {
                    refreshConversations()
                    finish()
                }
            }
        }
    }

    private fun archiveConversation() {
        ensureBackgroundThread {
            updateConversationArchivedStatus(threadId, true)
            runOnUiThread {
                refreshConversations()
                finish()
            }
        }
    }

    private fun unarchiveConversation() {
        ensureBackgroundThread {
            updateConversationArchivedStatus(threadId, false)
            runOnUiThread {
                refreshConversations()
                finish()
            }
        }
    }

    private fun dialNumber() {
        val phoneNumber = participants.first().phoneNumbers.first().normalizedNumber
        dialNumber(phoneNumber)
    }

    private fun copyNumberToClipboard() {
        val phoneNumber = conversation?.phoneNumber
            ?.ifEmpty { participants.firstOrNull()?.phoneNumbers?.firstOrNull()?.value }
            ?: return
        copyToClipboard(phoneNumber)
    }

    private fun managePeople() {
        if (binding.threadAddContacts.isVisible()) {
            hideKeyboard()
            binding.threadAddContacts.beGone()
        } else {
            showSelectedContacts()
            binding.threadAddContacts.beVisible()
            binding.addContactOrNumber.requestFocus()
            showKeyboard(binding.addContactOrNumber)
        }
    }

    private fun showSelectedContacts() {
        val properPrimaryColor = getProperPrimaryColor()

        val views = ArrayList<View>()
        participants.forEach { contact ->
            ItemSelectedContactBinding.inflate(layoutInflater).apply {
                val selectedContactBg =
                    AppCompatResources.getDrawable(
                        this@ThreadActivity,
                        R.drawable.item_selected_contact_background
                    )
                (selectedContactBg as LayerDrawable).findDrawableByLayerId(R.id.selected_contact_bg)
                    .applyColorFilter(properPrimaryColor)
                selectedContactHolder.background = selectedContactBg

                selectedContactName.text = contact.name
                selectedContactName.setTextColor(properPrimaryColor.getContrastColor())
                selectedContactRemove.applyColorFilter(properPrimaryColor.getContrastColor())

                selectedContactRemove.setOnClickListener {
                    if (contact.rawId != participants.first().rawId) {
                        removeSelectedContact(contact.rawId)
                    }
                }
                views.add(root)
            }
        }
        showSelectedContact(views)
    }

    private fun addSelectedContact(contact: SimpleContact) {
        binding.addContactOrNumber.setText("")
        if (participants.map { it.rawId }.contains(contact.rawId)) {
            return
        }

        participants.add(contact)
        showSelectedContacts()
        updateMessageType()
    }

    private fun markAsUnread() {
        ensureBackgroundThread {
            conversationsDB.markUnread(threadId)
            markThreadMessagesUnread(threadId)
            runOnUiThread {
                finish()
                bus?.post(Events.RefreshConversations())
            }
        }
    }

    private fun addNumberToContact() {
        val phoneNumber =
            participants.firstOrNull()?.phoneNumbers?.firstOrNull()?.normalizedNumber ?: return
        Intent().apply {
            action = Intent.ACTION_INSERT_OR_EDIT
            type = "vnd.android.cursor.item/contact"
            putExtra(KEY_PHONE, phoneNumber)
            launchActivityIntent(this)
        }
    }

    private fun renameConversation() {
        RenameConversationDialog(this, conversation!!) { title ->
            ensureBackgroundThread {
                conversation = renameConversation(conversation!!, newTitle = title)
                runOnUiThread {
                    setupThreadTitle()
                }
            }
        }
    }

    private fun shouldShowThreadDateTime(
        message: Message,
        prevDateTime: Int,
        prevSIMId: Int,
    ): Boolean {
        val isSentFromDifferentKnownSIM =
            prevSIMId != -1 && message.subscriptionId != -1 && prevSIMId != message.subscriptionId
        return message.date - prevDateTime > MIN_DATE_TIME_DIFF_SECS || isSentFromDifferentKnownSIM
    }

    @SuppressLint("MissingPermission")
    private fun getThreadItems(): List<ThreadItem> {
        if (isFinishing) {
            return emptyList()
        }

        val messageSnapshot = messages.toSortedMessages()
        val items = ArrayList<ThreadItem>()

        val subscriptionIdToSimId = HashMap<Int, String>()
        subscriptionIdToSimId[-1] = "?"
        activeSmsSubscriptions()?.forEach { subscriptionInfo ->
            subscriptionIdToSimId[subscriptionInfo.subscriptionId] = "${subscriptionInfo.simSlotIndex + 1}"
        }

        var prevDateTime = 0
        var prevSIMId = -2
        var hadUnreadItems = false
        val cnt = messageSnapshot.size
        for (i in 0 until cnt) {
            val message = messageSnapshot.getOrNull(i) ?: continue
            // do not show the date/time above every message, only if the difference between the 2 messages is at least MIN_DATE_TIME_DIFF_SECS,
            // or if the message is sent from a different SIM
            if (shouldShowThreadDateTime(message, prevDateTime, prevSIMId)) {
                val simCardID = subscriptionIdToSimId[message.subscriptionId] ?: "?"
                items.add(ThreadDateTime(message.date, simCardID))
                prevDateTime = message.date
            }
            items.add(message)

            if (message.type == Telephony.Sms.MESSAGE_TYPE_FAILED) {
                items.add(ThreadError(message.identity, message.body))
            }

            if (message.type == Telephony.Sms.MESSAGE_TYPE_OUTBOX) {
                items.add(ThreadSending(message.identity))
            }

            if (!isRecycleBin && !message.read) {
                hadUnreadItems = true
                if (message.isScheduled) {
                    messagesDB.markScheduledRead(message.id, message.threadId)
                } else {
                    markMessageRead(message.id, message.isMMS)
                    conversationsDB.markRead(threadId)
                }
            }

            if (i == cnt - 1 && (message.type == Telephony.Sms.MESSAGE_TYPE_SENT)) {
                items.add(
                    ThreadSent(
                        identity = message.identity,
                        delivered = message.status == Telephony.Sms.STATUS_COMPLETE
                    )
                )
            }
            prevSIMId = message.subscriptionId
        }

        if (hadUnreadItems) {
            bus?.post(Events.RefreshConversations())
        }

        return items
    }

    private fun launchActivityForResult(
        intent: Intent,
        requestCode: Int,
        @StringRes error: Int = org.fossify.commons.R.string.no_app_found,
    ) {
        hideKeyboard()
        try {
            startActivityForResult(intent, requestCode)
        } catch (e: ActivityNotFoundException) {
            showErrorToast(getString(error))
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    private fun getAttachmentsDir(): File {
        return File(cacheDir, "attachments").apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    private fun launchCapturePhotoIntent() {
        val imageFile = File.createTempFile("attachment_", ".jpg", getAttachmentsDir())
        capturedImageUri = getMyFileUri(imageFile)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, capturedImageUri)
        }
        launchActivityForResult(intent, CAPTURE_PHOTO_INTENT)
    }

    private fun launchCaptureVideoIntent() {
        val intent = Intent(MediaStore.ACTION_VIDEO_CAPTURE)
        launchActivityForResult(intent, CAPTURE_VIDEO_INTENT)
    }

    private fun launchCaptureAudioIntent() {
        val intent = Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION)
        launchActivityForResult(intent, CAPTURE_AUDIO_INTENT)
    }

    private fun launchGetContentIntent(mimeTypes: Array<String>, requestCode: Int) {
        Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            launchActivityForResult(this, requestCode)
        }
    }

    private fun launchPickContactIntent() {
        Intent(Intent.ACTION_PICK).apply {
            type = ContactsContract.Contacts.CONTENT_TYPE
            launchActivityForResult(this, PICK_CONTACT_INTENT)
        }
    }

    private fun addContactAttachment(contactUri: Uri) {
        ensureBackgroundThread {
            val contact = ContactsHelper(this).getContactFromUri(contactUri)
            if (contact != null) {
                val outputFile = File(getAttachmentsDir(), "${contact.contactId}.vcf")
                val outputStream = outputFile.outputStream()

                VcfExporter().exportContacts(
                    activity = this,
                    outputStream = outputStream,
                    contacts = arrayListOf(contact),
                    showExportingToast = false,
                ) {
                    if (it == ExportResult.EXPORT_OK) {
                        val vCardUri = getMyFileUri(outputFile)
                        runOnUiThread {
                            addAttachment(vCardUri)
                        }
                    } else {
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                    }
                }
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun getAttachmentsAdapter(): AttachmentsAdapter? {
        val adapter = binding.messageHolder.threadAttachmentsRecyclerview.adapter
        return adapter as? AttachmentsAdapter
    }

    private fun getAttachmentSelections() = getAttachmentsAdapter()?.attachments ?: emptyList()

    private fun addAttachment(uri: Uri) {
        val id = uri.toString()
        if (getAttachmentSelections().any { it.id == id }) {
            toast(R.string.duplicate_item_warning)
            return
        }

        val mimeType = contentResolver.getType(uri)
        if (mimeType == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        val isImage = mimeType.isImageMimeType()
        val isGif = mimeType.isGifMimeType()
        if (isGif || !isImage) {
            // is it assumed that images will always be compressed below the max MMS size limit
            val fileSize = getFileSizeFromUri(uri)
            val mmsFileSizeLimit = config.mmsFileSizeLimit
            if (mmsFileSizeLimit != FILE_SIZE_NONE && fileSize > mmsFileSizeLimit) {
                toast(R.string.attachment_sized_exceeds_max_limit, length = Toast.LENGTH_LONG)
                return
            }
        }

        var adapter = getAttachmentsAdapter()
        if (adapter == null) {
            adapter = AttachmentsAdapter(
                activity = this,
                recyclerView = binding.messageHolder.threadAttachmentsRecyclerview,
                onAttachmentsRemoved = {
                    binding.messageHolder.threadAttachmentsRecyclerview.beGone()
                    checkSendMessageAvailability()
                },
                onReady = { checkSendMessageAvailability() }
            )
            binding.messageHolder.threadAttachmentsRecyclerview.adapter = adapter
        }

        binding.messageHolder.threadAttachmentsRecyclerview.beVisible()
        val attachment = AttachmentSelection(
            id = id,
            uri = uri,
            mimetype = mimeType,
            filename = getFilenameFromUri(uri),
            isPending = isImage && !isGif
        )
        adapter.addAttachment(attachment)
        checkSendMessageAvailability()
    }

    private fun savePendingAttachments(state: Bundle) {
        val attachments = pendingAttachmentsToSave ?: return
        state.putStringArrayList("attachment-export", ArrayList(attachments.flatMap {
            listOf(it.uriString, it.mimetype, it.filename)
        }))
    }

    private fun restorePendingAttachments(state: Bundle?) {
        pendingAttachmentsToSave = state?.getStringArrayList("attachment-export")?.chunked(3)?.mapNotNull {
            if (it.size == 3) Attachment(null, 0L, it[0], it[1], 0, 0, it[2]) else null
        }
    }

    private fun saveAttachments(resultData: Intent) {
        val destination = resultData.data ?: return
        val attachments = pendingAttachmentsToSave.orEmpty()
        pendingAttachmentsToSave = null
        if (attachments.isEmpty()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        val flags = resultData.flags
        if (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) {
            val read = flags and FLAG_GRANT_READ_URI_PERMISSION != 0
            val write = flags and FLAG_GRANT_WRITE_URI_PERMISSION != 0
            runCatching {
                when {
                    read && write -> contentResolver.takePersistableUriPermission(
                        destination, FLAG_GRANT_READ_URI_PERMISSION or FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                    write -> contentResolver.takePersistableUriPermission(destination, FLAG_GRANT_WRITE_URI_PERMISSION)
                    read -> contentResolver.takePersistableUriPermission(destination, FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
        ensureBackgroundThread {
            val directory = runCatching {
                if (DocumentsContract.isTreeUri(destination)) DocumentFile.fromTreeUri(this, destination) else null
            }.getOrNull()
            val saved = if (directory != null) {
                attachments.count { attachment ->
                    runCatching {
                        val name = attachment.filename.ifBlank { attachment.uriString.getFilenameFromPath() }
                        val output = checkNotNull(directory.createFile(attachment.mimetype, name))
                        try {
                            copyToUri(attachment.getUri(), output.uri)
                        } catch (error: Exception) {
                            runCatching { output.delete() }
                            throw error
                        }
                    }.isSuccess
                }
            } else if (!DocumentsContract.isTreeUri(destination) && attachments.size == 1) {
                if (runCatching { copyToUri(attachments.first().getUri(), destination) }.isSuccess) 1 else 0
            } else 0
            if (saved == attachments.size) toast(org.fossify.commons.R.string.file_saved)
            else toast(getString(R.string.relay_partial_save, saved, attachments.size))
        }
    }

    private fun checkSendMessageAvailability() {
        binding.messageHolder.apply {
            if (!sendInProgress && (threadTypeMessage.text!!.isNotEmpty() ||
                (getAttachmentSelections().isNotEmpty() && !getAttachmentSelections().any { it.isPending }))) {
                threadSendMessage.isEnabled = true
                threadSendMessage.isClickable = true
                threadSendMessage.alpha = 1.0f
            } else {
                threadSendMessage.isEnabled = false
                threadSendMessage.isClickable = false
                threadSendMessage.alpha = 0.4f
            }
        }

        updateMessageType()
    }

    private fun sendMessage() {
        if (sendInProgress) return
        if (!hasPermission(PERMISSION_SEND_SMS)) {
            handlePermission(PERMISSION_SEND_SMS) { granted ->
                if (granted) sendMessage() else toast(R.string.relay_send_permission_needed)
            }
            return
        }
        var text = binding.messageHolder.threadTypeMessage.value
        if (text.isEmpty() && getAttachmentSelections().isEmpty()) {
            showErrorToast(getString(org.fossify.commons.R.string.unknown_error_occurred))
            return
        }
        scrollToBottom()

        text = removeDiacriticsIfNeeded(text)

        val addresses = participants.getAddresses()
        if (addresses.isEmpty() || addresses.any(String::isBlank)) {
            toast(R.string.relay_confirm_recipients)
            return
        }
        val subscriptionId = selectComposerSubscription(addresses) { sendMessage() } ?: return

        if (isScheduledMessage) {
            sendScheduledMessage(text, subscriptionId)
        } else if (!confirmGroupMessageSendIfNeeded()) {
            sendNormalMessage(text, subscriptionId, addresses)
        }
    }

    private fun selectComposerSubscription(
        addresses: List<String>, plannedSim: Int? = null, retry: (Int?) -> Unit,
    ): Int? {
        val subscriptions = activeSmsSubscriptions()
        if (subscriptions == null) {
            if (!hasPermission(PERMISSION_READ_PHONE_STATE)) {
                handlePermission(PERMISSION_READ_PHONE_STATE) { granted ->
                    if (granted) {
                        setupSIMSelector()
                        retry(null)
                    } else toast(R.string.relay_choose_sim_permission)
                }
            } else toast(R.string.relay_choose_sim_permission)
            return null
        }
        if (subscriptions.isEmpty()) {
            toast(R.string.relay_no_active_sim)
            return null
        }

        val active = subscriptions.map { it.subscriptionId }
        val preferences = savedSmsSubscription(addresses)
        val chosen = availableSIMCards.getOrNull(currentSIMCardIndex)?.subscriptionId
        val inbound = messages.lastOrNull()
            ?.takeIf { it.isReceivedMessage() && it.subscriptionId >= 0 }
            ?.subscriptionId
        val preferred = plannedSim ?: chosen ?: preferences.singleOrNull() ?: inbound
        val selected = when {
            plannedSim != null && plannedSim < 0 -> active.singleOrNull()
            plannedSim == null && preferences.size > 1 && chosen == null -> active.singleOrNull()
            else -> usableSmsSubscription(active, preferred, SmsManager.getDefaultSmsSubscriptionId(), allowSingleReplacement = true)
        }
        if (selected != null) {
            if (active.size == 1) addresses.forEach { number ->
                val old = config.getUseSIMIdAtNumber(number)
                if (old >= 0 && old != selected) config.clearUseSIMIdAtNumber(number)
            }
            return selected
        }
        val options = subscriptions.map { info ->
            RadioItem(info.subscriptionId, info.displayName?.toString().orEmpty().ifBlank { "${info.simSlotIndex + 1}" })
        }.toArrayList()
        RadioGroupDialog(this, options, titleId = R.string.relay_select_sim) { item ->
            val subId = item as Int
            addresses.forEach { config.saveUseSIMIdAtNumber(it, subId) }
            setupSIMSelector()
            retry(subId)
        }
        return null
    }

    private fun requireConversationRecipients(
        thread: Long, addresses: List<String>, explicitlySelected: List<String>,
        isTemporaryThread: Boolean, subscriptionId: Int,
    ) {
        if (isTemporaryThread) return
        val registered = thread.takeIf { it > 0L }?.let(::resolveThreadRecipients)
        val expected = registered?.takeIf { it.isNotEmpty() } ?: explicitlySelected
        check(expected.isNotEmpty() && sameThreadRecipients(expected, addresses, mmsAddressMatcher(subscriptionId))) {
            getString(R.string.relay_confirm_recipients)
        }
    }

    private fun confirmGroupMessageSendIfNeeded(): Boolean {
        if (config.isGroupMessageMmsPreferenceResolved ||
            participants.getAddresses().distinct().size < 2
        ) {
            return false
        }
        if (isGroupMessageConfirmationVisible) {
            return true
        }

        isGroupMessageConfirmationVisible = true
        GroupMessageSendDialog(
            activity = this,
            callback = { sendAsGroupMms ->
                config.sendGroupMessageMMS = sendAsGroupMms
                sendMessage()
            },
            onDismiss = { isGroupMessageConfirmationVisible = false }
        )
        return true
    }

    private fun sendScheduledMessage(text: String, subscriptionId: Int) {
        if (scheduledDateTime.millis < System.currentTimeMillis() + 1000L) {
            toast(R.string.must_pick_time_in_the_future)
            launchScheduleSendDialog(scheduledDateTime)
            return
        }

        if (confirmGroupMessageSendIfNeeded()) {
            return
        }

        if (sendInProgress) return
        val isEditing = editingSchedule
        val messageId = scheduledMessage?.id ?: scheduledDraftId
            ?: java.util.concurrent.ThreadLocalRandom.current().nextLong(-Int.MAX_VALUE.toLong(), -1)
                .also { scheduledDraftId = it }
        val message = buildScheduledMessage(text, subscriptionId, messageId)
        val cachedConversation = conversation
        val draftThread = threadId
        val selected = explicitlySelectedRecipients()
        val temporary = cachedConversation?.isScheduled == true && hasOnlyScheduledMessages()
        sendInProgress = true
        checkSendMessageAvailability()
        ensureBackgroundThread {
            try {
                requireActiveSmsSubscription(subscriptionId)
                requireConversationRecipients(draftThread, message.participants.getAddresses(), selected, temporary, subscriptionId)
                val saved = synchronized(scheduleMutationLock) {
                    val previous = messagesDB.getScheduledMessagesById(messageId).singleOrNull()
                    check(messagesDB.getSmsGroupForSchedule(messageId) == null) {
                        getString(R.string.relay_group_history_unavailable)
                    }
                    check(previous?.type != Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                    if (previous == null || isEditing) {
                        val updated = if (previous == null) message else message.copy(threadId = previous.threadId)
                        // A plan can change between SMS and MMS while being edited.
                        if (previous != null && previous.isMMS != message.isMMS) messagesDB.deleteScheduled(messageId)
                        messagesDB.insertOrUpdate(updated)
                        try {
                            scheduleMessage(updated)
                        } catch (error: Exception) {
                            messagesDB.deleteScheduled(messageId)
                            if (previous != null) messagesDB.insertOrUpdate(previous)
                            throw error
                        }
                        updated
                    } else previous
                }
                if (saved.threadId != threadId || cachedConversation == null) {
                    createTemporaryThread(saved, saved.threadId, cachedConversation)
                }
                threadId = saved.threadId
                refreshedSinceSent = false
                insertOrUpdateMessage(saved)
                runOnUiThread {
                    if (!isDestroyed) {
                        clearCurrentMessage()
                        saveDraftMessage()
                        hideScheduleSendUi()
                        scheduledDraftId = null
                        scheduledMessage = null
                        editingSchedule = false
                    }
                }
            } catch (error: Exception) {
                showErrorToast(error)
            } finally {
                runOnUiThread {
                    sendInProgress = false
                    if (!isDestroyed) checkSendMessageAvailability()
                }
            }
        }
    }

    private fun sendNormalMessage(text: String, subscriptionId: Int, addresses: List<String>) {
        if (sendInProgress) return
        val attachments = buildMessageAttachments()
        val resend = messageToResend
        val originalDraft = binding.messageHolder.threadTypeMessage.value
        val draftThread = threadId
        val selected = explicitlySelectedRecipients()
        val temporary = conversation?.isScheduled == true && hasOnlyScheduledMessages()
        sendInProgress = true
        checkSendMessageAvailability()
        ensureBackgroundThread {
            try {
                requireConversationRecipients(draftThread, addresses, selected, temporary, subscriptionId)
                refreshedSinceSent = false
                sendMessageCompat(text, addresses, subscriptionId, attachments, resend)
                runOnUiThread {
                    if (!isDestroyed && binding.messageHolder.threadTypeMessage.value == originalDraft &&
                        buildMessageAttachments() == attachments) {
                        clearCurrentMessage()
                        saveDraftMessage()
                    }
                }
                val existingMessages = messages.toSortedMessages()
                val newMessages = getMessages(draftThread, limit = maxOf(1, attachments.size))
                    .filterNotInByKey(existingMessages) { it.identity }
                for (message in newMessages) insertOrUpdateMessage(message)
            } catch (error: Exception) {
                showErrorToast(error)
            } finally {
                runOnUiThread {
                    sendInProgress = false
                    if (!isDestroyed) checkSendMessageAvailability()
                }
            }
        }
    }

    private fun clearCurrentMessage() {
        binding.messageHolder.threadTypeMessage.setText("")
        getAttachmentsAdapter()?.clear()
        checkSendMessageAvailability()
    }

    private fun insertOrUpdateMessage(message: Message) {
        val updatedMessages = messages.toSortedMessages().toMutableList()
        val messageIndex = updatedMessages.indexOfFirst { it.identity == message.identity }
        if (messageIndex != -1) {
            updatedMessages[messageIndex] = message
        } else {
            updatedMessages.add(message)
        }
        messages = updatedMessages.toSortedMessages()

        val newItems = getThreadItems()
        runOnUiThread {
            threadItems = newItems
            getOrCreateThreadAdapter().updateMessages(newItems, newItems.lastIndex)
            if (!refreshedSinceSent) {
                refreshMessages()
            }
        }
        messagesDB.insertOrUpdate(message)
        if (shouldUnarchive()) {
            updateConversationArchivedStatus(message.threadId, false)
            refreshConversations()
        }
    }

    // show selected contacts, properly split to new lines when appropriate
    // based on https://stackoverflow.com/a/13505029/1967672
    private fun showSelectedContact(views: ArrayList<View>) {
        binding.selectedContacts.removeAllViews()
        var newLinearLayout = LinearLayout(this)
        newLinearLayout.layoutParams =
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        newLinearLayout.orientation = LinearLayout.HORIZONTAL

        val sideMargin =
            (binding.selectedContacts.layoutParams as RelativeLayout.LayoutParams).leftMargin
        val mediumMargin = resources.getDimension(org.fossify.commons.R.dimen.medium_margin).toInt()
        val parentWidth = realScreenSize.x - sideMargin * 2
        val firstRowWidth =
            parentWidth - resources.getDimension(org.fossify.commons.R.dimen.normal_icon_size)
                .toInt() + sideMargin / 2
        var widthSoFar = 0
        var isFirstRow = true

        for (i in views.indices) {
            val layout = LinearLayout(this)
            layout.orientation = LinearLayout.HORIZONTAL
            layout.gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            layout.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            views[i].measure(0, 0)

            var params = LayoutParams(views[i].measuredWidth, LayoutParams.WRAP_CONTENT)
            params.setMargins(0, 0, mediumMargin, 0)
            layout.addView(views[i], params)
            layout.measure(0, 0)
            widthSoFar += views[i].measuredWidth + mediumMargin

            val checkWidth = if (isFirstRow) firstRowWidth else parentWidth
            if (widthSoFar >= checkWidth) {
                isFirstRow = false
                binding.selectedContacts.addView(newLinearLayout)
                newLinearLayout = LinearLayout(this)
                newLinearLayout.layoutParams =
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                newLinearLayout.orientation = LinearLayout.HORIZONTAL
                params = LayoutParams(layout.measuredWidth, layout.measuredHeight)
                params.topMargin = mediumMargin
                newLinearLayout.addView(layout, params)
                widthSoFar = layout.measuredWidth
            } else {
                if (!isFirstRow) {
                    (layout.layoutParams as LayoutParams).topMargin = mediumMargin
                }
                newLinearLayout.addView(layout)
            }
        }
        binding.selectedContacts.addView(newLinearLayout)
    }

    private fun removeSelectedContact(id: Int) {
        participants =
            participants.filter { it.rawId != id }.toMutableList() as ArrayList<SimpleContact>
        showSelectedContacts()
        updateMessageType()
    }

    private fun explicitlySelectedRecipients(): List<String> =
        if (intent.getBooleanExtra(THREAD_RECIPIENTS_SELECTED, false)) getPhoneNumbersFromIntent() else emptyList()

    private fun contactsForSelectedNumbers(numbers: List<String>): ArrayList<SimpleContact> {
        val title = intent.getStringExtra(THREAD_TITLE).orEmpty()
        return numbers.map { number ->
            val phoneNumber = PhoneNumber(number, 0, "", number)
            SimpleContact(
                rawId = number.hashCode(),
                contactId = number.hashCode(),
                name = if (numbers.size == 1) title.ifBlank { number } else number,
                photoUri = "",
                phoneNumbers = arrayListOf(phoneNumber),
                birthdays = ArrayList(),
                anniversaries = ArrayList(),
            )
        }.toArrayList()
    }

    private fun getPhoneNumbersFromIntent(): ArrayList<String> {
        val numberFromIntent = intent.getStringExtra(THREAD_NUMBER)
        val numbers = ArrayList<String>()

        if (numberFromIntent != null) {
            if (numberFromIntent.startsWith('[') && numberFromIntent.endsWith(']')) {
                val type = object : TypeToken<List<String>>() {}.type
                numbers.addAll(Gson().fromJson(numberFromIntent, type))
            } else {
                numbers.add(numberFromIntent)
            }
        }
        return numbers
    }

    private fun fixParticipantNumbers(
        participants: ArrayList<SimpleContact>,
        properNumbers: ArrayList<String>,
    ): ArrayList<SimpleContact> {
        for (number in properNumbers) {
            for (participant in participants) {
                participant.phoneNumbers = participant.phoneNumbers.map {
                    val numberWithoutPlus = number.replace("+", "")
                    if (numberWithoutPlus == it.normalizedNumber.trim()) {
                        if (participant.name == it.normalizedNumber) {
                            participant.name = number
                        }
                        PhoneNumber(number, 0, "", number)
                    } else {
                        PhoneNumber(it.normalizedNumber, 0, "", it.normalizedNumber)
                    }
                } as ArrayList<PhoneNumber>
            }
        }

        return participants
    }

    fun saveMMS(attachments: List<Attachment>) {
        if (attachments.isEmpty()) return
        pendingAttachmentsToSave = attachments
        if (attachments.size == 1) {
            val attachment = attachments.first()
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = attachment.mimetype
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE, attachment.uriString.split("/").last())
                launchActivityForResult(
                    intent = this,
                    requestCode = PICK_SAVE_FILE_INTENT,
                    error = org.fossify.commons.R.string.system_service_disabled
                )
            }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                launchActivityForResult(
                    intent = this,
                    requestCode = PICK_SAVE_DIR_INTENT,
                    error = org.fossify.commons.R.string.system_service_disabled
                )
            }
        }
    }

    @Subscribe(threadMode = ThreadMode.ASYNC)
    fun refreshMessages(@Suppress("unused") event: Events.RefreshMessages) {
        if (isRecycleBin) {
            return
        }

        refreshedSinceSent = true

        if (isActivityVisible) {
            notificationManager.cancel(threadId.hashCode())
        }

        val providerParticipantsChanged = reconcileProviderParticipants()
        synchronized(historyLock) {
            val messageSnapshot = messages
            val previousIds = messageSnapshot.mapTo(HashSet()) { it.identity }
            val scheduledOnly = messageSnapshot.isNotEmpty() && messageSnapshot.all { it.isScheduled }
            val resolvedThreadId = if (scheduledOnly || threadId <= 0 || messageSnapshot.isEmpty()) {
                getThreadId(participants.getAddresses().toSet()).takeIf { it > 0 } ?: threadId
            } else threadId
            val resolvedPage = getThreadHistoryPage(resolvedThreadId, recycled = false)
            val historyThreadId = if (resolvedPage.messages.isEmpty()) threadId else resolvedThreadId
            val page = if (historyThreadId == resolvedThreadId) resolvedPage else getThreadHistoryPage(historyThreadId, recycled = false)
            if (scheduledOnly && page.messages.isNotEmpty() && historyThreadId != threadId) {
                // update scheduled messages with real thread id
                threadId = historyThreadId
                updateScheduledMessagesThreadId(
                    messages = messageSnapshot.mapNotNull { messagesDB.getScheduledMessagesById(it.id).singleOrNull() },
                    newThreadId = threadId
                )
            }

            historyPosition = page.next?.let { HistoryPosition(historyThreadId, it) }
            messages = (page.messages + messagesDB.getScheduledThreadMessages(threadId)).toSortedMessages()
            messages.filter { !it.isScheduled && !it.isReceivedMessage() && it.identity !in previousIds }
                .forEach { messagesDB.insertOrIgnore(it) }
        }

        setupAdapter()
        runOnUiThread {
            if (providerParticipantsChanged) {
                setupThreadTitle()
            }
            setupSIMSelector()
        }
    }

    private fun isMmsMessage(text: String): Boolean {
        val isGroupMms = participants.size > 1 && config.sendGroupMessageMMS
        val isLongMmsMessage = isLongMmsMessage(text)
        return getAttachmentSelections().isNotEmpty() || isGroupMms || isLongMmsMessage
    }

    private fun updateMessageType() {
        val text = binding.messageHolder.threadTypeMessage.text.toString()
        val stringId = if (isMmsMessage(text)) {
            R.string.mms
        } else {
            R.string.sms
        }
        binding.messageHolder.threadSendMessage.contentDescription = getString(R.string.relay_send_message, getString(stringId))
        updateSendButtonDrawable()
    }

    private fun showScheduledMessageInfo(message: Message) {
        val items = arrayListOf(
            RadioItem(TYPE_EDIT, getString(R.string.update_message)),
            RadioItem(TYPE_SEND, getString(R.string.send_now)),
            RadioItem(TYPE_DELETE, getString(org.fossify.commons.R.string.delete))
        )
        RadioGroupDialog(
            activity = this,
            items = items,
            titleId = R.string.scheduled_message
        ) { any ->
            when (any as Int) {
                TYPE_DELETE -> cancelScheduledMessageAndRefresh(message.id)
                TYPE_EDIT -> editScheduledMessage(message)
                TYPE_SEND -> sendScheduledNow(message)
            }
        }
    }

    private fun sendScheduledNow(message: Message, confirmedSim: Int? = null) {
        if (!hasPermission(PERMISSION_SEND_SMS)) {
            handlePermission(PERMISSION_SEND_SMS) { granted ->
                if (granted) sendScheduledNow(message, confirmedSim) else toast(R.string.relay_send_permission_needed)
            }
            return
        }
        val subscriptionId = confirmedSim ?: selectComposerSubscription(
            message.participants.getAddresses(), plannedSim = message.subscriptionId,
        ) { selected -> sendScheduledNow(message, selected) } ?: return
        ensureBackgroundThread {
            try {
                submitScheduledMessage(message, manual = true, confirmedSim = subscriptionId)
            } catch (error: Exception) {
                showErrorToast(error)
            }
        }
    }

    private fun extractAttachments(message: Message) {
        val messageAttachment = message.attachment
        if (messageAttachment != null) {
            for (attachment in messageAttachment.attachments) {
                addAttachment(attachment.getUri())
            }
        }
    }

    private fun editScheduledMessage(message: Message) {
        scheduledMessage = message
        scheduledDraftId = message.id
        editingSchedule = true
        clearCurrentMessage()
        binding.messageHolder.threadTypeMessage.setText(message.body)
        extractAttachments(message)
        scheduledDateTime = DateTime(message.millis())
        showScheduleMessageDialog()
    }

    private fun cancelScheduledMessageAndRefresh(messageId: Long) {
        messages.firstOrNull { it.id == messageId && it.isScheduled }?.attachment?.attachments?.forEach {
            AudioPlayerManager.release(it.getUri())
        }
        ensureBackgroundThread {
            deleteScheduledMessage(messageId)
            refreshMessages()
        }
    }

    private fun launchScheduleSendDialog(originalDateTime: DateTime? = null) {
        askForExactAlarmPermissionIfNeeded {
            ScheduleMessageDialog(this, originalDateTime) { newDateTime ->
                if (newDateTime != null) {
                    scheduledDateTime = newDateTime
                    showScheduleMessageDialog()
                }
            }
        }
    }

    private fun setupScheduleSendUi() = binding.messageHolder.apply {
        val textColor = getProperTextColor()
        scheduledMessageHolder.background.applyColorFilter(getProperPrimaryColor().darkenColor())
        scheduledMessageIcon.applyColorFilter(textColor)
        scheduledMessageButton.apply {
            setTextColor(textColor)
            setOnClickListener {
                launchScheduleSendDialog(scheduledDateTime)
            }
        }

        discardScheduledMessage.apply {
            applyColorFilter(textColor)
            setOnClickListener {
                hideScheduleSendUi()
                if (scheduledMessage != null) {
                    cancelScheduledMessageAndRefresh(scheduledMessage!!.id)
                    scheduledMessage = null
                }
            }
        }
    }

    private fun showScheduleMessageDialog() {
        isScheduledMessage = true
        updateSendButtonDrawable()
        binding.messageHolder.scheduledMessageHolder.beVisible()

        val dateTime = scheduledDateTime
        val millis = dateTime.millis
        binding.messageHolder.scheduledMessageButton.text =
            if (dateTime.yearOfCentury().get() > DateTime.now().yearOfCentury().get()) {
                millis.formatDate(this)
            } else {
                val flags = FORMAT_SHOW_TIME or FORMAT_SHOW_DATE or FORMAT_NO_YEAR
                DateUtils.formatDateTime(this, millis, flags)
            }
    }

    private fun hideScheduleSendUi() {
        isScheduledMessage = false
        binding.messageHolder.scheduledMessageHolder.beGone()
        updateSendButtonDrawable()
    }

    private fun updateSendButtonDrawable() {
        val palette = com.raku.smsrelay.ui.RelayTokens.palette(this)
        val drawableResId = if (isScheduledMessage) {
            R.drawable.ic_schedule_send_vector
        } else {
            R.drawable.ic_send_vector
        }
        val icon = ResourcesCompat.getDrawable(resources, drawableResId, theme)?.mutate()?.apply {
            applyColorFilter(palette.onPrimary)
        }
        val circleColor = palette.primary
        binding.messageHolder.threadSendMessage.apply {
            text = ""
            setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
            background = com.raku.smsrelay.ui.RelayDrawables.sendCircleWithIcon(
                context = this@ThreadActivity,
                circleColor = circleColor,
                icon = icon,
                sizeDp = 48f,
            )
            elevation = 0f
        }
    }

    private fun buildScheduledMessage(text: String, subscriptionId: Int, messageId: Long): Message {
        val threadId = scheduledMessage?.threadId ?: if (editingSchedule || messages.isNotEmpty()) threadId else messageId
        return Message(
            id = messageId,
            body = text,
            type = MESSAGE_TYPE_QUEUED,
            status = STATUS_NONE,
            participants = participants,
            date = (scheduledDateTime.millis / 1000).toInt(),
            read = false,
            threadId = threadId,
            isMMS = isMmsMessage(text),
            attachment = MessageAttachment(messageId, text, buildMessageAttachments(messageId)),
            senderPhoneNumber = "",
            senderName = "",
            senderPhotoUri = "",
            subscriptionId = subscriptionId,
            isScheduled = true
        )
    }

    private fun buildMessageAttachments(messageId: Long = -1L) = getAttachmentSelections()
        .map { Attachment(null, messageId, it.uri.toString(), it.mimetype, 0, 0, it.filename) }
        .toArrayList()

    private fun setupAttachmentPickerView() = binding.messageHolder.attachmentPicker.apply {
        val buttonColors = arrayOf(
            org.fossify.commons.R.color.md_red_500,
            org.fossify.commons.R.color.md_brown_500,
            org.fossify.commons.R.color.md_pink_500,
            org.fossify.commons.R.color.md_purple_500,
            org.fossify.commons.R.color.md_teal_500,
            org.fossify.commons.R.color.md_green_500,
            org.fossify.commons.R.color.md_indigo_500,
            org.fossify.commons.R.color.md_blue_500
        ).map { ResourcesCompat.getColor(resources, it, theme) }
        arrayOf(
            choosePhotoIcon,
            chooseVideoIcon,
            takePhotoIcon,
            recordVideoIcon,
            recordAudioIcon,
            pickFileIcon,
            pickContactIcon,
            scheduleMessageIcon
        ).forEachIndexed { index, icon ->
            val iconColor = buttonColors[index]
            icon.background.applyColorFilter(iconColor)
            icon.applyColorFilter(iconColor.getContrastColor())
        }

        val textColor = getProperTextColor()
        arrayOf(
            choosePhotoText,
            chooseVideoText,
            takePhotoText,
            recordVideoText,
            recordAudioText,
            pickFileText,
            pickContactText,
            scheduleMessageText
        ).forEach { it.setTextColor(textColor) }

        choosePhoto.setOnClickListener {
            launchGetContentIntent(arrayOf("image/*"), PICK_PHOTO_INTENT)
        }
        chooseVideo.setOnClickListener {
            launchGetContentIntent(arrayOf("video/*"), PICK_VIDEO_INTENT)
        }
        takePhoto.setOnClickListener {
            launchCapturePhotoIntent()
        }
        recordVideo.setOnClickListener {
            launchCaptureVideoIntent()
        }
        recordAudio.setOnClickListener {
            launchCaptureAudioIntent()
        }
        pickFile.setOnClickListener {
            launchGetContentIntent(arrayOf("*/*"), PICK_DOCUMENT_INTENT)
        }
        pickContact.setOnClickListener {
            launchPickContactIntent()
        }
        scheduleMessage.setOnClickListener {
            if (isScheduledMessage) {
                launchScheduleSendDialog(scheduledDateTime)
            } else {
                launchScheduleSendDialog()
            }
        }
    }

    private fun showAttachmentPicker() {
        binding.messageHolder.attachmentPickerDivider.showWithAnimation()
        binding.messageHolder.attachmentPickerHolder.showWithAnimation()
        animateAttachmentButton(rotation = -135f)
    }

    private fun maybeSetupRecycleBinView() {
        if (isRecycleBin) {
            binding.messageHolder.root.beGone()
        }
    }

    private fun hideAttachmentPicker() {
        binding.messageHolder.attachmentPickerDivider.beGone()
        binding.messageHolder.attachmentPickerHolder.apply {
            beGone()
            updateLayoutParams<ConstraintLayout.LayoutParams> {
                height = config.keyboardHeight
            }
        }
        animateAttachmentButton(rotation = 0f)
    }

    private fun animateAttachmentButton(rotation: Float) {
        val button = binding.messageHolder.threadAddAttachment
        button.animate().cancel()
        if (RelayMotion.isReduceMotionEnabled(this)) {
            button.rotation = rotation
        } else {
            button.animate().rotation(rotation)
                .setDuration(RelayMotion.SHORT_4_MS)
                .setInterpolator(RelayMotion.standardEasing)
                .start()
        }
    }

    fun setupMessagingEdgeToEdge() {
        ViewCompat.setOnApplyWindowInsetsListener(
            binding.messageHolder.threadTypeMessage
        ) { view, insets ->
            val type = WindowInsetsCompat.Type.ime()
            val isKeyboardVisible = insets.isVisible(type)
            if (isKeyboardVisible) {
                val keyboardHeight = insets.getInsets(type).bottom
                val bottomBarHeight = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom

                // check keyboard height just to be sure, 150 seems like a good middle ground between ime and navigation bar
                config.keyboardHeight = if (keyboardHeight > 150) {
                    keyboardHeight - bottomBarHeight
                } else {
                    getDefaultKeyboardHeight()
                }
                hideAttachmentPicker()
            } else if (isAttachmentPickerVisible) {
                showAttachmentPicker()
            }

            insets
        }
    }

    companion object {
        private const val TYPE_EDIT = 14
        private const val TYPE_SEND = 15
        private const val TYPE_DELETE = 16
        private const val MIN_DATE_TIME_DIFF_SECS = 300
        private const val SCROLL_TO_BOTTOM_FAB_LIMIT = 20
        private const val PREFETCH_THRESHOLD = 45
    }
}
