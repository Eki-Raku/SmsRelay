package org.fossify.messages.helpers

import org.fossify.messages.models.MmsAddress
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream

internal fun BufferedInputStream.hasXmlBackupPrefix(): Boolean {
    mark(3)
    val first = read()
    val second = read()
    val third = read()
    if (first == 0xFE && second == 0xFF || first == 0xFF && second == 0xFE) return true
    if (first != 0xEF || second != 0xBB || third != 0xBF) reset()
    var token = read()
    while (token >= 0 && token.toChar().isWhitespace()) token = read()
    return token == '<'.code
}

internal fun XmlPullParser.visitBackupEntries(visit: XmlPullParser.() -> Unit) {
    nextTag()
    require(XmlPullParser.START_TAG, null, "smses")
    val root = depth
    var closed = false
    while (next() != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.END_TAG && depth == root) closed = true
        if (eventType == XmlPullParser.START_TAG && depth == root + 1 && !closed) visit()
    }
    if (!closed) throw XmlPullParserException("Incomplete messages backup")
}

internal fun XmlPullParser.readBackupSms(): SmsBackup {
    val date = requireNotNull(attribute("date")).toLong()
    return SmsBackup(
        subscriptionId = backupSubscription(),
        address = requireNotNull(attribute("address")),
        body = getAttributeValue(null, "body"),
        date = date,
        dateSent = attribute("date_sent")?.toLong() ?: date,
        locked = integer("locked"),
        protocol = attribute("protocol"),
        read = integer("read"),
        status = integer("status", -1),
        type = requireNotNull(attribute("type")).toInt(),
        serviceCenter = attribute("service_center"),
    )
}

internal fun XmlPullParser.readBackupMms(): MmsBackup {
    fun dateInSeconds(name: String, default: Long): Long {
        val time = attribute(name)?.toLong() ?: default
        return if (time >= 100_000_000_000L) time / 1000 else time
    }
    val parts = mutableListOf<MmsPart>()
    val addresses = mutableListOf<MmsAddress>()
    val backup = MmsBackup(
        creator = attribute("creator"),
        contentType = attribute("ct_t"),
        deliveryReport = integer("d_rpt"),
        date = dateInSeconds("date", requireNotNull(attribute("date")).toLong()),
        dateSent = dateInSeconds("date_sent", 0),
        locked = integer("locked"),
        messageType = requireNotNull(attribute("m_type")).toInt(),
        messageBox = requireNotNull(attribute("msg_box")).toInt(),
        read = integer("read"),
        readReport = integer("rr"),
        seen = integer("seen"),
        textOnly = integer("text_only"),
        status = attribute("st"),
        subject = attribute("sub"),
        subjectCharSet = attribute("sub_cs"),
        subscriptionId = backupSubscription(),
        transactionId = attribute("tr_id"),
        addresses = addresses,
        parts = parts,
    )
    val messageDepth = depth
    var container = ""
    while (next() != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.END_TAG && depth == messageDepth) return backup
        if (eventType != XmlPullParser.START_TAG) continue
        if (depth == messageDepth + 1) container = name
        if (depth != messageDepth + 2) continue
        when {
            container == "parts" && name == "part" -> parts += readBackupPart()
            (container == "addrs" || container == "addresses") && (name == "addr" || name == "address") ->
                addresses += MmsAddress(requireNotNull(attribute("address")), integer("type"), integer("charset", 106))
        }
    }
    throw XmlPullParserException("Incomplete MMS backup entry")
}

private fun XmlPullParser.readBackupPart() = MmsPart(
    contentDisposition = attribute("cd"),
    charset = attribute("chset"),
    contentId = attribute("cid"),
    contentLocation = attribute("cl"),
    contentType = requireNotNull(attribute("ct")),
    ctStart = attribute("ctt_s"),
    ctType = attribute("ctt_t"),
    filename = attribute("fn"),
    name = attribute("name"),
    sequenceOrder = integer("seq"),
    text = attribute("text"),
    data = attribute("data"),
    dataEncoding = attribute("data")?.let { "base64" },
)

private fun XmlPullParser.backupSubscription() =
    (attribute("sub_id") ?: attribute("subscription_id"))?.toLongOrNull() ?: -1

private fun XmlPullParser.integer(name: String, default: Int = 0) = attribute(name)?.toInt() ?: default

private fun XmlPullParser.attribute(name: String) = getAttributeValue(null, name)?.takeUnless { it == "null" }
