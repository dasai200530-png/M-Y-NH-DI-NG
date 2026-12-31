package com.tetherlut.app.ai

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.tetherlut.edit.AtomicFiles
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Nơi giữ khóa API. Không bao giờ ghi giá trị ra log. */
interface SecretStore {
    fun read(): String?
    fun write(value: String)
    fun clear()
}

/**
 * Khóa API mã hóa AES-256/GCM bằng khóa trong Android Keystore. Tệp = IV 12 byte + bản mã.
 * Đọc lỗi (khóa Keystore mất, tệp hỏng) → `null` và xóa tệp; ghi lỗi → ném ngoại lệ (không chứa khóa).
 */
class KeystoreSecretStore(private val file: File, private val log: (String) -> Unit = {}) : SecretStore {

    @Synchronized
    override fun read(): String? {
        if (!file.exists()) return null
        return try {
            val data = file.readBytes()
            require(data.size > IV_BYTES) { "tệp khóa quá ngắn" }
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES))
            String(cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: Exception) {
            log("Khóa AI: không giải mã được, đã xóa (${e.javaClass.simpleName})")
            file.delete()
            null
        }
    }

    @Synchronized
    override fun write(value: String) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val enc = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        AtomicFiles.write(file, cipher.iv + enc)
    }

    @Synchronized
    override fun clear() {
        file.delete()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "tetherlut_gemini_key"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
