package org.fossify.messages.helpers

import android.content.Context
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.messages.extensions.config

object ReceiverUtils {

    fun isBlockedSms(context: Context, address: String, body: String): Boolean {
        if (address.isBlank() || isMessageFilteredOut(context, body)) return true
        return try {
            if (context.isNumberBlocked(address)) return true
            if (!context.baseConfig.blockUnknownNumbers) return false
            context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
                SimpleContactsHelper(context).existsSync(address, it) !is ContactLookupResult.Found
            }
        } catch (_: Exception) {
            // Honor the privacy policy when access to contacts or blocking state is unavailable.
            true
        }
    }

    fun isMessageFilteredOut(context: Context, body: String): Boolean {
        for (blockedKeyword in context.config.blockedKeywords) {
            if (body.contains(blockedKeyword, ignoreCase = true)) {
                return true
            }
        }

        return false
    }
}
