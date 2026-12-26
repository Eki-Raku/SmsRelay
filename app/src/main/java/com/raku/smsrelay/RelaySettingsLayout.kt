package com.raku.smsrelay

import android.app.Dialog
import android.content.ContextWrapper
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
import com.raku.smsrelay.ui.RelayDialogs
import com.raku.smsrelay.ui.RelayDrawables
import com.raku.smsrelay.ui.RelayPalette
import com.raku.smsrelay.ui.RelayTokens
import com.raku.smsrelay.ui.RelayTopBarHolder
import com.raku.smsrelay.ui.RelayUi
import com.raku.smsrelay.ui.dp
import org.fossify.messages.R

internal class RelaySettingsLayout(
    private val activity: ComponentActivity,
    private val palette: RelayPalette,
) : ContextWrapper(activity) {
    lateinit var draftPill: TextView
        private set
    lateinit var content: LinearLayout
        private set

    fun attach(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.groupSurface)
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
        }
        content = buildContentColumn()
        val topBar = buildTopBar()

        scroll.addView(content)
        root.addView(topBar.barView)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        activity.setContentView(root)

        applyWindowInsets(scroll, topBar.barView, content)
        return root
    }

    fun setupEdgeToEdgeWindow() {
        val window = activity.window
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
            onBackClick = { activity.onBackPressedDispatcher.onBackPressed() },
            trailingView = draftPill,
        )
        holder.inlineTitle.apply {
            ViewCompat.setAccessibilityHeading(this, true)
        }
        return holder
    }

    fun buildAdvancedSection(panel: LinearLayout, openAdvancedActions: () -> Unit) {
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
            background = RelayDrawables.insetRowRipple(palette)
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
            setText(R.string.relay_chevron)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, RelayTokens.TEXT_TITLE_3_SP)
            setTextColor(palette.hintColor)
        })
        card.addView(row)
        panel.addView(card)
    }

    fun registerBackGuard(
        needsConfirmation: () -> Boolean, saveAndClose: () -> Unit, onDialog: (Dialog) -> Unit,
    ) {
        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!needsConfirmation()) {
                    activity.finish()
                    return
                }
                val dialog = RelayDialogs.showAlert(
                    context = activity,
                    palette = palette,
                    title = getString(R.string.relay_ux_unsaved),
                    message = getString(R.string.relay_ux_exit_message),
                    actions = listOf(
                        getString(R.string.relay_ux_keep_editing) to {},
                        getString(R.string.relay_ux_discard) to { activity.finish() },
                        getString(R.string.relay_ux_save) to {
                            saveAndClose()
                        },
                    ),
                )
                onDialog(dialog)
            }
        })
    }

    private companion object {
        const val WIDE_COMPACT_DP = 400
    }
}
