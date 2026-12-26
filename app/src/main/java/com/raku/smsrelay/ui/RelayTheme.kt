package com.raku.smsrelay.ui

import android.app.Activity
import androidx.core.view.forEach
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.raku.smsrelay.RelayRuntime
import org.fossify.messages.R
import org.fossify.messages.databinding.ActivitySettingsBinding

/**
 * Material 3 theme & ViewBinding styling helper for all screens and dialogs.
 * Applies cool blue M3 surface hierarchy, flat opaque app bars, ripple feedback, M3 FAB,
 * and upgrades legacy switches/checkboxes to M3 `RelaySwitchView` / `RelayCheckboxView`.
 */
object RelayTheme {
    private const val SECTION_TOP_DP = 20f
    private const val SECTION_BOTTOM_DP = 8f
    private const val NARROW_WIDTH_DP = 360
    private const val LARGE_TEXT_SCALE = 1.3f
    private const val CARD_SIDE_MARGIN_DP = 16f
    private const val HEADER_PAD_H_DP = 20f
    private const val SWITCH_ROW_PAD_END_DP = 12f
    private const val FAB_RIPPLE_ALPHA = 0x26
    private const val TAG_UPGRADED_SWITCH = "relay_upgraded_switch"

    fun applyEdgeToEdgeBars(activity: Activity, palette: RelayPalette) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }
    }

    /**
     * Flat Material 3 app bar styling applied to all XML-backed screens.
     */
    fun styleAppBar(
        activity: Activity,
        appBar: View,
        toolbar: MaterialToolbar,
        rootBackground: View? = null,
        groupedSurface: Boolean = false,
    ): RelayPalette {
        val palette = RelayTokens.palette(activity)
        applyEdgeToEdgeBars(activity, palette)
        rootBackground?.setBackgroundColor(
            if (groupedSurface) palette.groupSurface else palette.surface,
        )
        appBar.background = RelayDrawables.toolbarSurface(palette)
        appBar.elevation = 0f
        appBar.stateListAnimator = null

        toolbar.background = null
        toolbar.setTitleTextColor(palette.label)
        toolbar.setSubtitleTextColor(palette.onSurfaceVariant)
        toolbar.navigationIcon?.mutate()?.setTint(palette.label)
        toolbar.overflowIcon?.mutate()?.setTint(palette.label)
        toolbar.menu.forEach { item ->
            item.icon?.mutate()?.setTint(palette.label)
        }
        return palette
    }

    fun styleSettingsScreen(activity: Activity, binding: ActivitySettingsBinding) {
        val palette = styleAppBar(
            activity = activity,
            appBar = binding.settingsAppbar,
            toolbar = binding.settingsToolbar,
            rootBackground = binding.settingsCoordinator,
            groupedSurface = true,
        )
        binding.settingsNestedScrollview.setBackgroundColor(palette.groupSurface)
        binding.settingsHolder.setBackgroundColor(palette.groupSurface)

        val hPad = activity.dp(CARD_SIDE_MARGIN_DP)
        binding.settingsHolder.setPadding(
            hPad,
            activity.dp(RelayTokens.SPACE_MD_DP),
            hPad,
            activity.dp(RelayTokens.SPACE_2XL_DP),
        )

        styleRelayHeroCard(activity, binding, palette)

        val sectionLabels = listOf(
            binding.settingsColorCustomizationSectionLabel,
            binding.settingsGeneralSettingsLabel,
            binding.settingsNotificationsLabel,
            binding.settingsOutgoingMessagesLabel,
            binding.settingsArchivedMessagesLabel,
            binding.settingsRecycleBinLabel,
            binding.settingsSecurityLabel,
            binding.settingsMigratingLabel,
        )
        sectionLabels.forEach { label ->
            label.setTextColor(palette.onSurfaceVariant)
            label.setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_SUBHEADLINE_SP)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_SUBHEADLINE_SP)
            label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            label.setPadding(
                activity.dp(RelayTokens.SPACE_XS_DP),
                activity.dp(SECTION_TOP_DP),
                activity.dp(RelayTokens.SPACE_XS_DP),
                activity.dp(SECTION_BOTTOM_DP),
            )
        }

        val groupCards = listOf(
            binding.settingsGroupColorCard,
            binding.settingsGroupGeneralCard,
            binding.settingsGroupNotificationsCard,
            binding.settingsGroupOutgoingCard,
            binding.settingsGroupArchiveCard,
            binding.settingsGroupRecycleCard,
            binding.settingsGroupSecurityCard,
            binding.settingsGroupMigratingCard,
        )
        groupCards.forEach { card ->
            card.background = RelayDrawables.insetGroupCard(activity, palette)
            card.clipToOutline = true
            card.elevation = 0f
            styleCardRows(activity, card, palette)
        }

        val scale = RelayTokens.fontScale(activity)
        RelayViewStyling.applyFontScaleToViewTree(binding.settingsHolder, scale)
    }

    /**
     * Upgrades a legacy `CompoundButton` / `MyMaterialSwitch` inside any holder row into
     * an M3 `RelaySwitchView` while preserving the holder's click contract & state.
     */
    fun upgradeLegacySwitchHolder(
        activity: Activity,
        holder: ViewGroup,
        legacySwitch: CompoundButton,
        palette: RelayPalette = RelayTokens.palette(activity),
    ): RelaySwitchView {
        val existing = holder.findViewWithTag<RelaySwitchView>(TAG_UPGRADED_SWITCH)
        if (existing != null) {
            existing.applyPalette(palette)
            if (existing.isChecked != legacySwitch.isChecked) {
                existing.setChecked(legacySwitch.isChecked, animate = false, notify = false)
            }
            return existing
        }

        legacySwitch.visibility = View.GONE
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val title = TextView(activity).apply {
            text = legacySwitch.text
            setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_BODY_SP)
            val textSp = RelayTokens.TEXT_BODY_SP * RelayTokens.fontScale(activity)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = activity.dp(RelayTokens.SPACE_MD_DP)
            }
        }
        val m3Switch = RelaySwitchView(activity).apply {
            tag = TAG_UPGRADED_SWITCH
            applyPalette(palette)
            isChecked = legacySwitch.isChecked
            contentDescription = legacySwitch.text
            setOnCheckedChangeListener { _, _ ->
                holder.performClick()
                if (isChecked != legacySwitch.isChecked) {
                    setChecked(legacySwitch.isChecked, animate = true, notify = false)
                }
            }
        }
        legacySwitch.setOnCheckedChangeListener { _, checked ->
            if (m3Switch.isChecked != checked) {
                m3Switch.setChecked(checked, animate = true, notify = false)
            }
        }
        holder.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (m3Switch.isChecked != legacySwitch.isChecked) {
                m3Switch.setChecked(legacySwitch.isChecked, animate = true, notify = false)
            }
            if (title.text != legacySwitch.text) {
                title.text = legacySwitch.text
            }
        }

        row.addView(title)
        row.addView(m3Switch)
        holder.addView(row)
        holder.setPadding(
            activity.dp(HEADER_PAD_H_DP),
            activity.dp(RelayTokens.SPACE_XS_DP),
            activity.dp(SWITCH_ROW_PAD_END_DP),
            activity.dp(RelayTokens.SPACE_XS_DP),
        )
        return m3Switch
    }

    fun updateRelayHeroStatus(activity: Activity, binding: ActivitySettingsBinding) {
        val palette = RelayTokens.palette(activity)
        val enabled = runCatching {
            RelayRuntime.get(activity).settingsRepository.settings.value.enabled
        }.getOrDefault(false)
        val statusText = activity.getString(
            if (enabled) R.string.relay_status_enabled else R.string.relay_status_disabled,
        )
        val accent = if (enabled) palette.success else palette.neutral
        RelayUi.styleStatusPill(binding.relaySettingsStatusPill, statusText, accent)
    }

    private fun styleRelayHeroCard(
        activity: Activity,
        binding: ActivitySettingsBinding,
        palette: RelayPalette,
    ) {
        binding.relaySettings.apply {
            background = RelayDrawables.insetGroupCard(activity, palette)
            clipToOutline = true
            elevation = 0f
            foreground = RelayDrawables.insetRowRipple(palette)
            RelayMotion.attachInteractivePress(this, RelayMotion.SCALE_PILL_PRESS)
        }
        binding.relaySettingsIconBadge.imageTintList = ColorStateList.valueOf(palette.onPrimaryContainer)
        binding.relaySettingsIconBadge.background = RelayDrawables.flatCapsule(
            activity,
            palette.primaryContainer,
            RelayTokens.RADIUS_SUB_CARD_DP,
        )
        binding.relaySettingsTitle.setTextColor(palette.label)
        binding.relaySettingsTitle.setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_HEADLINE_SP)
        binding.relaySettingsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_HEADLINE_SP)
        binding.relaySettingsSubtitle.setTextColor(palette.onSurfaceVariant)
        binding.relaySettingsSubtitle.setTag(R.id.tag_base_text_size_sp, RelayTokens.TEXT_CAPTION_1_SP)
        binding.relaySettingsSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_CAPTION_1_SP)
        binding.relaySettingsChevron.setTextColor(palette.hintColor)
        val config = activity.resources.configuration
        val largeText = config.fontScale * RelayTokens.fontScale(activity) >= LARGE_TEXT_SCALE
        if (config.screenWidthDp < NARROW_WIDTH_DP || largeText) {
            val details = binding.relaySettingsTitle.parent as LinearLayout
            val status = binding.relaySettingsStatusPill
            if (status.parent != details) {
                binding.relaySettings.removeView(status)
                val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
                details.addView(status, LinearLayout.LayoutParams(wrap, wrap).apply {
                    topMargin = activity.dp(RelayTokens.SPACE_SM_DP)
                })
            }
        }
        updateRelayHeroStatus(activity, binding)
    }

    private fun styleCardRows(activity: Activity, card: LinearLayout, palette: RelayPalette) {
        val vPad = activity.dp(RelayTokens.SPACE_MD_DP)
        val hPad = activity.dp(HEADER_PAD_H_DP)
        card.dividerDrawable = GradientDrawable().apply {
            setColor(palette.outlineVariant)
            setSize(1, 1)
        }
        card.dividerPadding = activity.dp(CARD_SIDE_MARGIN_DP)
        card.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        for (i in 0 until card.childCount) {
            val child = card.getChildAt(i)
            if (child is ViewGroup) {
                child.minimumHeight = activity.dp(RelayTokens.ROW_MIN_HEIGHT_DP)
                val legacySwitch = findFirstSwitch(child)
                if (legacySwitch != null) {
                    upgradeLegacySwitchHolder(activity, child, legacySwitch, palette)
                } else {
                    child.setPadding(hPad, vPad, hPad, vPad)
                }
                child.background = RelayDrawables.insetRowRipple(palette)
            }
        }
    }

    private fun findFirstSwitch(group: ViewGroup): CompoundButton? {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c is CompoundButton) return c
        }
        return null
    }

    /**
     * Styles a FloatingActionButton (M3 16dp squircle, tonal/primary fill, high-contrast onPrimary
     * tint & ripple) or a generic floating circular action button.
     */
    fun styleFloatingButton(view: View, color: Int, sizeDp: Float = 56f, elevationDp: Float = 3f) {
        val palette = RelayTokens.palette(view.context)
        val fillColor = if (color == 0) palette.secondaryContainer else color
        val onColor = if (color == 0) {
            palette.onSecondaryContainer
        } else {
            RelayTokens.onColorFor(color, palette)
        }
        if (view is FloatingActionButton) {
            val cornerPx = view.context.dpF(RelayTokens.RADIUS_FAB_DP)
            view.backgroundTintList = ColorStateList.valueOf(fillColor)
            view.imageTintList = ColorStateList.valueOf(onColor)
            view.rippleColor = ColorUtils.setAlphaComponent(onColor, FAB_RIPPLE_ALPHA)
            view.shapeAppearanceModel = view.shapeAppearanceModel
                .toBuilder()
                .setAllCornerSizes(cornerPx)
                .build()
            view.compatElevation = if (palette.isDark) 0f else view.context.dpF(elevationDp)
            return
        }
        val radius = sizeDp / 2f
        view.background = if (color == 0) {
            RelayControlDrawables.tonalButton(view.context, palette, radius)
        } else {
            RelayControlDrawables.prominentButtonSurface(view.context, color, radius)
        }
        view.elevation = if (palette.isDark) 0f else view.context.dpF(elevationDp)
        RelayMotion.attachInteractivePress(view, RelayMotion.SCALE_PILL_PRESS)
        if (view is TextView) {
            view.setTextColor(onColor)
        }
    }
}

internal object RelayViewStyling {
    private const val MIN_FONT_SCALE = 0.5f

    /**
     * Upgrades legacy checkboxes and EditTexts inside custom Fossify dialog layouts
     * onto M3 controls when hosted inside `RelayDialogs.showCustomDialog`.
     */
    fun styleDialogContentTree(context: Context, root: View, palette: RelayPalette) {
        val scale = RelayTokens.fontScale(context)
        fun visit(view: View) {
            when (view) {
                is CheckBox -> {
                    val parent = view.parent as? ViewGroup ?: return
                    if (parent.findViewWithTag<RelayCheckboxView>(view.id) == null) {
                        upgradeLegacyCheckbox(context, parent, view, palette)
                    }
                }
                is EditText -> {
                    view.setTextColor(palette.label)
                    view.setHintTextColor(palette.hintColor)
                    view.background = RelayControlDrawables.textFieldContainer(
                        context = context,
                        palette = palette,
                        focused = view.hasFocus(),
                        hasError = false,
                        pillCorners = false,
                    )
                    val hPad = context.dp(RelayTokens.SPACE_LG_DP)
                    val vPad = context.dp(RelayTokens.SPACE_MD_DP)
                    view.setPadding(hPad, vPad, hPad, vPad)
                    view.minimumHeight = context.dp(RelayTokens.BUTTON_LARGE_HEIGHT_DP)
                    view.setOnFocusChangeListener { _, hasFocus ->
                        view.background = RelayControlDrawables.textFieldContainer(
                            context = context,
                            palette = palette,
                            focused = hasFocus,
                            hasError = false,
                            pillCorners = false,
                        )
                    }
                }
                is TextView -> {
                    view.setTextColor(palette.label)
                }
            }
            if (view is ViewGroup) {
                val children = (0 until view.childCount).map { view.getChildAt(it) }
                children.forEach(::visit)
            }
        }
        visit(root)
        applyFontScaleToViewTree(root, scale)
    }

    private fun upgradeLegacyCheckbox(
        context: Context,
        parent: ViewGroup,
        legacyBox: CheckBox,
        palette: RelayPalette,
    ) {
        val index = parent.indexOfChild(legacyBox)
        legacyBox.visibility = View.GONE
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = legacyBox.layoutParams
            background = RelayDrawables.insetRowRipple(palette)
            minimumHeight = context.dp(RelayTokens.MIN_TOUCH_TARGET_DP)
        }
        val m3Box = RelayCheckboxView(context).apply {
            tag = legacyBox.id
            applyPalette(palette)
            isChecked = legacyBox.isChecked
            contentDescription = legacyBox.text
            setOnCheckedChangeListener { _, checked ->
                if (legacyBox.isChecked != checked) {
                    legacyBox.isChecked = checked
                }
            }
        }
        val label = TextView(context).apply {
            text = legacyBox.text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_CALLOUT_SP)
            setTextColor(palette.label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = context.dp(RelayTokens.SPACE_SM_DP)
            }
        }
        row.setOnClickListener {
            if (legacyBox.isEnabled) m3Box.toggle()
        }
        legacyBox.setOnCheckedChangeListener { _, checked ->
            if (m3Box.isChecked != checked) m3Box.setChecked(checked, animate = true, notify = false)
        }
        row.addView(m3Box)
        row.addView(label)
        if (index >= 0) {
            parent.addView(row, index)
        } else {
            parent.addView(row)
        }
    }

    fun applyFontScaleToViewTree(root: View, scale: Float) {
        if (root is TextView) {
            val baseSp = (root.getTag(R.id.tag_base_text_size_sp) as? Float) ?: run {
                val initialSp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    TypedValue.deriveDimension(
                        TypedValue.COMPLEX_UNIT_SP,
                        root.textSize,
                        root.resources.displayMetrics,
                    )
                } else {
                    val cfgScale = root.resources.configuration.fontScale.coerceAtLeast(MIN_FONT_SCALE)
                    val pxPerSp = (root.resources.displayMetrics.density * cfgScale).coerceAtLeast(1f)
                    root.textSize / pxPerSp
                }
                root.setTag(R.id.tag_base_text_size_sp, initialSp)
                initialSp
            }
            root.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * scale)
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                applyFontScaleToViewTree(root.getChildAt(i), scale)
            }
        }
    }
}
