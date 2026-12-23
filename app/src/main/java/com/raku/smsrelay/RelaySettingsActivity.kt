package com.raku.smsrelay

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.ui.RelayTopBarHolder
import com.raku.smsrelay.ui.RelayButtonStyle
import com.raku.smsrelay.ui.RelayFieldHolder
import com.raku.smsrelay.ui.RelayButton
import com.raku.smsrelay.ui.RelayDrawables
import com.raku.smsrelay.ui.RelayTheme
import com.raku.smsrelay.ui.RelayMotion
import com.raku.smsrelay.ui.RelayPalette
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayUi
import com.raku.smsrelay.ui.RelaySwitchView
import com.raku.smsrelay.ui.dp
import com.raku.smsrelay.worker.FailureNotifier
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.fossify.commons.activities.maybeLaunchAppUnlockActivity
import org.fossify.commons.extensions.appLockManager
import org.fossify.messages.R

class RelaySettingsActivity : ComponentActivity() {
    private var settingsOperation: Job? = null
    private var reenterCode = false
    private val testId = MutableStateFlow<String?>(null)
    private var awaitingUnlock = false
    private var pendingFormState: Bundle? = null
    private var formRoot: View? = null
    private var actionDialog: Dialog? = null

    private lateinit var palette: RelayPalette
    private lateinit var runtime: RelayRuntime
    private lateinit var enabledSwitch: RelaySwitchView
    private lateinit var selfDelivery: RelaySwitchView
    private var draftSender: String? = null
    private lateinit var senderField: RelayFieldHolder
    private lateinit var recipientField: RelayFieldHolder
    private lateinit var secretField: RelayFieldHolder
    private lateinit var draftPill: TextView
    private lateinit var testFeedback: TextView
    private lateinit var testStatusPill: TextView
    private lateinit var testButton: RelayButton
    private lateinit var historySummary: TextView
    private lateinit var historyToggle: TextView
    private lateinit var historyCard: LinearLayout

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(AWAITING_UNLOCK, awaitingUnlock)
        val formState = if (formRoot == null) pendingFormState else Bundle().apply {
            putBoolean(HISTORY_OPEN, historyCard.visibility == View.VISIBLE)
            putString(TEST_ID, testId.value)
            putString(SENDER_DRAFT, senderField.editText.text.toString())
            putString(RECIPIENT_DRAFT, recipientField.editText.text.toString())
            putBoolean(ENABLED_DRAFT, enabledSwitch.isChecked)
            putBoolean(SELF_DRAFT, selfDelivery.isChecked)
            putBoolean(REENTER_CODE, reenterCode || secretField.editText.text.isNotBlank())
        }
        outState.putBundle(FORM_STATE, formState)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        palette = RelayTokens.palette(this)
        setupEdgeToEdgeWindow()
        pendingFormState = savedInstanceState?.getBundle(FORM_STATE)
        awaitingUnlock = savedInstanceState?.getBoolean(AWAITING_UNLOCK) == true
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (!canUseForm()) return@repeatOnLifecycle
                val dao = runtime.database.forwardMessageDao()
                launch { dao.observeRecent(HISTORY_LIMIT).collect(::renderHistoryRows) }
                testId.collectLatest { id ->
                    if (id != null) dao.observeById(id).distinctUntilChanged().collect(::renderTestStatus)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || awaitingUnlock) return
        if (appLockManager.isLocked()) {
            awaitingUnlock = true
            maybeLaunchAppUnlockActivity(UNLOCK_REQUEST)
            return
        }

        if (formRoot == null) {
            createForm(pendingFormState)
            pendingFormState = null
        }
        formRoot?.visibility = View.VISIBLE
    }

    override fun onPause() {
        formRoot?.visibility = View.INVISIBLE
        actionDialog?.dismiss()
        actionDialog = null
        super.onPause()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // Commons uses startActivityForResult.
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != UNLOCK_REQUEST) return

        awaitingUnlock = false
        if (resultCode != RESULT_OK) finish()
    }

    private fun canUseForm(): Boolean = formRoot?.visibility == View.VISIBLE &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !appLockManager.isLocked()

    private fun createForm(savedInstanceState: Bundle?) {
        runtime = RelayRuntime.get(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.groupSurface)
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
        }
        val contentColumn = buildContentColumn()
        val topBar = buildTopBar()

        scroll.addView(contentColumn)
        root.addView(topBar.barView)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        applyWindowInsets(scroll, topBar.barView, contentColumn)
        bindFormContent(contentColumn, savedInstanceState)
        registerBackGuard()
        formRoot = root
    }

    private fun setupEdgeToEdgeWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }
    }

    private fun buildContentColumn(): LinearLayout {
        val screenWidthDp = resources.configuration.screenWidthDp
        val horizontalMarginDp = if (screenWidthDp >= WIDE_COMPACT_DP) {
            RelayTokens.SPACE_XL_DP
        } else {
            RelayTokens.SPACE_LG_DP
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            val hPad = dp(horizontalMarginDp)
            setPadding(hPad, dp(RelayTokens.SPACE_LG_DP), hPad, dp(RelayTokens.SPACE_3XL_DP))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL,
            ).apply {
                if (screenWidthDp >= RelayTokens.WIDE_SCREEN_BREAKPOINT_DP) {
                    width = dp(RelayTokens.MAX_COMPACT_CONTENT_WIDTH_DP)
                }
            }
        }
    }

    private fun applyWindowInsets(scroll: ScrollView, topBar: View, content: LinearLayout) {
        val baseTopPx = dp(RelayTokens.SPACE_LG_DP)
        val baseBottomPx = dp(RelayTokens.SPACE_3XL_DP)
        val baseSidePx = content.paddingLeft
        val barBaseSidePx = dp(RelayTokens.SPACE_XS_DP)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.ime() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            topBar.setPadding(
                bars.left + barBaseSidePx,
                bars.top,
                bars.right + dp(RelayTokens.SPACE_LG_DP),
                0,
            )
            content.setPadding(
                bars.left + baseSidePx,
                baseTopPx,
                bars.right + baseSidePx,
                bars.bottom + baseBottomPx,
            )
            insets
        }
    }

    private fun buildTopBar(): RelayTopBarHolder {
        draftPill = RelayUi.createStatusPill(
            this,
            getString(R.string.relay_ux_saved),
            palette.success,
        ).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val holder = RelayUi.createTopBar(
            context = this,
            palette = palette,
            titleResId = R.string.relay_ux_title,
            onBackClick = { onBackPressedDispatcher.onBackPressed() },
            trailingView = draftPill,
        )
        holder.inlineTitle.apply {
            ViewCompat.setAccessibilityHeading(this, true)
        }
        return holder
    }

    private fun bindFormContent(panel: LinearLayout, savedInstanceState: Bundle?) {
        val state = runtime.settingsRepository.settings.value

        buildHistorySection(
            panel,
            savedInstanceState?.getBoolean(HISTORY_OPEN) ?: (intent.action == FailureNotifier.ACTION_SHOW_FAILURES),
        )
        panel.addView(RelayUi.createSectionHeader(this, palette, R.string.relay_mail_account))
        val mailCard = RelayUi.createInsetCard(this, palette)
        enabledSwitch = RelayUi.addSwitchRow(
            this,
            mailCard,
            palette,
            R.string.relay_ux_enable,
            savedInstanceState?.getBoolean(ENABLED_DRAFT, state.enabled) ?: state.enabled,
        ) {
            refreshDraft()
        }
        mailCard.addView(TextView(this).apply {
            setText(R.string.relay_forward_scope)
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            val inset = dp(RelayTokens.SPACE_LG_DP)
            setPadding(inset, 0, inset, dp(RelayTokens.SPACE_MD_DP))
        })
        mailCard.addView(RelayUi.createInsetDivider(this, palette))
        selfDelivery = RelayUi.addSwitchRow(
            this, mailCard, palette, R.string.relay_self_delivery,
            savedInstanceState?.getBoolean(SELF_DRAFT, SmtpSettingsPolicy.useSelfDelivery(state))
                ?: SmtpSettingsPolicy.useSelfDelivery(state),
        ) {
            renderDeliveryMode()
            refreshAddress()
        }
        senderField = RelayUi.createInputBlock(
            this,
            mailCard,
            palette,
            R.string.relay_ux_sender,
            savedInstanceState?.getString(SENDER_DRAFT) ?: state.senderEmail,
            password = false,
            onTextChanged = ::refreshAddress,
        )
        recipientField = RelayUi.createInputBlock(
            this,
            mailCard,
            palette,
            R.string.relay_ux_recipient,
            savedInstanceState?.getString(RECIPIENT_DRAFT) ?: state.recipientEmail,
            password = false,
            onTextChanged = ::refreshAddress,
        )
        secretField = RelayUi.createInputBlock(
            this,
            mailCard,
            palette,
            R.string.relay_ux_code,
            "",
            password = true,
            onTextChanged = ::refreshDraft,
        )
        panel.addView(mailCard)

        reenterCode = savedInstanceState?.getBoolean(REENTER_CODE) == true
        renderDeliveryMode()
        draftSender = SmtpConfig.normalizeQqEmail(effectiveSender())
        refreshCodeHint()
        if (reenterCode) secretField.editText.setHint(R.string.relay_credential_reenter)
        refreshDraft()

        val saveBtn = RelayButton(this, RelayButtonStyle.PROMINENT, palette).apply {
            setText(R.string.relay_ux_save)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_LG_DP)
            }
            setOnClickListener { save() }
        }
        panel.addView(saveBtn)

        buildTestSection(panel, savedInstanceState)
        buildAdvancedSection(panel)
        RelayTheme.applyFontScaleToViewTree(panel, RelayTokens.fontScale(this))
        val restoredEnabled = enabledSwitch.isChecked
        lifecycleScope.launch {
            try {
                val config = runtime.settingsRepository.current()
                if (!config.credentialUnavailable) {
                    if (!config.enabled && restoredEnabled == state.enabled && enabledSwitch.isChecked == restoredEnabled) {
                        enabledSwitch.setChecked(false, animate = false, notify = false)
                    }
                    if (!reenterCode) refreshCodeHint()
                    refreshDraft()
                } else if (testId.value == null) {
                    testFeedback.setText(R.string.relay_credential_unavailable)
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                if (testId.value == null) testFeedback.setText(R.string.relay_credential_unavailable)
            }
        }
    }

    private fun buildTestSection(panel: LinearLayout, savedInstanceState: Bundle?) {
        val testCard = RelayUi.createInsetCard(this, palette).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_LG_DP)
            }
            val pad = dp(RelayTokens.SPACE_LG_DP)
            setPadding(pad, pad, pad, pad)
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        testFeedback = TextView(this).apply {
            setText(R.string.relay_ux_test_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            setTextColor(palette.onSurfaceVariant)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        testStatusPill = RelayUi.createStatusPill(this, "", palette.primary).apply {
            visibility = View.GONE
        }
        headerRow.addView(testFeedback)
        headerRow.addView(testStatusPill)
        testCard.addView(headerRow)

        testButton = RelayButton(this, RelayButtonStyle.REGULAR, palette).apply {
            setText(R.string.relay_ux_test)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_MD_DP)
            }
            setOnClickListener { triggerTestDelivery() }
        }
        testCard.addView(testButton)
        panel.addView(testCard)

        testId.value = savedInstanceState?.getString(TEST_ID)
    }

    private fun buildAdvancedSection(panel: LinearLayout) {
        val card = RelayUi.createInsetCard(this, palette).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(RelayTokens.SPACE_XL_DP)
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(RelayTokens.ROW_MIN_HEIGHT_DP)
            background = RelayDrawables.insetRowRipple(this@RelaySettingsActivity, palette)
            val hPad = dp(RelayTokens.SPACE_LG_DP)
            setPadding(hPad, dp(RelayTokens.SPACE_MD_DP), hPad, dp(RelayTokens.SPACE_MD_DP))
            isClickable = true
            isFocusable = true
            setOnClickListener { openAdvancedActions() }
        }
        row.addView(TextView(this).apply {
            setText(R.string.relay_ux_advanced)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_BODY_SP)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(TextView(this).apply {
            text = "›"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_TITLE_3_SP)
            setTextColor(palette.hintColor)
        })
        card.addView(row)
        panel.addView(card)
    }

    private fun buildHistorySection(panel: LinearLayout, expanded: Boolean) {
        val card = RelayUi.createInsetCard(this, palette)
        val inset = dp(RelayTokens.SPACE_LG_DP)
        historySummary = TextView(this).apply {
            setTextColor(palette.label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_BODY_SP)
            setPadding(inset, inset, inset, 0)
            setText(R.string.relay_ux_empty)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        card.addView(historySummary)
        card.addView(TextView(this).apply {
            setText(R.string.relay_delivery_hint)
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            setPadding(inset, dp(RelayTokens.SPACE_XS_DP), inset, dp(RelayTokens.SPACE_SM_DP))
        })
        historyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (expanded) View.VISIBLE else View.GONE
        }
        historyToggle = TextView(this).apply {
            setText(if (expanded) R.string.relay_hide_history else R.string.relay_ux_history)
            setTextColor(palette.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(inset, 0, inset, 0)
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(RelayTokens.MIN_TOUCH_TARGET_DP)
            background = RelayDrawables.insetRowRipple(this@RelaySettingsActivity, palette)
            isFocusable = true
            setOnClickListener {
                val show = historyCard.visibility != View.VISIBLE
                setText(if (show) R.string.relay_hide_history else R.string.relay_ux_history)
                historyCard.visibility = if (show) View.VISIBLE else View.GONE
                historyCard.animate().cancel()
                historyCard.alpha = 1f
                if (show && !RelayMotion.isReduceMotionEnabled(context)) {
                    historyCard.alpha = 0f
                    historyCard.animate().alpha(1f).setDuration(RelayMotion.SHORT_3_MS)
                        .setInterpolator(RelayMotion.standardDecelerate).start()
                }
            }
        }
        card.addView(historyToggle)
        card.addView(historyCard)
        panel.addView(card)
    }

    private fun renderHistoryRows(rows: List<ForwardMessageEntity>) {
        // The DAO puts unresolved failures first. The summary follows actual receipt order.
        val latest = rows.asSequence().filterNot { it.isTest }.maxByOrNull { it.createdAtEpochMs }
        historySummary.text = latest?.let {
            getString(R.string.relay_latest_sms, formatTime(it.createdAtEpochMs), getString(statusLabel(it.status)))
        } ?: getString(R.string.relay_ux_empty)
        historyToggle.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        historyCard.removeAllViews()
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                historyCard.addView(RelayUi.createInsetDivider(this, palette))
            }
            historyCard.addView(createHistoryRowView(row))
        }
        RelayTheme.applyFontScaleToViewTree(historyCard, RelayTokens.fontScale(this))
    }

    private fun createHistoryRowView(row: ForwardMessageEntity): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = dp(RelayTokens.SPACE_LG_DP)
            val vPad = dp(RelayTokens.SPACE_MD_DP)
            setPadding(hPad, vPad, hPad, vPad)
        }
        val topLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val kind = getString(if (row.isTest) R.string.relay_ux_kind_test else R.string.relay_ux_kind_sms)
        val statusText = getString(statusLabel(row.status))
        topLine.addView(TextView(this).apply {
            text = if (row.sender.isBlank() || row.isTest) kind else getString(R.string.relay_ux_history_title, kind, row.sender)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(RelayTokens.SPACE_SM_DP)
            }
        })
        topLine.addView(RelayUi.createStatusPill(this, statusText, statusColor(row.status)))
        item.addView(topLine)

        item.addView(TextView(this).apply {
            text = formatTime(row.createdAtEpochMs)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_FOOTNOTE_SP)
            setTextColor(palette.onSurfaceVariant)
            setPadding(0, dp(RelayTokens.SPACE_XS_DP), 0, 0)
        })

        row.lastError?.takeIf(String::isNotBlank)?.let { error ->
            item.addView(TextView(this).apply {
                text = describeError(error)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_FOOTNOTE_SP)
                setTextColor(if (row.status == ForwardStatus.FILTERED) palette.onSurfaceVariant else palette.errorColor)
                setPadding(0, dp(RelayTokens.SPACE_XS_DP), 0, 0)
            })
        }

        if (row.status == ForwardStatus.FAILED && row.body.isNotEmpty()) {
            item.addView(RelayButton(this, RelayButtonStyle.MINI, palette).apply {
                setText(R.string.relay_ux_retry)
                setWrapWidth()
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(RelayTokens.SPACE_SM_DP)
                }
                setOnClickListener {
                    if (!canUseForm()) return@setOnClickListener
                    isEnabled = false
                    lifecycleScope.launch {
                        try {
                            runtime.retry(row.id)
                        } finally {
                            isEnabled = true
                        }
                    }
                }
            })
        }
        return item
    }

    private fun effectiveSender() = SmtpSettingsPolicy.senderForDelivery(
        selfDelivery.isChecked, senderField.editText.text.toString(), recipientField.editText.text.toString(),
    )

    private fun renderDeliveryMode() {
        val self = selfDelivery.isChecked
        senderField.block.visibility = if (self) View.GONE else View.VISIBLE
        recipientField.caption.setText(if (self) R.string.relay_self_mailbox else R.string.relay_ux_recipient)
        senderField.clearError(palette)
        recipientField.clearError(palette)
    }

    private fun refreshAddress() {
        val sender = SmtpConfig.normalizeQqEmail(effectiveSender())
        if (sender != draftSender) {
            draftSender = sender
            secretField.editText.text.clear()
            secretField.clearError(palette)
            reenterCode = false
            refreshCodeHint()
        }
        refreshDraft()
    }

    private fun refreshCodeHint() {
        val saved = runtime.settingsRepository.settings.value
        secretField.editText.setHint(when {
            SmtpSettingsPolicy.canReuseCode(saved, effectiveSender()) -> R.string.relay_ux_code_saved
            saved.hasAuthorizationCode -> R.string.relay_changed_sender
            else -> R.string.relay_ux_code_new
        })
    }

    private fun isDirty(): Boolean = reenterCode || SmtpSettingsPolicy.hasUnsavedTestSettings(
        runtime.settingsRepository.settings.value,
        enabledSwitch.isChecked,
        effectiveSender(),
        recipientField.editText.text.toString(),
        secretField.editText.text.toString(),
    )

    private fun refreshDraft() {
        val dirty = isDirty()
        RelayUi.styleStatusPill(
            draftPill,
            getString(if (dirty) R.string.relay_ux_unsaved else R.string.relay_ux_saved),
            if (dirty) palette.warning else palette.success,
        )
    }

    private fun save(closeOnSuccess: Boolean = false) {
        if (!canUseForm() || settingsOperation?.isActive == true) return
        val senderValue = effectiveSender()
        val recipientValue = recipientField.editText.text.toString()
        val secretValue = secretField.editText.text.toString()
        val enabled = enabledSwitch.isChecked

        if ((enabled || senderValue.isNotBlank()) && SmtpConfig.normalizeQqEmail(senderValue) == null) {
            val field = if (selfDelivery.isChecked) recipientField else senderField
            field.showError(palette, getString(R.string.relay_ux_invalid_sender))
            return
        }
        if ((enabled || recipientValue.isNotBlank()) && SmtpConfig.normalizeRecipientEmail(recipientValue) == null) {
            recipientField.showError(palette, getString(R.string.relay_ux_invalid_recipient))
            return
        }
        val saved = runtime.settingsRepository.settings.value
        if (enabled && !SmtpSettingsPolicy.canReuseCode(saved, senderValue) && secretValue.isBlank()) {
            secretField.showError(palette, getString(
                if (saved.hasAuthorizationCode) R.string.relay_changed_sender else R.string.relay_ux_missing_code,
            ))
            return
        }

        if (reenterCode && secretValue.isBlank()) {
            secretField.showError(palette, getString(R.string.relay_credential_reenter))
            return
        }
        settingsOperation = lifecycleScope.launch {
            try {
                runtime.settingsRepository.save(enabled, senderValue, recipientValue, secretValue)
                runtime.invalidateOldQueue()
                reenterCode = false
                if (selfDelivery.isChecked && effectiveSender() == senderValue) senderField.editText.setText(senderValue)
                if (runtime.settingsRepository.settings.value.version != saved.version) {
                    testId.value = null
                    testStatusPill.visibility = View.GONE
                    testFeedback.setText(R.string.relay_ux_test_hint)
                    testButton.isEnabled = true
                }
                if (secretField.editText.text.toString() == secretValue) secretField.editText.text.clear()
                refreshCodeHint()
                refreshDraft()
                if (testFeedback.text == getString(R.string.relay_ux_save_before_test)) {
                    testFeedback.setText(R.string.relay_ux_test_hint)
                }
                if (closeOnSuccess && !isDirty()) finish()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                secretField.showError(palette, getString(R.string.relay_settings_write_failed))
            }
        }
    }

    private fun triggerTestDelivery() {
        if (!canUseForm()) return
        if (isDirty()) {
            testFeedback.setText(R.string.relay_ux_save_before_test)
            testStatusPill.visibility = View.GONE
            return
        }
        testButton.isEnabled = false
        testFeedback.setText(R.string.relay_ux_status_queued)
        RelayUi.styleStatusPill(testStatusPill, getString(R.string.relay_ux_status_queued), palette.primary)
        testStatusPill.visibility = View.VISIBLE

        lifecycleScope.launch {
            val id = try {
                runtime.queueTest(this@RelaySettingsActivity)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (id == null) {
                testFeedback.setText(R.string.relay_ux_test_config)
                testStatusPill.visibility = View.GONE
                testButton.isEnabled = true
            } else {
                testId.value = id
            }
        }
    }

    private fun renderTestStatus(row: ForwardMessageEntity?) {
        if (row == null) {
            testFeedback.setText(R.string.relay_ux_test_missing)
            testStatusPill.visibility = View.GONE
            testButton.isEnabled = true
        } else {
            val time = formatTime(row.receivedAtEpochMs)
            val label = getString(statusLabel(row.status))
            testFeedback.text = when {
                row.status == ForwardStatus.SENT -> getString(R.string.relay_test_accepted)
                row.lastError != null -> describeError(row.lastError)
                else -> getString(R.string.relay_ux_test_status, time)
            }
            RelayUi.styleStatusPill(testStatusPill, label, statusColor(row.status))
            testStatusPill.visibility = View.VISIBLE
            testButton.isEnabled = row.status in TERMINAL_STATUSES
        }
    }

    private fun openAdvancedActions() {
        if (!canUseForm()) return
        if (isDirty()) {
            android.widget.Toast.makeText(this, R.string.relay_ux_save_before_clear, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        actionDialog = RelayUi.showActionSheet(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_advanced),
            actionLabel = getString(R.string.relay_ux_clear),
        ) {
            confirmClearCode()
        }
    }

    private fun confirmClearCode() {
        if (!canUseForm()) return
        actionDialog = RelayUi.showAlert(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_clear),
            message = getString(R.string.relay_ux_clear_message),
            actions = listOf(
                getString(android.R.string.cancel) to {},
                getString(R.string.relay_ux_confirm_clear) to {
                    if (canUseForm() && settingsOperation?.isActive != true) settingsOperation = lifecycleScope.launch {
                        try {
                            runtime.settingsRepository.clearAuthorizationCode()
                            runtime.invalidateOldQueue()
                            enabledSwitch.setChecked(false, animate = true, notify = false)
                            refreshCodeHint()
                            refreshDraft()
                            testFeedback.setText(R.string.relay_ux_cleared)
                            testStatusPill.visibility = View.GONE
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            secretField.showError(palette, getString(R.string.relay_settings_write_failed))
                        }
                    }
                },
            ),
            destructiveIndex = 1,
        )
    }

    private fun registerBackGuard() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!canUseForm() || !isDirty()) {
                    finish()
                    return
                }
                actionDialog = RelayUi.showAlert(
                    context = this@RelaySettingsActivity,
                    palette = palette,
                    title = getString(R.string.relay_ux_unsaved),
                    message = getString(R.string.relay_ux_exit_message),
                    actions = listOf(
                        getString(R.string.relay_ux_keep_editing) to {},
                        getString(R.string.relay_ux_discard) to { finish() },
                        getString(R.string.relay_ux_save) to {
                            save(closeOnSuccess = true)
                        },
                    ),
                )
            }
        })
    }

    private fun formatTime(epochMs: Long): String {
        val date = Date(epochMs)
        val day = DateFormat.getDateFormat(this).format(date)
        val time = DateFormat.getTimeFormat(this).format(date)
        return "$day $time"
    }

    private fun statusLabel(status: String): Int = when (status) {
        ForwardStatus.PENDING -> R.string.relay_ux_status_queued
        ForwardStatus.SENDING -> R.string.relay_ux_status_sending
        ForwardStatus.SENT -> R.string.relay_ux_status_sent
        ForwardStatus.RETRY -> R.string.relay_ux_status_retry
        ForwardStatus.FAILED -> R.string.relay_ux_status_failed
        ForwardStatus.FILTERED -> R.string.relay_ux_status_filtered
        ForwardStatus.INVALIDATED -> R.string.relay_status_invalidated
        ForwardStatus.EXPIRED -> R.string.relay_status_expired
        ForwardStatus.LOCAL_INSERT_FAILED -> R.string.relay_status_local_failure
        ForwardStatus.UNKNOWN -> R.string.relay_status_delivery_unknown
        else -> R.string.relay_ux_status_unknown
    }

    private fun describeError(error: String): String {
        val fields = error.split(':', limit = 3)
        val message = getString(when (fields[0]) {
            "SMTP_UNKNOWN" -> R.string.relay_error_unknown
            "SMTP_AUTH" -> R.string.relay_error_auth
            "SMTP_REJECTED" -> R.string.relay_error_rejected
            "SMTP_TEMPORARY" -> R.string.relay_error_temporary
            "SMTP_NETWORK" -> R.string.relay_error_network
            "SENSITIVE" -> R.string.relay_error_sensitive
            "LOCAL_INSERT_FAILED" -> R.string.relay_error_local_insert
            "INVALID_SENDER" -> R.string.relay_ux_invalid_sender
            "INVALID_RECIPIENT" -> R.string.relay_ux_invalid_recipient
            "MISSING_CREDENTIAL" -> R.string.relay_ux_missing_code
            else -> R.string.relay_error_generic
        })
        return if (fields.size == 3 && fields[1].toIntOrNull() in 400..599) {
            getString(R.string.relay_error_diagnostic, message, fields[1], fields[2])
        } else message
    }

    private fun statusColor(status: String): Int = when (status) {
        ForwardStatus.PENDING, ForwardStatus.SENDING -> palette.primary
        ForwardStatus.SENT -> palette.success
        ForwardStatus.RETRY -> palette.warning
        ForwardStatus.FAILED -> palette.errorColor
        ForwardStatus.FILTERED -> palette.info
        else -> palette.neutral
    }

    private companion object {
        const val UNLOCK_REQUEST = 1012
        const val AWAITING_UNLOCK = "relay-awaiting-unlock"
        const val FORM_STATE = "relay-form-state"
        const val SENDER_DRAFT = "relay-sender-draft"
        const val RECIPIENT_DRAFT = "relay-recipient-draft"
        const val ENABLED_DRAFT = "relay-enabled-draft"
        const val SELF_DRAFT = "relay-self-draft"
        const val REENTER_CODE = "relay-reenter-code"
        const val TEST_ID = "relay-test-id"
        const val HISTORY_LIMIT = 25
        const val WIDE_COMPACT_DP = 400
        const val HISTORY_OPEN = "relay-history-open"
        val TERMINAL_STATUSES = setOf(ForwardStatus.SENT, ForwardStatus.FAILED, ForwardStatus.FILTERED,
            ForwardStatus.UNKNOWN, ForwardStatus.INVALIDATED, ForwardStatus.EXPIRED)
    }
}
