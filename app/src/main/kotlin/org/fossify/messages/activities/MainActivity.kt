package org.fossify.messages.activities

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.Intent
import android.database.ContentObserver
import androidx.core.net.toUri
import android.os.Handler
import android.os.Looper
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.provider.Telephony
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.appcompat.content.res.AppCompatResources
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.checkAppIconColor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.convertToBitmap
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateSDCardPath
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.LOWER_ALPHA
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.PERMISSION_READ_SMS
import org.fossify.commons.helpers.PERMISSION_SEND_SMS
import org.fossify.commons.helpers.SHORT_ANIMATION_DURATION
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isQPlus
import org.fossify.messages.BuildConfig
import org.fossify.messages.R
import org.fossify.messages.adapters.ConversationsAdapter
import org.fossify.messages.adapters.SearchResultsAdapter
import org.fossify.messages.databinding.ActivityMainBinding
import org.fossify.messages.extensions.checkAndDeleteOldRecycleBinMessages
import org.fossify.messages.extensions.clearAllMessagesIfNeeded
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.extensions.insertOrUpdateConversation
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.helpers.SEARCHED_MESSAGE_ID
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.Events
import org.fossify.messages.extensions.MessageSearch
import org.fossify.messages.extensions.SEARCH_LIMIT
import org.fossify.messages.extensions.SearchPage
import org.fossify.messages.models.SearchResult
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

private const val OBSERVER_DEBOUNCE_MS = 350L
private const val RECENT_THREAD_PREFETCH_LIMIT = 150
private const val SEARCH_DEBOUNCE_MS = 180L

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true
    
    private val MAKE_DEFAULT_APP_REQUEST = 1

    private var storedTextColor = 0
    private var storedFontSize = 0
    private var searchJob: Job? = null
    private var bus: EventBus? = null
    private var inboxPermissionSettingsOpened = false
    private val observerHandler = Handler(Looper.getMainLooper())
    private var telephonyObserver: ContentObserver? = null
    private val refreshRunnable = Runnable {
        if (!isDestroyed && !isFinishing && bus != null) {
            getCachedConversations()
        }
    }

    private val binding by viewBinding(ActivityMainBinding::inflate)

    @SuppressLint("InlinedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        baseConfig.internalStoragePath = internalStoragePath
        updateSDCardPath()
        baseConfig.appId = BuildConfig.APPLICATION_ID
        baseConfig.appSideloadingStatus = 2
        if (baseConfig.appRunCount == 0) {
            baseConfig.wasOrangeIconChecked = true
            checkAppIconColor()
        }
        baseConfig.appRunCount = baseConfig.appRunCount.coerceAtLeast(0) + 1
        setupOptionsMenu()
        refreshMenuItems()

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.conversationsList))

        checkAndDeleteOldRecycleBinMessages()
        clearAllMessagesIfNeeded {
            loadMessages()
        }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        // Commons posts its focus listener during setup. Restore after that listener is registered.
        val menu = binding.mainMenu
        menu.post {
            if (isFinishing || isDestroyed) return@post
            val query = menu.findViewById<android.widget.EditText>(org.fossify.commons.R.id.top_toolbar_search)
            if (query.text.isNotEmpty()) {
                if (!menu.isSearchOpen) {
                    query.clearFocus()
                    menu.focusView()
                }
                binding.searchHolder.animate().cancel()
                binding.searchHolder.beVisible()
                binding.searchHolder.alpha = 1f
                searchTextChanged(query.text.toString(), forceUpdate = true)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (inboxPermissionSettingsOpened && hasPermission(PERMISSION_READ_SMS)) {
            inboxPermissionSettingsOpened = false
            loadMessages()
        } else if (bus != null && hasPermission(PERMISSION_READ_SMS)) {
            scheduleTelephonyRefresh()
        }
        updateMenuColors()
        refreshMenuItems()

        getOrCreateConversationsAdapter().apply {
            if (storedTextColor != getProperTextColor()) {
                updateTextColor(getProperTextColor())
            }

            if (storedFontSize != config.fontSize) {
                updateFontSize()
            }

            updateDrafts()
        }

        updateTextColors(binding.mainCoordinator)
        val palette = applyRelayBar(
            appBar = binding.mainMenu,
            toolbar = binding.mainMenu.requireToolbar(),
            rootView = binding.mainCoordinator,
        )
        binding.searchHolder.setBackgroundColor(palette.surface)
        com.raku.smsrelay.ui.RelayTheme.styleFloatingButton(
            binding.conversationsFab,
            palette.primary,
            sizeDp = 56f,
            elevationDp = 3f,
        )
        val properPrimaryColor = palette.primary
        binding.noConversationsPlaceholder2.setTextColor(properPrimaryColor)
        binding.noConversationsPlaceholder.setTextColor(palette.onSurfaceVariant)
        binding.searchPlaceholder.setTextColor(palette.label)
        binding.searchPlaceholder2.setTextColor(palette.onSurfaceVariant)
        binding.conversationsFastscroller.updateColors(properPrimaryColor)
        binding.conversationsProgressBar.setIndicatorColor(properPrimaryColor)
        binding.conversationsProgressBar.trackColor = properPrimaryColor.adjustAlpha(LOWER_ALPHA)
        checkShortcut()
    }

    override fun onPause() {
        super.onPause()
        storeStateVariables()
    }

    override fun onDestroy() {
        observerHandler.removeCallbacks(refreshRunnable)
        telephonyObserver?.let {
            runCatching { contentResolver.unregisterContentObserver(it) }
        }
        telephonyObserver = null
        super.onDestroy()
        bus?.unregister(this)
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else {
            appLockManager.lock()
            false
        }
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.requireToolbar().inflateMenu(R.menu.menu_main)
        binding.mainMenu.toggleHideOnScroll(true)
        binding.mainMenu.setupMenu()

        binding.mainMenu.onSearchClosedListener = {
            searchJob?.cancel()
            fadeOutSearch()
        }

        binding.mainMenu.onSearchTextChangedListener = { text ->
            if (text.isNotEmpty()) {
                binding.searchHolder.animate().cancel()
                if (binding.searchHolder.alpha < 1f) {
                    binding.searchHolder.fadeIn()
                }
            } else {
                fadeOutSearch()
            }
            searchTextChanged(text)
        }

        binding.mainMenu.requireToolbar().setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.show_recycle_bin -> launchRecycleBin()
                R.id.show_archived -> launchArchivedConversations()
                R.id.settings -> launchSettings()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun refreshMenuItems() {
        binding.mainMenu.requireToolbar().menu.apply {
            findItem(R.id.show_recycle_bin).isVisible = config.useRecycleBin
            findItem(R.id.show_archived).isVisible = config.isArchiveAvailable
            findItem(R.id.about)?.isVisible = false
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == MAKE_DEFAULT_APP_REQUEST) {
            if (resultCode == RESULT_OK) {
                askPermissions()
            } else {
                showInboxAccessExplanation(R.string.relay_sms_role_needed, ::loadMessages)
            }
        }
    }

    private fun storeStateVariables() {
        storedTextColor = getProperTextColor()
        storedFontSize = config.fontSize
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
    }

    private fun loadMessages() {
        if (isQPlus()) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager?.isRoleAvailable(RoleManager.ROLE_SMS) == true) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_SMS)) {
                    askPermissions()
                } else {
                    val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
                    startActivityForResult(intent, MAKE_DEFAULT_APP_REQUEST)
                }
            } else {
                showInboxAccessExplanation(R.string.relay_sms_role_needed) {
                    startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                }
            }
        } else {
            if (Telephony.Sms.getDefaultSmsPackage(this) == packageName) {
                askPermissions()
            } else {
                val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
                startActivityForResult(intent, MAKE_DEFAULT_APP_REQUEST)
            }
        }
    }

    private fun askPermissions() {
        handlePermission(PERMISSION_READ_SMS) { granted ->
            if (!granted) {
                showInboxAccessExplanation(R.string.relay_sms_permission_needed) {
                    inboxPermissionSettingsOpened = true
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = "package:$packageName".toUri()
                    })
                }
                return@handlePermission
            }
            if (bus == null) {
                initMessenger()
                bus = EventBus.getDefault().also { if (!it.isRegistered(this)) it.register(this) }
            }
            handlePermission(PERMISSION_READ_CONTACTS) {
                handleNotificationPermission { allowed ->
                    if (!allowed) PermissionRequiredDialog(
                        activity = this,
                        textId = org.fossify.commons.R.string.allow_notifications_incoming_messages,
                        positiveActionCallback = { openNotificationSettings() },
                    )
                }
            }
        }
    }

    private fun showInboxAccessExplanation(message: Int, retry: () -> Unit) {
        binding.noConversationsPlaceholder2.beVisible()
        binding.noConversationsPlaceholder2.setText(message)
        binding.noConversationsPlaceholder2.setOnClickListener { retry() }
    }

    private fun initMessenger() {
        storeStateVariables()
        registerTelephonyObserver()
        getCachedConversations()
        binding.noConversationsPlaceholder2.setText(R.string.start_conversation)
        binding.noConversationsPlaceholder2.setOnClickListener {
            launchNewConversation()
        }

        binding.conversationsFab.setOnClickListener {
            launchNewConversation()
        }
    }

    private fun registerTelephonyObserver() {
        if (telephonyObserver != null || !hasPermission(PERMISSION_READ_SMS)) return
        val observer = object : ContentObserver(observerHandler) {
            override fun onChange(selfChange: Boolean) {
                scheduleTelephonyRefresh()
            }
        }
        telephonyObserver = observer
        runCatching {
            contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer)
        }
    }

    private fun scheduleTelephonyRefresh() {
        observerHandler.removeCallbacks(refreshRunnable)
        observerHandler.postDelayed(refreshRunnable, OBSERVER_DEBOUNCE_MS)
    }

    private fun getCachedConversations() {
        ensureBackgroundThread {
            val conversations = try {
                conversationsDB.getNonArchived().toMutableList() as ArrayList<Conversation>
            } catch (_: Exception) {
                ArrayList()
            }

            val archived = try {
                conversationsDB.getAllArchived()
            } catch (_: Exception) {
                listOf()
            }

            runOnUiThread {
                setupConversations(conversations, cached = true)
                getNewConversations(
                    (conversations + archived).toMutableList() as ArrayList<Conversation>
                )
            }
            conversations.forEach {
            }
        }
    }

    private fun getNewConversations(cachedConversations: ArrayList<Conversation>) {
        val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        ensureBackgroundThread {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            val conversations = getConversations(privateContacts = privateContacts)
            val conversationsByThread = conversations.associateBy { it.threadId }
            val conversationsByPhone = HashMap<String, Conversation>()
            conversations.forEach { conversationsByPhone.putIfAbsent(it.phoneNumber, it) }
            val cachedThreadIds = cachedConversations.mapTo(HashSet()) { it.threadId }
            val recycledThreadIds = messagesDB.getThreadIdsWithRecycledMessages().toHashSet()

            conversations.forEach { clonedConversation ->
                if (cachedThreadIds.add(clonedConversation.threadId)) {
                    conversationsDB.insertOrUpdate(clonedConversation)
                    cachedConversations.add(clonedConversation)
                }
            }

            cachedConversations.forEach { cachedConversation ->
                val threadId = cachedConversation.threadId

                val isTemporaryThread = cachedConversation.isScheduled
                val isConversationDeleted = threadId !in conversationsByThread
                if (isConversationDeleted && !isTemporaryThread && threadId !in recycledThreadIds) {
                    conversationsDB.deleteThreadId(threadId)
                }

                val newConversation = conversationsByPhone[cachedConversation.phoneNumber]
                if (isTemporaryThread && newConversation != null) {
                    // delete the original temporary thread and move any scheduled messages
                    // to the new thread
                    conversationsDB.deleteThreadId(threadId)
                    messagesDB.getScheduledThreadMessages(threadId)
                        .forEach { message ->
                            messagesDB.insertOrUpdate(
                                message.copy(threadId = newConversation.threadId)
                            )
                        }
                    insertOrUpdateConversation(newConversation, cachedConversation)
                }
            }

            cachedConversations.forEach { cachedConv ->
                val conv = conversationsByThread[cachedConv.threadId]?.takeUnless {
                    Conversation.areContentsTheSame(
                        old = cachedConv, new = it
                    ) && cachedConv.isArchived == it.isArchived
                }
                if (conv != null) {
                    // FIXME: Scheduled message date is being reset here. Conversations with
                    //  scheduled messages will have their original date.
                    insertOrUpdateConversation(conv, cachedConv)
                }
            }

            val allConversations = conversationsDB.getNonArchived() as ArrayList<Conversation>
            runOnUiThread {
                setupConversations(allConversations)
            }

            if (!config.wasInitialMessagesPreloaded) {
                conversations.take(RECENT_THREAD_PREFETCH_LIMIT).map { it.threadId }.forEach { threadId ->
                    val messages = getMessages(threadId, includeScheduledMessages = false)
                    messages.chunked(30).forEach { currentMessages ->
                        messagesDB.insertMessages(*currentMessages.toTypedArray())
                    }
                }
                config.wasInitialMessagesPreloaded = true
            }
        }
    }

    private fun getOrCreateConversationsAdapter(): ConversationsAdapter {
        var currAdapter = binding.conversationsList.adapter
        if (currAdapter == null) {
            hideKeyboard()
            currAdapter = ConversationsAdapter(
                activity = this,
                recyclerView = binding.conversationsList,
                onRefresh = { notifyDatasetChanged() },
                itemClick = { handleConversationClick(it) }
            )

            binding.conversationsList.adapter = currAdapter
            if (areSystemAnimationsEnabled) {
                binding.conversationsList.scheduleLayoutAnimation()
            }
        }
        return currAdapter as ConversationsAdapter
    }

    private fun setupConversations(
        conversations: ArrayList<Conversation>,
        cached: Boolean = false,
    ) {
        val sortedConversations = conversations
            .sortedWith(
                compareByDescending<Conversation> {
                    config.pinnedConversations.contains(it.threadId.toString())
                }.thenByDescending { it.date }
            ).toMutableList() as ArrayList<Conversation>

        if (cached && config.appRunCount == 1) {
            // there are no cached conversations on the first run so we show the
            // loading placeholder and progress until we are done loading from telephony
            showOrHideProgress(conversations.isEmpty())
        } else {
            showOrHideProgress(false)
            showOrHidePlaceholder(conversations.isEmpty())
        }

        try {
            getOrCreateConversationsAdapter().apply {
                updateConversations(sortedConversations) {
                    if (!cached) {
                        showOrHidePlaceholder(currentList.isEmpty())
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun showOrHideProgress(show: Boolean) {
        if (show) {
            binding.conversationsProgressBar.show()
            binding.noConversationsPlaceholder.beVisible()
            binding.noConversationsPlaceholder.text = getString(R.string.loading_messages)
        } else {
            binding.conversationsProgressBar.hide()
            binding.noConversationsPlaceholder.beGone()
        }
    }

    private fun showOrHidePlaceholder(show: Boolean) {
        binding.conversationsFastscroller.beGoneIf(show)
        binding.noConversationsPlaceholder.beVisibleIf(show)
        binding.noConversationsPlaceholder.text = getString(R.string.no_conversations_found)
        binding.noConversationsPlaceholder2.beVisibleIf(show)
    }

    private fun fadeOutSearch() {
        searchJob?.cancel()
        binding.searchHolder.animate()
            .alpha(0f)
            .setDuration(SHORT_ANIMATION_DURATION)
            .withEndAction {
                binding.searchHolder.beGone()
                searchTextChanged("", true)
            }.start()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun notifyDatasetChanged() {
        getOrCreateConversationsAdapter().notifyDataSetChanged()
    }

    private fun handleConversationClick(any: Any) {
        Intent(this, ThreadActivity::class.java).apply {
            val conversation = any as Conversation
            putExtra(THREAD_ID, conversation.threadId)
            putExtra(THREAD_TITLE, conversation.title)
            startActivity(this)
        }
    }

    private fun launchNewConversation() {
        hideKeyboard()
        Intent(this, NewConversationActivity::class.java).apply {
            startActivity(this)
        }
    }

    @SuppressLint("NewApi")
    private fun checkShortcut() {
        val appIconColor = config.appIconColor
        if (config.lastHandledShortcutColor != appIconColor) {
            val newConversation = getCreateNewContactShortcut(appIconColor)

            val manager = getSystemService(ShortcutManager::class.java)
            try {
                manager.dynamicShortcuts = listOf(newConversation)
                config.lastHandledShortcutColor = appIconColor
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getCreateNewContactShortcut(appIconColor: Int): ShortcutInfo {
        val newEvent = getString(R.string.new_conversation)
        val drawable =
            AppCompatResources.getDrawable(this, org.fossify.commons.R.drawable.shortcut_plus)

        (drawable as LayerDrawable).findDrawableByLayerId(
            org.fossify.commons.R.id.shortcut_plus_background
        ).applyColorFilter(appIconColor)

        val bmp = drawable.convertToBitmap()

        val intent = Intent(this, NewConversationActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        return ShortcutInfo.Builder(this, "new_conversation")
            .setShortLabel(newEvent)
            .setLongLabel(newEvent)
            .setIcon(Icon.createWithBitmap(bmp))
            .setIntent(intent)
            .setRank(0)
            .build()
    }

    private fun searchTextChanged(text: String, forceUpdate: Boolean = false) {
        if (!binding.mainMenu.isSearchOpen && !forceUpdate) {
            return
        }

        searchJob?.cancel()
        binding.searchPlaceholder2.beGoneIf(text.length >= 2)
        binding.searchResultsList.beGone()
        binding.searchPlaceholder.beVisible()
        binding.searchPlaceholder.setText(org.fossify.commons.R.string.no_items_found)
        if (text.length < 2) return
        binding.searchPlaceholder.setText(R.string.relay_searching)
        searchJob = lifecycleScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            val page = try {
                withContext(Dispatchers.IO) { MessageSearch(applicationContext, text).run() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                SearchPage(arrayListOf(), partial = true, limited = false)
            }
            if (binding.mainMenu.isSearchOpen || forceUpdate) showSearchResults(page, text)
        }
    }

    private fun showSearchResults(page: SearchPage, searchedText: String) {
        val searchResults = page.results
        binding.searchResultsList.beVisibleIf(searchResults.isNotEmpty())
        binding.searchPlaceholder.beVisibleIf(searchResults.isEmpty() || page.partial || page.limited)
        binding.searchPlaceholder.text = when {
            page.partial -> getString(R.string.relay_search_partial)
            page.limited -> resources.getQuantityString(
                R.plurals.relay_search_limited, SEARCH_LIMIT, SEARCH_LIMIT,
            )
            else -> getString(org.fossify.commons.R.string.no_items_found)
        }

        val currAdapter = binding.searchResultsList.adapter
        if (currAdapter == null) {
            SearchResultsAdapter(this, searchResults, binding.searchResultsList, searchedText) {
                hideKeyboard()
                Intent(this, ThreadActivity::class.java).apply {
                    putExtra(THREAD_ID, (it as SearchResult).threadId)
                    putExtra(THREAD_TITLE, it.title)
                    putExtra(SEARCHED_MESSAGE_ID, it.messageId)
                    putExtra("searched_is_mms", it.isMms)
                    putExtra("searched_is_scheduled", it.isScheduled)
                    startActivity(this)
                }
            }.apply {
                binding.searchResultsList.adapter = this
            }
        } else {
            (currAdapter as SearchResultsAdapter).updateItems(searchResults, searchedText)
        }
    }

    private fun launchRecycleBin() {
        hideKeyboard()
        startActivity(Intent(applicationContext, RecycleBinConversationsActivity::class.java))
    }

    private fun launchArchivedConversations() {
        hideKeyboard()
        startActivity(Intent(applicationContext, ArchivedConversationsActivity::class.java))
    }

    private fun launchSettings() {
        hideKeyboard()
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshConversations(@Suppress("unused") event: Events.RefreshConversations) {
        initMessenger()
    }
}
