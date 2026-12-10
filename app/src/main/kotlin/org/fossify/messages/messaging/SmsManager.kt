package org.fossify.messages.messaging

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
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

fun Context.requireActiveSmsSubscription(subId: Int) {
    if (subId < 0) return
    if (activeSmsSubscriptions()?.any { it.subscriptionId == subId } != true) {
        throw IllegalStateException(getString(R.string.relay_choose_sim))
    }
}

@Suppress("DEPRECATION")
fun getSmsManager(subId: Int): SmsManager =
    if (subId >= 0) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
