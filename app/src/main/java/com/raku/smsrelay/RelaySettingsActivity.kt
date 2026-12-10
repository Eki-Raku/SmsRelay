package com.raku.smsrelay

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.ui.LiquidButtonStyle
import com.raku.smsrelay.ui.LiquidGlassButton
import com.raku.smsrelay.ui.LiquidGlassDrawables
import com.raku.smsrelay.ui.LiquidGlassFossifyTheme
import com.raku.smsrelay.ui.LiquidGlassMotion
import com.raku.smsrelay.ui.LiquidGlassPalette
import com.raku.smsrelay.ui.LiquidGlassTokens
import com.raku.smsrelay.ui.LiquidGlassUi
import com.raku.smsrelay.ui.LiquidSwitchView
import com.raku.smsrelay.ui.dp
import com.raku.smsrelay.ui.dpF
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.fossify.messages.R

class RelaySettingsActivity : ComponentActivity() {
    private var settingsOperation: Job? = null
    private var reenterCode = false
    private var testId: String? = null
    private var testObserver: Job? = null

    private lateinit var palette: LiquidGlassPalette
    private lateinit var runtime: RelayRuntime
    private lateinit var enabledSwitch: LiquidSwitchView
    private lateinit var senderField: FieldHolder
    private lateinit var recipientField: FieldHolder
    private lateinit var secretField: FieldHolder
    private lateinit var draftPill: TextView
    private lateinit var testFeedback: TextView
    private lateinit var testStatusPill: TextView
    private lateinit var testButton: LiquidGlassButton
    private lateinit var historyCard: LinearLayout

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(TEST_ID, testId)
        outState.putString(SENDER_DRAFT, senderField.editText.text.toString())
        outState.putString(RECIPIENT_DRAFT, recipientField.editText.text.toString())
        outState.putBoolean(ENABLED_DRAFT, enabledSwitch.isChecked)
        outState.putBoolean(REENTER_CODE, reenterCode || secretField.editText.text.isNotBlank())
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = LiquidGlassTokens.palette(this)
        runtime = RelayRuntime.get(this)
        RelayRuntime.startResident(this, fromBoot = false)
        setupEdgeToEdgeWindow()

        val root = FrameLayout(this).apply { setBackgroundColor(palette.systemGroupedBackground) }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
        }
        val contentColumn = buildContentColumn()
        val topBar = buildFloatingTopBar(scroll)

        scroll.addView(contentColumn)
        root.addView(scroll)
        root.addView(topBar.barView)
        setContentView(root)

        applyWindowInsets(scroll, topBar.barView, contentColumn)
        bindFormContent(contentColumn, savedInstanceState)
        registerBackGuard()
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
            LiquidGlassTokens.SPACE_XL_DP
        } else {
            LiquidGlassTokens.SPACE_LG_DP
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            val hPad = dp(horizontalMarginDp)
            setPadding(hPad, dp(TOP_CONTENT_OFFSET_DP), hPad, dp(LiquidGlassTokens.SPACE_3XL_DP))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL,
            ).apply {
                if (screenWidthDp >= LiquidGlassTokens.WIDE_SCREEN_BREAKPOINT_DP) {
                    width = dp(LiquidGlassTokens.MAX_COMPACT_CONTENT_WIDTH_DP)
                }
            }
        }
    }

    private fun applyWindowInsets(scroll: ScrollView, topBar: View, content: LinearLayout) {
        val baseTopPx = dp(TOP_CONTENT_OFFSET_DP)
        val baseBottomPx = dp(LiquidGlassTokens.SPACE_3XL_DP)
        val baseSidePx = content.paddingLeft
        val barBaseSidePx = dp(LiquidGlassTokens.SPACE_LG_DP)
        val barBasePad = dp(LiquidGlassTokens.SPACE_SM_DP)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.ime() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            topBar.setPadding(
                bars.left + barBaseSidePx,
                bars.top + barBasePad,
                bars.right + barBaseSidePx,
                barBasePad,
            )
            content.setPadding(
                bars.left + baseSidePx,
                bars.top + baseTopPx,
                bars.right + baseSidePx,
                bars.bottom + baseBottomPx,
            )
            insets
        }
    }

    private fun buildFloatingTopBar(scroll: ScrollView): TopBarHolder {
        val bar = FrameLayout(this).apply {
            val solidTop = if (palette.isDark) TOP_BAR_DARK_COLOR else TOP_BAR_LIGHT_COLOR
            setBackgroundColor(solidTop)
            elevation = dpF(LiquidGlassTokens.SPACE_XS_DP)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
        }
        val bottomHairline = View(this).apply {
            setBackgroundColor(palette.separator)
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                LiquidGlassTokens.SEPARATOR_HEIGHT_PX,
                Gravity.BOTTOM,
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(LiquidGlassTokens.MIN_TOUCH_TARGET_DP)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val backPill = ImageButton(this).apply {
            val size = dp(LiquidGlassTokens.MIN_TOUCH_TARGET_DP)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = LiquidGlassDrawables.secondaryGlassButton(
                this@RelaySettingsActivity,
                palette,
                LiquidGlassTokens.NAV_PILL_SIZE_DP / 2f,
            )
            val pad = dp(BACK_ICON_PADDING_DP)
            setPadding(pad, pad, pad, pad)
            setImageResource(org.fossify.commons.R.drawable.ic_arrow_left_vector)
            setColorFilter(palette.label)
            contentDescription = getString(org.fossify.commons.R.string.back)
            LiquidGlassMotion.attachInteractivePress(this, LiquidGlassMotion.SCALE_PILL_PRESS)
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        }
        val inlineTitle = TextView(this).apply {
            setText(R.string.relay_ux_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_HEADLINE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(palette.label)
            alpha = 0f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply {
                val gap = dp(LiquidGlassTokens.SPACE_SM_DP)
                marginStart = gap
                marginEnd = gap
            }
        }
        draftPill = LiquidGlassUi.createStatusPill(
            this,
            getString(R.string.relay_ux_saved),
            palette.systemGreen,
        ).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        row.addView(backPill)
        row.addView(inlineTitle)
        row.addView(draftPill)
        bar.addView(row)
        bar.addView(bottomHairline)

        val collapseThreshold = dpF(LARGE_TITLE_COLLAPSE_DP)
        scroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val progress = (scrollY / collapseThreshold).coerceIn(0f, 1f)
            inlineTitle.alpha = progress
            bottomHairline.alpha = progress
        }
        return TopBarHolder(bar)
    }

    private fun bindFormContent(panel: LinearLayout, savedInstanceState: Bundle?) {
        val state = runtime.settingsRepository.settings.value

        panel.addView(TextView(this).apply {
            setText(R.string.relay_ux_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_LARGE_TITLE_SP)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(palette.label)
            setPadding(0, 0, 0, dp(LiquidGlassTokens.SPACE_MD_DP))
        })

        val mailCard = LiquidGlassUi.createInsetCard(this, palette)
        enabledSwitch = addSwitchRow(mailCard, R.string.relay_ux_enable, savedInstanceState?.getBoolean(ENABLED_DRAFT, state.enabled) ?: state.enabled) {
            refreshDraft()
        }
        mailCard.addView(LiquidGlassUi.createInsetDivider(this, palette))
        senderField = addInputBlock(mailCard, R.string.relay_ux_sender, savedInstanceState?.getString(SENDER_DRAFT) ?: state.senderEmail, password = false)
        recipientField = addInputBlock(mailCard, R.string.relay_ux_recipient, savedInstanceState?.getString(RECIPIENT_DRAFT) ?: state.recipientEmail, password = false)
        secretField = addInputBlock(mailCard, R.string.relay_ux_code, "", password = true)
        panel.addView(mailCard)

        reenterCode = savedInstanceState?.getBoolean(REENTER_CODE) == true
        refreshCodeHint()
        if (reenterCode) secretField.editText.setHint(R.string.relay_credential_reenter)
        refreshDraft()

        val saveBtn = LiquidGlassButton(this, LiquidButtonStyle.PROMINENT, palette).apply {
            setText(R.string.relay_ux_save)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(LiquidGlassTokens.SPACE_LG_DP)
            }
            setOnClickListener { save() }
        }
        panel.addView(saveBtn)

        buildTestSection(panel, savedInstanceState)
        buildBackgroundSection(panel)
        buildAdvancedSection(panel)
        buildHistorySection(panel)
        LiquidGlassFossifyTheme.applyFontScaleToViewTree(panel, LiquidGlassTokens.fontScale(this))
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
                } else if (testId == null) {
                    testFeedback.setText(R.string.relay_credential_unavailable)
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                if (testId == null) testFeedback.setText(R.string.relay_credential_unavailable)
            }
        }
    }

    private fun buildTestSection(panel: LinearLayout, savedInstanceState: Bundle?) {
        val testCard = LiquidGlassUi.createInsetCard(this, palette).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(LiquidGlassTokens.SPACE_LG_DP)
            }
            val pad = dp(LiquidGlassTokens.SPACE_LG_DP)
            setPadding(pad, pad, pad, pad)
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        testFeedback = TextView(this).apply {
            setText(R.string.relay_ux_test_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_SUBHEADLINE_SP)
            setTextColor(palette.secondaryLabel)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        testStatusPill = LiquidGlassUi.createStatusPill(this, "", palette.systemBlue).apply {
            visibility = View.GONE
        }
        headerRow.addView(testFeedback)
        headerRow.addView(testStatusPill)
        testCard.addView(headerRow)

        testButton = LiquidGlassButton(this, LiquidButtonStyle.REGULAR, palette).apply {
            setText(R.string.relay_ux_test)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(LiquidGlassTokens.SPACE_MD_DP)
            }
            setOnClickListener { triggerTestDelivery() }
        }
        testCard.addView(testButton)
        panel.addView(testCard)

        testId = savedInstanceState?.getString(TEST_ID)
        testId?.let(::observeTest)
    }

    private fun updateBackgroundSetting(update: suspend () -> Unit) {
        lifecycleScope.launch {
            try {
                update()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                android.widget.Toast.makeText(this@RelaySettingsActivity, R.string.relay_settings_write_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun buildBackgroundSection(panel: LinearLayout) {
        val state = runtime.settingsRepository.settings.value
        panel.addView(LiquidGlassUi.createSectionHeader(this, palette, R.string.relay_ux_background))
        val card = LiquidGlassUi.createInsetCard(this, palette)
        addSwitchRow(card, R.string.relay_ux_resident, state.backgroundResidentEnabled) { value ->
            updateBackgroundSetting { runtime.setBackgroundResident(this@RelaySettingsActivity, value) }
        }
        card.addView(LiquidGlassUi.createInsetDivider(this, palette))
        addSwitchRow(card, R.string.relay_ux_autostart, state.autoStartEnabled) { value ->
            updateBackgroundSetting { runtime.settingsRepository.setAutoStart(value) }
        }
        panel.addView(card)
        panel.addView(TextView(this).apply {
            setText(R.string.relay_ux_background_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
            setTextColor(palette.secondaryLabel)
            setPadding(
                dp(LiquidGlassTokens.SPACE_LG_DP),
                dp(LiquidGlassTokens.SPACE_SM_DP),
                dp(LiquidGlassTokens.SPACE_LG_DP),
                0,
            )
        })
    }

    private fun buildAdvancedSection(panel: LinearLayout) {
        val card = LiquidGlassUi.createInsetCard(this, palette).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(LiquidGlassTokens.SPACE_XL_DP)
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(LiquidGlassTokens.ROW_MIN_HEIGHT_DP)
            background = LiquidGlassDrawables.insetRowRipple(this@RelaySettingsActivity, palette)
            val hPad = dp(LiquidGlassTokens.SPACE_LG_DP)
            setPadding(hPad, dp(LiquidGlassTokens.SPACE_MD_DP), hPad, dp(LiquidGlassTokens.SPACE_MD_DP))
            isClickable = true
            isFocusable = true
            setOnClickListener { openAdvancedActions() }
        }
        row.addView(TextView(this).apply {
            setText(R.string.relay_ux_advanced)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_BODY_SP)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(TextView(this).apply {
            text = "›"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_TITLE_3_SP)
            setTextColor(palette.tertiaryLabel)
        })
        card.addView(row)
        panel.addView(card)
    }

    private fun buildHistorySection(panel: LinearLayout) {
        panel.addView(LiquidGlassUi.createSectionHeader(this, palette, R.string.relay_ux_history))
        historyCard = LiquidGlassUi.createInsetCard(this, palette)
        panel.addView(historyCard)

        val dao = runtime.database.forwardMessageDao()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dao.observeRecent(HISTORY_LIMIT).collect { rows ->
                    renderHistoryRows(rows)
                }
            }
        }
    }

    private fun renderHistoryRows(rows: List<ForwardMessageEntity>) {
        historyCard.removeAllViews()
        if (rows.isEmpty()) {
            historyCard.addView(TextView(this).apply {
                setText(R.string.relay_ux_empty)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_SUBHEADLINE_SP)
                setTextColor(palette.secondaryLabel)
                val pad = dp(LiquidGlassTokens.SPACE_LG_DP)
                setPadding(pad, pad, pad, pad)
            })
            return
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                historyCard.addView(LiquidGlassUi.createInsetDivider(this, palette))
            }
            historyCard.addView(createHistoryRowView(row))
        }
        LiquidGlassFossifyTheme.applyFontScaleToViewTree(historyCard, LiquidGlassTokens.fontScale(this))
    }

    private fun createHistoryRowView(row: ForwardMessageEntity): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = dp(LiquidGlassTokens.SPACE_LG_DP)
            val vPad = dp(LiquidGlassTokens.SPACE_MD_DP)
            setPadding(hPad, vPad, hPad, vPad)
        }
        val topLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val kind = getString(if (row.isTest) R.string.relay_ux_kind_test else R.string.relay_ux_kind_sms)
        val statusText = getString(statusLabel(row.status))
        topLine.addView(TextView(this).apply {
            text = getString(R.string.relay_ux_history_title, kind, row.sender.ifBlank { "—" }, statusText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_SUBHEADLINE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(LiquidGlassTokens.SPACE_SM_DP)
            }
        })
        topLine.addView(LiquidGlassUi.createStatusPill(this, statusText, statusColor(row.status)))
        item.addView(topLine)

        item.addView(TextView(this).apply {
            text = formatTime(row.receivedAtEpochMs)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
            setTextColor(palette.secondaryLabel)
            setPadding(0, dp(LiquidGlassTokens.SPACE_XS_DP), 0, 0)
        })

        row.lastError?.takeIf(String::isNotBlank)?.let { error ->
            item.addView(TextView(this).apply {
                text = describeError(error)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
                setTextColor(palette.systemRed)
                setPadding(0, dp(LiquidGlassTokens.SPACE_XS_DP), 0, 0)
            })
        }

        if (row.status == ForwardStatus.FAILED && row.body.isNotEmpty()) {
            item.addView(LiquidGlassButton(this, LiquidButtonStyle.MINI, palette).apply {
                setText(R.string.relay_ux_retry)
                setWrapWidth()
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(LiquidGlassTokens.SPACE_SM_DP)
                }
                setOnClickListener {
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

    private fun addSwitchRow(
        parent: LinearLayout,
        labelResId: Int,
        initialValue: Boolean,
        onChanged: (Boolean) -> Unit,
    ): LiquidSwitchView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            minimumHeight = dp(LiquidGlassTokens.ROW_MIN_HEIGHT_DP)
            val hPad = dp(LiquidGlassTokens.SPACE_LG_DP)
            setPadding(hPad, dp(LiquidGlassTokens.SPACE_XS_DP), dp(SWITCH_ROW_PAD_END_DP), dp(LiquidGlassTokens.SPACE_XS_DP))
        }
        val title = TextView(this).apply {
            setText(labelResId)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_BODY_SP)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(LiquidGlassTokens.SPACE_MD_DP)
            }
        }
        val switchView = LiquidSwitchView(this).apply {
            applyPalette(palette)
            isChecked = initialValue
            contentDescription = getString(labelResId)
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }
        row.setOnClickListener { switchView.toggle() }
        row.addView(title)
        row.addView(switchView)
        parent.addView(row)
        return switchView
    }

    private fun addInputBlock(
        parent: LinearLayout,
        labelResId: Int,
        initialValue: String,
        password: Boolean,
    ): FieldHolder {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = dp(LiquidGlassTokens.SPACE_LG_DP)
            val vPad = dp(LiquidGlassTokens.SPACE_MD_DP)
            setPadding(hPad, vPad, hPad, dp(LiquidGlassTokens.SPACE_SM_DP))
        }
        val caption = TextView(this).apply {
            setText(labelResId)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.secondaryLabel)
            setPadding(0, 0, 0, dp(INPUT_LABEL_GAP_DP))
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = LiquidGlassDrawables.textFieldContainer(
                this@RelaySettingsActivity,
                palette,
                focused = false,
                hasError = false,
            )
            minimumHeight = dp(LiquidGlassTokens.MIN_TOUCH_TARGET_DP)
            setPadding(dp(INPUT_PAD_H_DP), 0, dp(LiquidGlassTokens.SPACE_XS_DP), 0)
        }
        val editText = EditText(this).apply {
            id = View.generateViewId()
            caption.labelFor = id
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_SUBHEADLINE_SP)
            setTextColor(palette.label)
            setHintTextColor(palette.tertiaryLabel)
            inputType = InputType.TYPE_CLASS_TEXT or if (password) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
            if (password) isSaveEnabled = false
            setText(initialValue)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(LiquidGlassTokens.SPACE_XS_DP)
            }
        }
        val errorLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
            setTextColor(palette.systemRed)
            visibility = View.GONE
            setPadding(0, dp(LiquidGlassTokens.SPACE_XS_DP), 0, 0)
        }
        val holder = FieldHolder(editText, inputRow, errorLabel)

        editText.setOnFocusChangeListener { _, hasFocus ->
            inputRow.background = LiquidGlassDrawables.textFieldContainer(
                this@RelaySettingsActivity,
                palette,
                focused = hasFocus,
                hasError = errorLabel.isVisible,
            )
        }
        editText.doAfterTextChanged {
            if (errorLabel.isVisible) {
                holder.clearError(palette)
            }
            refreshDraft()
        }

        inputRow.addView(editText)
        if (password) {
            inputRow.addView(createPasswordToggle(editText))
        }
        block.addView(caption)
        block.addView(inputRow)
        block.addView(errorLabel)
        parent.addView(block)
        return holder
    }

    private fun createPasswordToggle(editText: EditText): ImageView {
        var visible = false
        val size = dp(LiquidGlassTokens.MIN_TOUCH_TARGET_DP)
        return ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            val pad = dp(LiquidGlassTokens.SPACE_MD_DP)
            setPadding(pad, pad, pad, pad)
            setImageResource(R.drawable.ic_eye_on)
            setColorFilter(palette.secondaryLabel)
            contentDescription = getString(R.string.relay_show_code)
            setOnClickListener {
                visible = !visible
                contentDescription = getString(if (visible) R.string.relay_hide_code else R.string.relay_show_code)
                val sel = editText.selectionEnd
                editText.inputType = InputType.TYPE_CLASS_TEXT or if (visible) {
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                if (sel >= 0) editText.setSelection(sel.coerceAtMost(editText.text?.length ?: 0))
                setImageResource(
                    if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye_on,
                )
            }
        }
    }

    private fun refreshCodeHint() {
        secretField.editText.setHint(
            if (runtime.settingsRepository.settings.value.hasAuthorizationCode) {
                R.string.relay_ux_code_saved
            } else {
                R.string.relay_ux_code_new
            },
        )
    }

    private fun isDirty(): Boolean = reenterCode || SmtpSettingsPolicy.hasUnsavedTestSettings(
        runtime.settingsRepository.settings.value,
        enabledSwitch.isChecked,
        senderField.editText.text.toString(),
        recipientField.editText.text.toString(),
        secretField.editText.text.toString(),
    )

    private fun refreshDraft() {
        val dirty = isDirty()
        LiquidGlassUi.styleStatusPill(
            draftPill,
            getString(if (dirty) R.string.relay_ux_unsaved else R.string.relay_ux_saved),
            if (dirty) palette.systemOrange else palette.systemGreen,
        )
    }

    private fun save(closeOnSuccess: Boolean = false) {
        if (settingsOperation?.isActive == true) return
        val senderValue = senderField.editText.text.toString()
        val recipientValue = recipientField.editText.text.toString()
        val secretValue = secretField.editText.text.toString()
        val enabled = enabledSwitch.isChecked

        if ((enabled || senderValue.isNotBlank()) && SmtpConfig.normalizeQqEmail(senderValue) == null) {
            senderField.showError(palette, getString(R.string.relay_ux_invalid_sender))
            return
        }
        if ((enabled || recipientValue.isNotBlank()) && SmtpConfig.normalizeRecipientEmail(recipientValue) == null) {
            recipientField.showError(palette, getString(R.string.relay_ux_invalid_recipient))
            return
        }
        if (enabled && !runtime.settingsRepository.settings.value.hasAuthorizationCode && secretValue.isBlank()) {
            secretField.showError(palette, getString(R.string.relay_ux_missing_code))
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
        if (isDirty()) {
            testFeedback.setText(R.string.relay_ux_save_before_test)
            testStatusPill.visibility = View.GONE
            return
        }
        testButton.isEnabled = false
        testFeedback.setText(R.string.relay_ux_status_queued)
        LiquidGlassUi.styleStatusPill(testStatusPill, getString(R.string.relay_ux_status_queued), palette.systemBlue)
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
                testId = id
                observeTest(id)
            }
        }
    }

    private fun observeTest(id: String) {
        testObserver?.cancel()
        val dao = runtime.database.forwardMessageDao()
        testObserver = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dao.observeById(id).distinctUntilChanged().collect { row ->
                    if (row == null) {
                        testFeedback.setText(R.string.relay_ux_test_missing)
                        testStatusPill.visibility = View.GONE
                        testButton.isEnabled = true
                    } else {
                        val time = formatTime(row.receivedAtEpochMs)
                        val label = getString(statusLabel(row.status))
                        testFeedback.text = getString(R.string.relay_ux_test_status, time, label)
                        LiquidGlassUi.styleStatusPill(testStatusPill, label, statusColor(row.status))
                        testStatusPill.visibility = View.VISIBLE
                        testButton.isEnabled = row.status in TERMINAL_STATUSES
                    }
                }
            }
        }
    }

    private fun openAdvancedActions() {
        if (isDirty()) {
            LiquidGlassUi.styleStatusPill(
                draftPill,
                getString(R.string.relay_ux_save_before_clear),
                palette.systemOrange,
            )
            return
        }
        LiquidGlassUi.showGlassActionSheet(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_advanced),
            actionLabel = getString(R.string.relay_ux_clear),
        ) {
            confirmClearCode()
        }
    }

    private fun confirmClearCode() {
        LiquidGlassUi.showGlassAlert(
            context = this,
            palette = palette,
            title = getString(R.string.relay_ux_clear),
            message = getString(R.string.relay_ux_clear_message),
            actions = listOf(
                getString(android.R.string.cancel) to {},
                getString(R.string.relay_ux_confirm_clear) to {
                    if (settingsOperation?.isActive != true) settingsOperation = lifecycleScope.launch {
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
                if (!isDirty()) {
                    finish()
                    return
                }
                LiquidGlassUi.showGlassAlert(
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
        ForwardStatus.PENDING, ForwardStatus.SENDING -> palette.systemBlue
        ForwardStatus.SENT -> palette.systemGreen
        ForwardStatus.RETRY -> palette.systemOrange
        ForwardStatus.FAILED -> palette.systemRed
        ForwardStatus.FILTERED -> palette.systemTeal
        else -> palette.systemGray
    }

    private data class TopBarHolder(val barView: View)

    private data class FieldHolder(
        val editText: EditText,
        val inputRow: LinearLayout,
        val errorLabel: TextView,
    ) {
        fun showError(palette: LiquidGlassPalette, message: String) {
            errorLabel.text = message
            LiquidGlassMotion.crossfadeTextVisibility(errorLabel, true)
            inputRow.background = LiquidGlassDrawables.textFieldContainer(
                inputRow.context,
                palette,
                focused = true,
                hasError = true,
            )
            editText.requestFocus()
            LiquidGlassMotion.shakeError(inputRow)
        }

        fun clearError(palette: LiquidGlassPalette) {
            LiquidGlassMotion.crossfadeTextVisibility(errorLabel, false)
            inputRow.background = LiquidGlassDrawables.textFieldContainer(
                inputRow.context,
                palette,
                focused = editText.hasFocus(),
                hasError = false,
            )
        }
    }

    private companion object {
        const val SENDER_DRAFT = "relay-sender-draft"
        const val RECIPIENT_DRAFT = "relay-recipient-draft"
        const val ENABLED_DRAFT = "relay-enabled-draft"
        const val REENTER_CODE = "relay-reenter-code"
        const val TEST_ID = "relay-test-id"
        const val HISTORY_LIMIT = 25
        const val WIDE_COMPACT_DP = 400
        const val TOP_CONTENT_OFFSET_DP = 68f
        const val TOP_TITLE_SIDE_CLEARANCE_DP = 112f
        const val LARGE_TITLE_COLLAPSE_DP = 44f
        const val BACK_ICON_PADDING_DP = 12f
        const val INPUT_LABEL_GAP_DP = 6f
        const val INPUT_PAD_H_DP = 14f
        const val SWITCH_ROW_PAD_END_DP = 7f
        const val TOP_BAR_LIGHT_COLOR = 0xFAFAFBFD.toInt()
        const val TOP_BAR_DARK_COLOR = 0xFA141416.toInt()
        val TERMINAL_STATUSES = setOf(ForwardStatus.SENT, ForwardStatus.FAILED, ForwardStatus.FILTERED,
            ForwardStatus.UNKNOWN, ForwardStatus.INVALIDATED, ForwardStatus.EXPIRED)
    }
}
