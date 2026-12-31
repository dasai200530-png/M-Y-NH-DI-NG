package com.tetherlut.edit.remote

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Máy bên kia dùng mã ghép khác. */
class WrongCodeException : IOException("Sai mã ghép")

/** Máy bên kia không phải app này. */
class NotOurAppException : IOException("Không phải TetherLUT")

/**
 * Đường truyền mã hóa giữa hai máy. Khóa suy ra từ mã ghép và hai chuỗi ngẫu nhiên trao đổi lúc nối, mỗi chiều một khóa
 * AES-GCM; số thứ tự gói làm nonce nên gói bị chèn, lặp hay đảo thứ tự đều bị từ chối. Mã ghép không bao giờ đi trên mạng.
 * Đọc và ghi có thể ở hai luồng khác nhau, nhưng mỗi chiều chỉ một luồng.
 */
class SecureChannel private constructor(
    private val input: DataInputStream,
    private val output: OutputStream,
    private val readKey: SecretKeySpec,
    private val writeKey: SecretKeySpec,
) {
    private var readCount = 0L
    private var writeCount = 0L

    fun write(plain: ByteArray) {
        val cipher = cipher(Cipher.ENCRYPT_MODE, writeKey, writeCount++)
        val out = ByteArray(4 + cipher.getOutputSize(plain.size))
        val n = cipher.doFinal(plain, 0, plain.size, out, 4)
        ByteBuffer.wrap(out).putInt(n)
        output.write(out, 0, 4 + n)
        output.flush()
    }

    /** Gói tiếp theo; hết luồng → [EOFException], gói không đúng khóa → [WrongCodeException]. */
    fun read(): ByteArray {
        val n = input.readInt()
        if (n < TAG_BYTES || n > RemoteWire.MAX_PACKET + TAG_BYTES) throw IOException("Gói sai độ dài")
        val body = ByteArray(n)
        input.readFully(body)
        return try {
            cipher(Cipher.DECRYPT_MODE, readKey, readCount++).doFinal(body)
        } catch (e: GeneralSecurityException) {
            throw WrongCodeException()
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, count: Long): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(TAG_BYTES * 8, ByteBuffer.allocate(12).putInt(0).putLong(count).array()))
    }

    companion object {
        private val MAGIC = "TLR1".toByteArray(Charsets.US_ASCII)
        private const val SALT = 16
        private const val TAG_BYTES = 16
        private const val ROUNDS = 12_000

        /** Trao đổi chuỗi ngẫu nhiên rồi dựng khóa. [host] = máy chụp (bên chờ kết nối). */
        fun open(rawIn: InputStream, output: OutputStream, code: String, host: Boolean, random: SecureRandom = SecureRandom()): SecureChannel {
            val input = DataInputStream(BufferedInputStream(rawIn, 64 * 1024))
            val mine = ByteArray(SALT).also(random::nextBytes)
            output.write(MAGIC + mine)
            output.flush()
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            if (!magic.contentEquals(MAGIC)) throw NotOurAppException()
            val theirs = ByteArray(SALT).also(input::readFully)
            val salt = if (host) mine + theirs else theirs + mine
            val spec = PBEKeySpec(code.toCharArray(), salt, ROUNDS, 512)
            val keys = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            val hostKey = SecretKeySpec(keys, 0, 32, "AES")
            val guestKey = SecretKeySpec(keys, 32, 32, "AES")
            return if (host) SecureChannel(input, output, guestKey, hostKey) else SecureChannel(input, output, hostKey, guestKey)
        }
    }
}
