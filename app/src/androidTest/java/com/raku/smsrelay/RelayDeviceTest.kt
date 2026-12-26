package com.raku.smsrelay

import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.provider.Telephony.Sms
import android.widget.Checkable
import androidx.test.platform.app.InstrumentationRegistry
import com.raku.smsrelay.ui.RelayCheckboxView
import com.raku.smsrelay.ui.RelaySwitchView
import java.util.Locale
import org.fossify.messages.R
import org.fossify.messages.receivers.SmsReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class RelayDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun languageFallbackAndQuantityFormatting() {
        fun resourcesFor(tag: String) = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) },
        ).resources

        assertEquals("短信转发", resourcesFor("zh-CN").getString(R.string.relay_ux_title))
        for (tag in listOf("en-US", "de-DE", "fr-FR", "ja-JP", "zh-TW")) {
            assertEquals(tag, "SMS forwarding", resourcesFor(tag).getString(R.string.relay_ux_title))
        }
        val resources = resourcesFor("en-US")
        val key = R.plurals.export_messages_with_omissions
        assertTrue(resources.getQuantityString(key, 1, 1).contains("1 cached message could"))
        assertTrue(resources.getQuantityString(key, 2, 2).contains("2 cached messages could"))
    }

    @Test
    fun checkableControlsNotifyOnlyOnUserChanges() {
        instrumentation.runOnMainSync {
            for (view in listOf(RelaySwitchView(context), RelayCheckboxView(context))) {
                val states = mutableListOf<Boolean>()
                view.setOnCheckedChangeListener { _, checked -> states.add(checked) }
                val control: Checkable = view
                control.isChecked = true
                view.setChecked(true, animate = false)
                assertTrue(states.isEmpty())
                assertTrue(view.performClick())
                assertFalse(control.isChecked)
                assertEquals(listOf(false), states)
                view.isEnabled = false
                assertFalse(view.performClick())
                assertEquals(listOf(false), states)
                assertFalse(control.isChecked)
            }
        }
    }

    // Explicit opt-in. This fixture writes one synthetic row to a disposable emulator's SMS provider.
    @Test
    fun deliveryHandlerStoresDecodedSmsOnlyForDeliveryAction() {
        assumeTrue(Build.HARDWARE == "ranchu")
        assumeTrue(InstrumentationRegistry.getArguments().getString("testInbox") == "true")
        assertTrue(RelayRuntime.get(context).smsRoleManager.isHeld())
        assertFalse(RelayRuntime.get(context).settingsRepository.settings.value.enabled)
        val body = "RelaySmoke446"
        val before = countMessages(body)
        val deliver = syntheticSms(body)
        val receiver = SmsReceiver()
        receiver.processDelivery(context, Intent(deliver).setAction(Sms.Intents.SMS_RECEIVED_ACTION))
        receiver.processDelivery(context, Intent(Sms.Intents.SMS_DELIVER_ACTION))
        assertEquals(before, countMessages(body))
        receiver.processDelivery(context, deliver)
        assertEquals(before + 1, countMessages(body))
    }

    private fun countMessages(body: String) = checkNotNull(context.contentResolver.query(
        Sms.Inbox.CONTENT_URI, arrayOf(Sms._ID), "body = ?", arrayOf(body), null,
    )).use { it.count }

    private fun syntheticSms(body: String): Intent {
        // SMS-DELIVER, synthetic originator +1234567890, UCS-2, a fixed service-centre timestamp.
        val header = "00040A912143658709000862216221438000".hexToByteArray()
        val encoded = body.toByteArray(Charsets.UTF_16BE)
        val pdu = header + encoded.size.toByte() + encoded
        return Intent(Sms.Intents.SMS_DELIVER_ACTION)
            .putExtra("format", "3gpp")
            .putExtra("pdus", arrayOf(pdu))
    }
}
