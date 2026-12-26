package com.raku.smsrelay.data

object ForwardStatus {
    const val PENDING = "PENDING"
    const val SENDING = "SENDING"
    const val SENT = "SENT"
    const val RETRY = "RETRY"
    const val FAILED = "FAILED"
    const val LOCAL_INSERT_FAILED = "LOCAL_INSERT_FAILED"
    const val UNKNOWN = "UNKNOWN"
    const val PAUSED = "PAUSED"
    const val FILTERED = "FILTERED"
    const val INVALIDATED = "INVALIDATED"
    const val EXPIRED = "EXPIRED"
}

