package com.raku.smsrelay.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.raku.smsrelay.RelayRuntime
import org.fossify.messages.R
import org.fossify.messages.databinding.ActivitySettingsBinding

/**
 * Applies iOS 26 Liquid Glass tokens, Inset Grouped surfaces, and tactile spring
 * interactions onto Fossify ViewBinding screens without altering backend behavior.
 */
object LiquidGlassFossifyTheme {
    private const val SECTION_TOP_DP = 20f
    private const val SECTION_BOTTOM_DP = 8f
    private const val CARD_GAP_DP = 12f
    private const val CARD_SIDE_MARGIN_DP = 16f
    private const val HEADER_PAD_H_DP = 20f

    fun applyEdgeToEdgeBars(activity: Activity, palette: LiquidGlassPalette) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }
    }

    fun styleSettingsScreen(activity: Activity, binding: ActivitySettingsBinding) {
        val palette = LiquidGlassTokens.palette(activity)
        applyEdgeToEdgeBars(activity, palette)

        binding.settingsCoordinator.setBackgroundColor(palette.systemGroupedBackground)
        binding.settingsNestedScrollview.setBackgroundColor(palette.systemGroupedBackground)
        binding.settingsHolder.setBackgroundColor(palette.systemGroupedBackground)

        val hPad = activity.dp(CARD_SIDE_MARGIN_DP)
        binding.settingsHolder.setPadding(
            hPad,
            activity.dp(LiquidGlassTokens.SPACE_MD_DP),
            hPad,
            activity.dp(LiquidGlassTokens.SPACE_2XL_DP),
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
            label.setTextColor(palette.secondaryLabel)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_FOOTNOTE_SP)
            label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            label.setPadding(
                activity.dp(LiquidGlassTokens.SPACE_XS_DP),
                activity.dp(SECTION_TOP_DP),
                activity.dp(LiquidGlassTokens.SPACE_XS_DP),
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
            card.background = LiquidGlassDrawables.insetGroupCard(activity, palette)
            card.clipToOutline = true
            styleCardRows(activity, card, palette)
        }

        val scale = LiquidGlassTokens.fontScale(activity)
        applyFontScaleToViewTree(binding.settingsHolder, scale)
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
                    val cfgScale = root.resources.configuration.fontScale.coerceAtLeast(0.5f)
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

    fun updateRelayHeroStatus(activity: Activity, binding: ActivitySettingsBinding) {
        val palette = LiquidGlassTokens.palette(activity)
        val enabled = runCatching {
            RelayRuntime.get(activity).settingsRepository.settings.value.enabled
        }.getOrDefault(false)
        val statusText = activity.getString(
            if (enabled) R.string.relay_status_enabled else R.string.relay_status_disabled,
        )
        val accent = if (enabled) palette.systemGreen else palette.systemGray
        LiquidGlassUi.styleStatusPill(binding.relaySettingsStatusPill, statusText, accent)
    }

    private fun styleRelayHeroCard(
        activity: Activity,
        binding: ActivitySettingsBinding,
        palette: LiquidGlassPalette,
    ) {
        binding.relaySettings.apply {
            background = LiquidGlassDrawables.insetGroupCard(activity, palette)
            clipToOutline = true
            foreground = LiquidGlassDrawables.insetRowRipple(activity, palette)
            LiquidGlassMotion.attachInteractivePress(this, LiquidGlassMotion.SCALE_PILL_PRESS)
        }
        binding.relaySettingsIconBadge.background = LiquidGlassDrawables.statusPill(activity, palette.systemIndigo)
        binding.relaySettingsTitle.setTextColor(palette.label)
        binding.relaySettingsTitle.setTag(R.id.tag_base_text_size_sp, LiquidGlassTokens.TEXT_HEADLINE_SP)
        binding.relaySettingsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_HEADLINE_SP)
        binding.relaySettingsSubtitle.setTextColor(palette.secondaryLabel)
        binding.relaySettingsSubtitle.setTag(R.id.tag_base_text_size_sp, LiquidGlassTokens.TEXT_CAPTION_1_SP)
        binding.relaySettingsSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, LiquidGlassTokens.TEXT_CAPTION_1_SP)
        binding.relaySettingsChevron.setTextColor(palette.tertiaryLabel)
        updateRelayHeroStatus(activity, binding)
    }

    private fun styleCardRows(activity: Activity, card: LinearLayout, palette: LiquidGlassPalette) {
        val vPad = activity.dp(LiquidGlassTokens.SPACE_MD_DP)
        val hPad = activity.dp(HEADER_PAD_H_DP)
        for (i in 0 until card.childCount) {
            val child = card.getChildAt(i)
            val lpHeight = child.layoutParams?.height ?: 0
            if (child !is ViewGroup && lpHeight in 0..activity.dp(2f)) {
                child.setBackgroundColor(palette.separator)
                continue
            }
            if (child is ViewGroup) {
                child.minimumHeight = activity.dp(LiquidGlassTokens.ROW_MIN_HEIGHT_DP)
                child.setPadding(hPad, vPad, hPad, vPad)
                child.background = LiquidGlassDrawables.insetRowRipple(activity, palette)
            }
        }
    }

    fun styleFloatingPillButton(view: View, color: Int, sizeDp: Float = 56f, elevationDp: Float = 0f) {
        val palette = LiquidGlassTokens.palette(view.context)
        val radius = sizeDp / 2f
        view.background = if (color == 0) {
            LiquidGlassDrawables.secondaryGlassButton(view.context, palette, radius)
        } else {
            LiquidGlassDrawables.flatCapsule(view.context, color, radius)
        }
        view.elevation = view.context.dpF(elevationDp)
        LiquidGlassMotion.attachInteractivePress(view, LiquidGlassMotion.SCALE_PILL_PRESS)
        if (view is TextView && color != 0) {
            view.setTextColor(Color.WHITE)
        }
    }
}
