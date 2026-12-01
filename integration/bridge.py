#!/usr/bin/env python3
"""Attach SmsRelay's outbox to the Fossify Messages 1.10.3 checkout."""
from pathlib import Path
import shutil
import sys

legacy, fossify = (Path(value).resolve() for value in sys.argv[1:])
old = legacy / "app/src/main/java/com/raku/smsrelay"
new = fossify / "app/src/main/java/com/raku/smsrelay"
upstream = fossify / "app/src/main/kotlin/org/fossify/messages"


def replace_once(path, before, after):
    text = path.read_text(encoding="utf-8")
    if text.count(before) != 1:
        raise SystemExit(f"Unexpected source context in {path}: {before!r}")
    path.write_text(text.replace(before, after), encoding="utf-8")


files = [
    *[p.relative_to(old) for directory in ("data", "mail", "worker") for p in (old / directory).glob("*.kt")],
    "security/SecureCredentialStore.kt",
    "sms/SmsPresentation.kt",
    "receiver/ForwardIngress.kt",
    "receiver/SmsParser.kt",
    "receiver/SmsReceiver.kt",
    "receiver/BootReceiver.kt",
    "role/SmsRoleManager.kt",
    "service/RelayForegroundService.kt",
]
for name in files:
    destination = new / name
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(old / name, destination)

for name in ["worker/FailureNotifier.kt", "service/RelayForegroundService.kt"]:
    target = new / name
    replace_once(target, "import com.raku.smsrelay.MainActivity", "import org.fossify.messages.activities.MainActivity")
    replace_once(target, "import com.raku.smsrelay.R", "import org.fossify.messages.R")
replace_once(new / "worker/ForwardScheduler.kt", "import com.raku.smsrelay.BuildConfig", "import org.fossify.messages.BuildConfig")
if "import com.raku.smsrelay.BuildConfig" in (new / "mail/SmtpMailClient.kt").read_text():
    replace_once(new / "mail/SmtpMailClient.kt", "import com.raku.smsrelay.BuildConfig", "import org.fossify.messages.BuildConfig")

worker = new / "worker/ForwardSmsWorker.kt"
replace_once(worker, "import com.raku.smsrelay.SmsRelayApplication", "import com.raku.smsrelay.RelayRuntime")
replace_once(
    worker,
    "        val application = applicationContext as? SmsRelayApplication ?: return Result.failure()\n"
    "        val container = application.container",
    "        val container = RelayRuntime.get(applicationContext)",
)
replace_once(
    worker,
    "        val application = applicationContext as SmsRelayApplication\n"
    "        val dao = application.container.database.forwardMessageDao()",
    "        val container = RelayRuntime.get(applicationContext)\n"
    "        val dao = container.database.forwardMessageDao()",
)
replace_once(worker, "application.container.failureNotifier", "container.failureNotifier")

compat = new / "receiver/SmsReceiver.kt"
replace_once(compat, "import com.raku.smsrelay.SmsRelayApplication", "import com.raku.smsrelay.RelayRuntime")
replace_once(
    compat,
    "                val application = context.applicationContext as? SmsRelayApplication ?: return@launch\n"
    "                if (application.container.smsRoleManager.isHeld()) return@launch\n"
    "                val parsed = SmsParser.parse(intent) ?: return@launch\n"
    "                application.container.forwardIngress.accept(parsed)",
    "                val relay = RelayRuntime.get(context)\n"
    "                if (relay.smsRoleManager.isHeld()) return@launch\n"
    "                val parsed = SmsParser.parse(intent) ?: return@launch\n"
    "                relay.forwardIngress.accept(parsed)",
)

boot = new / "receiver/BootReceiver.kt"
text = boot.read_text(encoding="utf-8")
prefix = text[:text.index("import com.raku.smsrelay.SmsRelayApplication")]
boot.write_text(prefix + '''import com.raku.smsrelay.RelayRuntime
import com.raku.smsrelay.service.RelayForegroundService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val settings = RelayRuntime.get(context).settingsRepository.settings.value
        if (settings.autoStartEnabled && settings.backgroundResidentEnabled) {
            runCatching { RelayForegroundService.start(context) }
        }
    }
}
''', encoding="utf-8")

(new / "RelayRuntime.kt").write_text('''package com.raku.smsrelay

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import com.raku.smsrelay.data.AppDatabase
import com.raku.smsrelay.data.DedupeKey
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.SettingsRepository
import com.raku.smsrelay.mail.SmtpMailClient
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import com.raku.smsrelay.receiver.ForwardIngress
import com.raku.smsrelay.receiver.SmsParser
import com.raku.smsrelay.role.SmsRoleManager
import com.raku.smsrelay.service.RelayForegroundService
import com.raku.smsrelay.worker.FailureNotifier
import com.raku.smsrelay.worker.ForwardScheduler
import java.util.UUID
import kotlinx.coroutines.runBlocking

class RelayRuntime private constructor(context: Context) {
    val database = AppDatabase.create(context)
    val settingsRepository = SettingsRepository(context)
    val scheduler = ForwardScheduler(context)
    val smsRoleManager = SmsRoleManager(context)
    val smtpMailClient = SmtpMailClient()
    val failureNotifier = FailureNotifier(context)
    internal val forwardIngress = ForwardIngress(settingsRepository, database.forwardMessageDao(), scheduler)

    suspend fun retry(messageId: String) {
        database.forwardMessageDao().resetForRetry(messageId)
        scheduler.enqueue(messageId, replace = true)
    }

    suspend fun queueTest(): Boolean {
        if (SmtpSettingsPolicy.configurationError(settingsRepository.current()) != null) return false
        val now = System.currentTimeMillis()
        val message = ForwardMessageEntity(
            id = UUID.randomUUID().toString(),
            dedupeKey = DedupeKey.create("短信信使", now, "这是一条链路测试消息。", null),
            sender = "短信信使",
            body = "这是一条链路测试消息。如果你在 QQ 邮箱里看到它，说明 Android 到 QQ SMTP 的链路工作正常。",
            receivedAtEpochMs = now,
            subscriptionId = null,
            simLabel = "测试",
            isTest = true,
        )
        if (database.forwardMessageDao().insert(message) == -1L) return false
        scheduler.enqueue(message.id, replace = true)
        return true
    }

    fun setBackgroundResident(context: Context, enabled: Boolean) {
        settingsRepository.setBackgroundResident(enabled)
        if (enabled) RelayForegroundService.start(context) else RelayForegroundService.stop(context)
    }

    companion object {
        @Volatile
        private var instance: RelayRuntime? = null

        fun get(context: Context): RelayRuntime = instance ?: synchronized(this) {
            instance ?: RelayRuntime(context.applicationContext).also { instance = it }
        }

        fun onAppStart(context: Context) {
            if (get(context).settingsRepository.settings.value.backgroundResidentEnabled) {
                runCatching { RelayForegroundService.start(context) }
            }
        }

        // Invoked while Fossify still owns the asynchronous SMS_DELIVER broadcast.
        fun acceptDeliveredSms(context: Context, intent: Intent, parts: Array<SmsMessage>) {
            if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
            try {
                val relay = get(context)
                if (!relay.settingsRepository.settings.value.enabled) return
                val parsed = SmsParser.parse(intent, parts) ?: return
                runBlocking { relay.forwardIngress.accept(parsed) }
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Could not enqueue incoming SMS")
            }
        }
    }
}
''', encoding="utf-8")

parser = new / "receiver/SmsParser.kt"
replace_once(parser, "import android.telephony.SubscriptionManager", "import android.telephony.SmsMessage\nimport android.telephony.SubscriptionManager")
replace_once(
    parser,
    "    fun parse(intent: Intent): ParsedSms? {",
    "    fun parse(intent: Intent, decodedParts: Array<SmsMessage>? = null): ParsedSms? {",
)
replace_once(
    parser,
    "        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)",
    "        val parts = decodedParts ?: Telephony.Sms.Intents.getMessagesFromIntent(intent)",
)

receiver = upstream / "receivers/SmsReceiver.kt"
replace_once(receiver, "import android.provider.Telephony", "import android.provider.Telephony\nimport com.raku.smsrelay.RelayRuntime")
replace_once(
    receiver,
    "                    status = status\n                )\n            } finally",
    "                    status = status\n                ) {\n"
    "                    RelayRuntime.acceptDeliveredSms(appContext, intent, parts)\n"
    "                }\n"
    "            } finally",
)
replace_once(receiver, "        status: Int\n    )", "        status: Int,\n        onLocalInsert: () -> Unit\n    )")
replace_once(
    receiver,
    "        context.getConversations(threadId).firstOrNull()",
    "        if (newMessageId > 0L) onLocalInsert()\n\n        context.getConversations(threadId).firstOrNull()",
)

app = upstream / "App.kt"
replace_once(app, "import android.provider.ContactsContract", "import android.provider.ContactsContract\nimport com.raku.smsrelay.RelayRuntime")
replace_once(app, "        super.onCreate()", "        super.onCreate()\n        RelayRuntime.onAppStart(this)")

icon = fossify / "app/src/main/res/drawable/ic_stat_sms.xml"
shutil.copyfile(legacy / "app/src/main/res/drawable/ic_stat_sms.xml", icon)
rules = fossify / "app/proguard-rules.pro"
with rules.open("a", encoding="utf-8") as output:
    output.write("\n")
    output.write((legacy / "app/proguard-rules.pro").read_text(encoding="utf-8"))
    output.write("\n# Keep persisted WorkManager class names compatible across upgrades.\n")
    output.write("-keep class com.raku.smsrelay.worker.ForwardSmsWorker { *; }\n")

manifest = fossify / "app/src/main/AndroidManifest.xml"
replace_once(
    manifest,
    '    <uses-permission android:name="android.permission.READ_SMS" />',
    '''    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.READ_SMS" />''',
)
replace_once(manifest, 'android:allowBackup="true"', 'android:allowBackup="false"')
replace_once(
    manifest,
    '        <receiver android:name=".receivers.SmsStatusSentReceiver" />',
    '''        <receiver
            android:name="com.raku.smsrelay.receiver.SmsReceiver"
            android:exported="true"
            android:permission="android.permission.BROADCAST_SMS">
            <intent-filter>
                <action android:name="android.provider.Telephony.SMS_RECEIVED" />
            </intent-filter>
        </receiver>

        <receiver
            android:name="com.raku.smsrelay.receiver.BootReceiver"
            android:exported="false">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
            </intent-filter>
        </receiver>

        <service
            android:name="com.raku.smsrelay.service.RelayForegroundService"
            android:exported="false"
            android:foregroundServiceType="specialUse">
            <property
                android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="短信信使：短信接收和邮件转发后台常驻" />
        </service>

        <receiver android:name=".receivers.SmsStatusSentReceiver" />''',
)
