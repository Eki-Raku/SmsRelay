package org.fossify.messages.messaging

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import org.fossify.messages.extensions.config
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_READ_PHONE_STATE
import org.fossify.messages.R
import org.fossify.messages.extensions.subscriptionManagerCompat

@SuppressLint("MissingPermission")
fun Context.activeSmsSubscriptions(): List<SubscriptionInfo>? {
    if (!hasPermission(PERMISSION_READ_PHONE_STATE)) return null
    return try {
        subscriptionManagerCompat().activeSubscriptionInfoList.orEmpty()
    } catch (_: SecurityException) {
        null
    }
}

internal fun usableSmsSubscription(
    active: List<Int>?,
    requested: Int?,
    defaultId: Int? = null,
    allowSingleReplacement: Boolean = false,
): Int? {
    if (active.isNullOrEmpty()) return null
    if (requested != null) {
        return requested.takeIf { it in active } ?: active.singleOrNull().takeIf { allowSingleReplacement }
    }
    return active.singleOrNull() ?: defaultId?.takeIf { it in active }
}

internal fun Context.activeSmsSubscriptionIds(): List<Int>? = activeSmsSubscriptions()?.map { it.subscriptionId }

internal fun Context.savedSmsSubscription(addresses: Collection<String>): Set<Int> =
    addresses.map { config.getUseSIMIdAtNumber(it) }.filter { it >= 0 }.toSet()

fun Context.requireActiveSmsSubscription(subId: Int) {
    if (usableSmsSubscription(activeSmsSubscriptionIds(), subId) == null) {
        throw IllegalStateException(getString(R.string.relay_choose_sim))
    }
}

@Suppress("DEPRECATION")
fun getSmsManager(subId: Int): SmsManager =
    if (subId >= 0) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
