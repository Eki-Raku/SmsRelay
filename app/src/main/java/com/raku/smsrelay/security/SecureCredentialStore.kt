package com.raku.smsrelay.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureCredentialStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    val legacyPayload: String?
        get() = preferences.getString(KEY_AUTHORIZATION_CODE, null)

    fun clearLegacy() {
        val removal = preferences.edit().remove(KEY_AUTHORIZATION_CODE)
        check(removal.commit()) { "Could not clear the migrated credential" }
    }

    fun read(encoded: String?): CredentialRead {
        if (encoded == null) return CredentialRead.Missing
        return try {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size >= IV_LENGTH_BYTES + TAG_LENGTH_BITS / Byte.SIZE_BITS)
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey ?: return CredentialRead.Damaged
            val iv = bytes.copyOfRange(0, IV_LENGTH_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            val plain = cipher.doFinal(bytes, IV_LENGTH_BYTES, bytes.size - IV_LENGTH_BYTES)
            CredentialRead.Available(plain.toString(Charsets.UTF_8))
        } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
            CredentialRead.Damaged
        } catch (_: javax.crypto.AEADBadTagException) {
            CredentialRead.Damaged
        } catch (_: IllegalArgumentException) {
            CredentialRead.Damaged
        } catch (_: Exception) {
            CredentialRead.TemporarilyUnavailable
        }
    }

    fun encrypt(authorizationCode: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        try {
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
            KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null); deleteEntry(KEY_ALIAS) }
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        }
        val encrypted = cipher.doFinal(authorizationCode.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "secure-smtp-credentials"
        const val KEY_AUTHORIZATION_CODE = "smtp-authorization-code"
        const val KEY_ALIAS = "sms-relay-smtp-authorization-code-v1"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH_BYTES = 12
        const val TAG_LENGTH_BITS = 128
    }
}


sealed interface CredentialRead {
    class Available(val value: String) : CredentialRead
    data object Missing : CredentialRead
    data object Damaged : CredentialRead
    data object TemporarilyUnavailable : CredentialRead
}
