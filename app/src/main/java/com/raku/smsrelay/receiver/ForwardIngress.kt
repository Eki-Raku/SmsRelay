package com.raku.smsrelay.receiver

import com.raku.smsrelay.data.DedupeKey
import com.raku.smsrelay.data.ForwardMessageDao
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.data.SettingsRepository
import com.raku.smsrelay.data.SmtpSettings
import com.raku.smsrelay.sms.SensitiveSms
import com.raku.smsrelay.worker.ForwardScheduler
import java.util.UUID
import kotlinx.coroutines.CancellationException

enum class IngressDecision {
    DISABLED,
    DUPLICATE,
    FILTERED,
    SCHEDULE,
}

object ForwardIngressPolicy {
    fun decide(enabled: Boolean, inserted: Boolean, filtered: Boolean = false): IngressDecision = when {
        !enabled -> IngressDecision.DISABLED
        !inserted -> IngressDecision.DUPLICATE
        filtered -> IngressDecision.FILTERED
        else -> IngressDecision.SCHEDULE
    }
}

class ForwardIngress internal constructor(
    private val settings: () -> SmtpSettings,
    private val dao: ForwardMessageDao,
    private val enqueue: suspend (String) -> Unit,
) {
    constructor(settingsRepository: SettingsRepository, dao: ForwardMessageDao, scheduler: ForwardScheduler) :
        this({ settingsRepository.settings.value }, dao, { scheduler.enqueue(it) })

    suspend fun accept(parsed: ParsedSms): IngressDecision {
        val current = settings()
        if (!current.enabled) return IngressDecision.DISABLED

        val filtered = SensitiveSms.isSensitive(parsed.body)
        val message = ForwardMessageEntity(
            id = UUID.randomUUID().toString(),
            dedupeKey = dedupeKey(parsed),
            sender = if (filtered) "" else parsed.sender,
            body = if (filtered) "" else parsed.body,
            receivedAtEpochMs = parsed.receivedAtEpochMs,
            subscriptionId = parsed.subscriptionId.takeUnless { filtered },
            simLabel = parsed.simLabel.takeUnless { filtered },
            status = if (filtered) ForwardStatus.FILTERED else ForwardStatus.PENDING,
            lastError = "SENSITIVE".takeIf { filtered },
            configVersion = current.version,
        )
        dao.clearLocalInsertFailure("provider-${message.dedupeKey}")
        val inserted = dao.insert(message) != -1L
        val latest = settings()
        if (latest.version != current.version) {
            dao.invalidateOlder(latest.version)
            return IngressDecision.DISABLED
        }
        val decision = ForwardIngressPolicy.decide(enabled = true, inserted = inserted, filtered = filtered)
        if (decision == IngressDecision.SCHEDULE) {
            try {
                enqueue(message.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                android.util.Log.w("SmsRelay", "Forward scheduling deferred")
            }
        }
        return decision
    }

    suspend fun recordLocalInsertFailure(parsed: ParsedSms) {
        dao.insert(
            ForwardMessageEntity(
                id = UUID.randomUUID().toString(),
                dedupeKey = "provider-${dedupeKey(parsed)}",
                sender = "",
                body = "",
                receivedAtEpochMs = parsed.receivedAtEpochMs,
                subscriptionId = null,
                simLabel = null,
                status = ForwardStatus.LOCAL_INSERT_FAILED,
                lastError = "LOCAL_INSERT_FAILED",
            ),
        )
    }

    private fun dedupeKey(parsed: ParsedSms): String =
        DedupeKey.create(parsed.sender, parsed.pduTimestamp, parsed.body, parsed.subscriptionId, parsed.pduIdentity)
}
