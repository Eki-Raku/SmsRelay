package org.fossify.messages.models

import android.content.ContentValues
import android.provider.Telephony
import androidx.core.content.contentValuesOf
import com.google.gson.annotations.SerializedName
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class MmsPart(
    @SerializedName("cd")
    @JsonNames("cd")
    val contentDisposition: String? = null,
    @SerializedName("chset")
    @JsonNames("chset")
    val charset: String? = null,
    @SerializedName("cid")
    @JsonNames("cid")
    val contentId: String? = null,
    @SerializedName("cl")
    @JsonNames("cl")
    val contentLocation: String? = null,
    @SerializedName("ct")
    @JsonNames("ct")
    val contentType: String,
    @SerializedName("ctt_s")
    @JsonNames("ctt_s")
    val ctStart: String? = null,
    @SerializedName("ctt_t")
    @JsonNames("ctt_t")
    val ctType: String? = null,
    @SerializedName("fn")
    @JsonNames("fn")
    val filename: String? = null,
    @SerializedName("name")
    val name: String? = null,
    @SerializedName("seq")
    @JsonNames("seq")
    val sequenceOrder: Int,
    @SerializedName("text")
    val text: String? = null,
    @SerializedName("data")
    val data: String? = null,
    val dataEncoding: String? = null,
) {

    fun toContentValues(): ContentValues {
        return contentValuesOf(
            Telephony.Mms.Part.CONTENT_DISPOSITION to contentDisposition,
            Telephony.Mms.Part.CHARSET to charset,
            Telephony.Mms.Part.CONTENT_ID to contentId,
            Telephony.Mms.Part.CONTENT_LOCATION to contentLocation,
            Telephony.Mms.Part.CONTENT_TYPE to contentType,
            Telephony.Mms.Part.CT_START to ctStart,
            Telephony.Mms.Part.CT_TYPE to ctType,
            Telephony.Mms.Part.FILENAME to filename,
            Telephony.Mms.Part.NAME to name,
            Telephony.Mms.Part.SEQ to sequenceOrder,
            Telephony.Mms.Part.TEXT to text,
        )
    }

    fun storesInlineText(): Boolean = when (contentType.lowercase()) {
        "text/plain", "text/html", "application/smil" -> true
        else -> false
    }
}
