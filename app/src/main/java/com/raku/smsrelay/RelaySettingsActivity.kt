package com.raku.smsrelay

import android.os.Bundle
import android.text.InputType
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import kotlinx.coroutines.launch

class RelaySettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = RelayRuntime.get(this)
        val repository = runtime.settingsRepository
        val state = repository.settings.value
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (16 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
        }
        val scroll = ScrollView(this).apply { addView(panel) }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)
        fun label(value: String) = TextView(this).also { it.text = value; panel.addView(it) }
        fun field(name: String, value: String, password: Boolean = false) = EditText(this).apply {
            hint = name
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setText(value)
            panel.addView(this)
        }
        fun button(name: String, action: () -> Unit) = Button(this).apply {
            text = name
            setOnClickListener { action() }
            panel.addView(this)
        }
        fun notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        label("短信转发").textSize = 24f
        val enabled = CheckBox(this).apply { text = "启用邮件转发"; isChecked = state.enabled; panel.addView(this) }
        val sender = field("发件 QQ 邮箱", state.senderEmail)
        val recipient = field("收件邮箱", state.recipientEmail)
        val secret = field(if (state.hasAuthorizationCode) "已保存授权码，留空沿用" else "QQ 邮箱 SMTP 授权码", "", true)
        button("保存设置") {
            if (enabled.isChecked && (SmtpConfig.normalizeQqEmail(sender.text.toString()) == null ||
                    SmtpConfig.normalizeRecipientEmail(recipient.text.toString()) == null ||
                    (!repository.settings.value.hasAuthorizationCode && secret.text.isBlank()))) {
                notice("请填写有效的邮箱和 SMTP 授权码")
            } else {
                repository.save(enabled.isChecked, sender.text.toString(), recipient.text.toString(), secret.text.toString())
                secret.text.clear()
                notice("已保存")
            }
        }
        button("发送测试邮件") {
            if (SmtpSettingsPolicy.hasUnsavedTestSettings(
                    repository.settings.value,
                    enabled.isChecked,
                    sender.text.toString(),
                    recipient.text.toString(),
                    secret.text.toString(),
                )
            ) {
                notice("请先保存设置，再发送测试邮件")
            } else {
                lifecycleScope.launch {
                    notice(if (runtime.queueTest()) "已加入队列" else "请检查转发配置")
                }
            }
        }
        button("清除授权码并停用转发") { repository.clearAuthorizationCode(); recreate() }
        panel.addView(CheckBox(this).apply {
            text = "后台常驻通知"
            isChecked = state.backgroundResidentEnabled
            setOnCheckedChangeListener { _, value -> runtime.setBackgroundResident(this@RelaySettingsActivity, value) }
        })
        panel.addView(CheckBox(this).apply {
            text = "开机恢复常驻服务"
            isChecked = state.autoStartEnabled
            setOnCheckedChangeListener { _, value -> repository.setAutoStart(value) }
        })
        label("最近转发记录")
        val history = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; panel.addView(this) }
        lifecycleScope.launch {
            runtime.database.forwardMessageDao().observeRecent(25).collect { rows ->
                history.removeAllViews()
                for (row in rows) {
                    history.addView(TextView(this@RelaySettingsActivity).apply { text = listOfNotNull(
                        row.sender,
                        if (row.status == ForwardStatus.FILTERED) null else row.status,
                        row.lastError,
                    ).joinToString(" · ") })
                    if (row.status == ForwardStatus.FAILED) history.addView(Button(this@RelaySettingsActivity).apply {
                        text = "重新投递"
                        setOnClickListener { lifecycleScope.launch { runtime.retry(row.id) } }
                    })
                }
            }
        }
    }
}
