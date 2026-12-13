package com.tetherlut.edit.tablet

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

@Serializable
data class TabletAuthState(val pin: String, val tokens: List<String> = emptyList())

/** PIN và token máy tính bảng, lưu nguyên tử trong một tệp JSON. */
class TabletAuthStore(
    private val file: File,
    private val random: SecureRandom = SecureRandom(),
    private val log: (String) -> Unit = {},
) {
    private var current: TabletAuthState? = null

    private fun newPin(): String = TabletPin.generate(random)

    private fun isHexToken(s: String) = s.length == TOKEN_CHARS && s.all { it in '0'..'9' || it in 'a'..'f' }

    private fun save(s: TabletAuthState) {
        try {
            AtomicFiles.writeText(file, EditJson.encodeToString(TabletAuthState.serializer(), s))
        } catch (e: Exception) {
            log("Không ghi được tệp PIN màn khách: ${e.javaClass.simpleName}")
        }
    }

    private fun load(): TabletAuthState {
        val loaded: TabletAuthState? = try {
            if (!file.exists()) {
                null
            } else {
                val s = EditJson.decodeFromString(TabletAuthState.serializer(), file.readText(Charsets.UTF_8))
                if (s.pin.length == TabletPin.LENGTH && s.pin.all { it in '0'..'9' }) {
                    s.copy(tokens = s.tokens.filter { isHexToken(it) }.takeLast(MAX_TOKENS))
                } else {
                    log("PIN màn khách sai dạng, tạo PIN mới")
                    null
                }
            }
        } catch (e: Exception) {
            log("Không đọc được tệp PIN màn khách: ${e.javaClass.simpleName}")
            null
        }
        if (loaded != null) return loaded
        val fresh = TabletAuthState(newPin())
        save(fresh)
        return fresh
    }

    @Synchronized
    private fun ensure(): TabletAuthState {
        val c = current
        if (c != null) return c
        val s = load()
        current = s
        return s
    }

    @Synchronized
    fun state(): TabletAuthState = ensure()

    @Synchronized
    fun issueToken(): String {
        val s = ensure()
        val bytes = ByteArray(TOKEN_CHARS / 2)
        random.nextBytes(bytes)
        val token = bytes.joinToString("") { b -> (b.toInt() and 0xFF).toString(16).padStart(2, '0') }
        val next = s.copy(tokens = (s.tokens + token).takeLast(MAX_TOKENS))
        save(next)
        current = next
        return token
    }

    @Synchronized
    fun isValid(token: String?): Boolean {
        if (token == null || token.length != TOKEN_CHARS) return false
        val given = token.toByteArray(Charsets.UTF_8)
        var ok = false
        for (t in ensure().tokens) {
            if (MessageDigest.isEqual(t.toByteArray(Charsets.UTF_8), given)) ok = true
        }
        return ok
    }

    /** PIN mới (khác PIN cũ), thu hồi mọi token. */
    @Synchronized
    fun resetPin(): TabletAuthState {
        val old = ensure().pin
        var pin = newPin()
        while (pin == old) pin = newPin()
        val next = TabletAuthState(pin)
        save(next)
        current = next
        return next
    }

    private companion object {
        const val TOKEN_CHARS = 32
        const val MAX_TOKENS = 8
    }
}
