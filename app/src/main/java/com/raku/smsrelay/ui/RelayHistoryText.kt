package com.raku.smsrelay.ui

import android.content.Context
import android.content.ContextWrapper
import android.text.format.DateFormat
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.mail.SMTP_ERROR_CODES
import java.util.Date
import org.fossify.messages.R

internal class RelayHistoryText(
    context: Context,
    private val palette: RelayPalette,
) : ContextWrapper(context) {
    fun formatTime(epochMs: Long): String {
        val date = Date(epochMs)
        val day = DateFormat.getDateFormat(this).format(date)
        val time = DateFormat.getTimeFormat(this).format(date)
        return "$day $time"
    }

    fun statusLabel(status: String): Int = when (status) {
        ForwardStatus.PENDING -> R.string.relay_ux_status_queued
        ForwardStatus.SENDING -> R.string.relay_ux_status_sending
        ForwardStatus.SENT -> R.string.relay_ux_status_sent
        ForwardStatus.RETRY -> R.string.relay_ux_status_retry
        ForwardStatus.FAILED -> R.string.relay_ux_status_failed
        ForwardStatus.FILTERED -> R.string.relay_filtered
        ForwardStatus.PAUSED -> R.string.relay_paused
        ForwardStatus.INVALIDATED -> R.string.relay_status_invalidated
        ForwardStatus.EXPIRED -> R.string.relay_status_expired
        ForwardStatus.LOCAL_INSERT_FAILED -> R.string.relay_status_local_failure
        ForwardStatus.UNKNOWN -> R.string.relay_status_delivery_unknown
        else -> R.string.relay_ux_status_unknown
    }

    fun describeError(error: String): String {
        val fields = error.split(':', limit = ERROR_FIELD_COUNT)
        val message = getString(when (fields[0]) {
            "SMTP_UNKNOWN" -> R.string.relay_error_unknown
            "SMTP_AUTH" -> R.string.relay_error_auth
            "SMTP_REJECTED" -> R.string.relay_error_rejected
            "SMTP_TEMPORARY" -> R.string.relay_error_temporary
            "SMTP_NETWORK" -> R.string.relay_error_network
            "LOCAL_INSERT_FAILED" -> R.string.relay_error_local_insert
            "INVALID_SENDER" -> R.string.relay_ux_invalid_sender
            "INVALID_RECIPIENT" -> R.string.relay_ux_invalid_recipient
            "MISSING_CREDENTIAL" -> R.string.relay_ux_missing_code
            else -> R.string.relay_error_generic
        })
        return if (fields.size == ERROR_FIELD_COUNT && fields[1].toIntOrNull() in SMTP_ERROR_CODES) {
            getString(R.string.relay_error_diagnostic, message, fields[1], fields[2])
        } else message
    }

    fun statusColor(status: String): Int = when (status) {
        ForwardStatus.PENDING, ForwardStatus.SENDING -> palette.primary
        ForwardStatus.SENT -> palette.success
        ForwardStatus.RETRY, ForwardStatus.PAUSED -> palette.warning
        ForwardStatus.FAILED -> palette.errorColor
        else -> palette.neutral
    }

    private companion object {
        const val ERROR_FIELD_COUNT = 3
    }
}
