package org.fossify.messages.models

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonObject

@Serializable(with = BackupSerializer::class)
sealed class MessagesBackup {
    @SerialName("backupType")
    abstract val backupType: BackupType
}

object BackupSerializer :
    JsonContentPolymorphicSerializer<MessagesBackup>(MessagesBackup::class) {
    override fun selectDeserializer(element: JsonElement): DeserializationStrategy<MessagesBackup> {
        val fields = element.jsonObject
        val type = (fields["backupType"] as? JsonPrimitive)?.content
        return when (type?.lowercase()) {
            "sms" -> if (type == "sms") SmsBackup.serializer() else legacySms
            "mms" -> if (type == "mms") MmsBackup.serializer() else legacyMms
            null -> when {
                "parts" in fields && "addresses" in fields -> MmsBackup.serializer()
                "address" in fields && "type" in fields -> SmsBackup.serializer()
                else -> throw SerializationException("Unknown messages backup entry")
            }
            else -> throw SerializationException("Unknown messages backup entry")
        }
    }
}

private val legacySms = legacyBackupType(SmsBackup.serializer(), "sms")
private val legacyMms = legacyBackupType(MmsBackup.serializer(), "mms")

private fun <T : MessagesBackup> legacyBackupType(serializer: KSerializer<T>, type: String) =
    object : JsonTransformingSerializer<T>(serializer) {
        override fun transformDeserialize(element: JsonElement): JsonElement {
            val fields = element.jsonObject
            return JsonObject(fields + ("backupType" to JsonPrimitive(type)))
        }
    }
