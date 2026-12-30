package ru.p10.pdd.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object CaseCipher {
    private const val ALIAS = "p10-local-case-v1"
    private const val IV_BYTES = 12

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "Ключ локального хранилища недоступен" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    fun encryptor(binding: String): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.ENCRYPT_MODE, key(create = true))
        check(iv.size == IV_BYTES)
        updateAAD(binding.encodeToByteArray())
    }

    fun encrypt(plain: ByteArray, binding: String): ByteArray =
        encryptor(binding).run { iv + doFinal(plain) }

    fun decrypt(envelope: ByteArray, binding: String): ByteArray {
        require(envelope.size >= IV_BYTES + 16) { "Повреждённые данные" }
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(
                Cipher.DECRYPT_MODE,
                key(create = false),
                GCMParameterSpec(128, envelope, 0, IV_BYTES),
            )
            updateAAD(binding.encodeToByteArray())
            doFinal(envelope, IV_BYTES, envelope.size - IV_BYTES)
        }
    }
}

