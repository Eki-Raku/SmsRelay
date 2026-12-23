package org.fossify.messages.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Telephony.Mms
import android.telephony.PhoneNumberUtils
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.google.android.mms.pdu_alt.PduHeaders
import org.fossify.messages.models.MmsAddress
import java.util.Locale

private val mmsAddressTypeSuffix = Regex("/TYPE=[A-Z0-9]+$", RegexOption.IGNORE_CASE)

internal fun Context.resolveMmsPeers(
    messageBox: Int,
    addresses: List<MmsAddress>,
    subscriptionId: Int,
): Set<String>? {
    val lineId = mmsLineId(subscriptionId)
    val lineNumber = lineId?.let(::mmsLineNumber)
    return resolveMmsPeers(messageBox, addresses, lineNumber, mmsAddressMatcher(lineId))
}

internal fun resolveMmsPeers(
    messageBox: Int,
    addresses: List<MmsAddress>,
    lineNumber: String?,
    sameAddress: (String, String) -> Boolean = { first, second -> first.equals(second, ignoreCase = true) },
): Set<String>? {
    val senders = addresses.mmsAddressesOfType(PduHeaders.FROM).distinctAddresses(sameAddress)
    val recipients = addresses.mmsAddressesOfType(PduHeaders.TO, PduHeaders.CC, PduHeaders.BCC)
        .distinctAddresses(sameAddress)
    val line = lineNumber?.usableMmsAddress()
    if (messageBox != Mms.MESSAGE_BOX_INBOX) {
        val own = senders.singleOrNull() ?: line
        return recipients.filterNot { own != null && sameAddress(it, own) }.toSet().takeIf { it.isNotEmpty() }
    }

    val sender = senders.singleOrNull() ?: return null
    val otherRecipients = recipients.filterNot { sameAddress(it, sender) }
    if (otherRecipients.isEmpty()) return setOf(sender)
    // A recipient in an incoming PDU could be our line. Without identifying it, we
    // cannot tell which recipient set Android should use for the conversation.
    if (line == null || otherRecipients.none { sameAddress(it, line) }) return null
    return (listOf(sender) + otherRecipients.filterNot { sameAddress(it, line) }).toSet()
}

internal fun List<MmsAddress>.mmsAddressesOfType(vararg types: Int): List<String> =
    filter { it.type in types }.mapNotNull { it.address.usableMmsAddress() }

internal fun String.usableMmsAddress(): String? =
    trim().replace(mmsAddressTypeSuffix, "").takeIf {
        it.isNotBlank() && !it.equals("insert-address-token", ignoreCase = true)
    }

internal fun Iterable<String>.distinctAddresses(sameAddress: (String, String) -> Boolean): List<String> {
    val result = mutableListOf<String>()
    for (address in this) {
        if (result.none { sameAddress(it, address) }) result.add(address)
    }
    return result
}

internal fun Context.mmsAddressMatcher(subscriptionId: Int?): (String, String) -> Boolean {
    val country = subscriptionId?.takeIf { it >= 0 && it != Int.MAX_VALUE }?.let { lineId ->
        runCatching {
            getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(lineId)?.simCountryIso
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
    }
    return { first, second -> sameMmsAddress(first, second, country) }
}

private fun sameMmsAddress(first: String, second: String, country: String?): Boolean {
    if (first.equals(second, ignoreCase = true)) return true
    // Phone number normalization must never merge email addresses or alphanumeric IDs.
    if (!first.isMmsPhoneNumber() || !second.isMmsPhoneNumber()) return false
    val normalizedFirst = PhoneNumberUtils.normalizeNumber(first)
    if (!normalizedFirst.isNullOrEmpty() && normalizedFirst == PhoneNumberUtils.normalizeNumber(second)) return true
    if (country == null) return false
    val e164 = PhoneNumberUtils.formatNumberToE164(first, country) ?: return false
    return e164 == PhoneNumberUtils.formatNumberToE164(second, country)
}

private fun String.isMmsPhoneNumber() = any(Char::isDigit) && all { it.isDigit() || it in "+ -()." }

@SuppressLint("MissingPermission")
private fun Context.mmsLineId(subscriptionId: Int): Int? {
    if (subscriptionId >= 0 && subscriptionId != Int.MAX_VALUE) return subscriptionId
    return runCatching {
        getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList?.singleOrNull()?.subscriptionId
    }.getOrNull()
}

@SuppressLint("MissingPermission", "HardwareIds")
@Suppress("DEPRECATION")
private fun Context.mmsLineNumber(lineId: Int): String? {
    val manager = getSystemService(SubscriptionManager::class.java) ?: return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching { manager.getPhoneNumber(lineId) }.getOrNull()?.usableMmsAddress()?.let { return it }
    }
    return runCatching {
        getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(lineId)?.line1Number
    }.getOrNull()?.usableMmsAddress()
}
