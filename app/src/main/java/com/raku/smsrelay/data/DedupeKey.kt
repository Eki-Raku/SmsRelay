package com.raku.smsrelay.data

import java.security.MessageDigest

object DedupeKey {
    fun create(
        sender: String,
        receivedAtEpochMs: Long,
        body: String,
        subscriptionId: Int?,
        pduIdentity: String? = null,
    ): String {
        val subscription = subscriptionId?.toString().orEmpty()
        val canonical = "$sender\u001F$receivedAtEpochMs\u001F$body\u001F$subscription" +
            if (receivedAtEpochMs <= 0 && pduIdentity != null) "\u001F$pduIdentity" else ""
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .toHexString()
    }
}

