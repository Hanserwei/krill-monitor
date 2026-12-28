package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Session-only retry buffer. Never persist it or give the UI a way to read its contents.
 * The only recipient is the authenticated account's vault, which consumes and wipes the chars.
 */
internal class PendingKey(private val session: Session, private val id: Long, value: String) : AutoCloseable {
    private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val nonce: ByteArray
    private val sealed: ByteArray
    private var closed = false

    init {
        val plain = value.encodeToByteArray()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            nonce = cipher.iv
            sealed = cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    private fun unpack(): CharArray? {
        val (keyBytes, ciphertext) = synchronized(this) {
            if (closed) return null
            key.copyOf() to sealed.copyOf()
        }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, nonce))
            val bytes = cipher.doFinal(ciphertext)
            try {
                val buffer = Charsets.UTF_8.decode(ByteBuffer.wrap(bytes))
                return try {
                    CharArray(buffer.remaining()).also { buffer.get(it) }
                } finally {
                    buffer.array().fill('\u0000')
                }
            } finally {
                bytes.fill(0)
            }
        } finally {
            keyBytes.fill(0)
            ciphertext.fill(0)
        }
    }

    suspend fun saveTo(vault: LocalKeyVault): KrillResult<Unit> {
        var plain: CharArray? = null
        try {
            // Wipe even if the dispatch back to the caller is cancelled.
            withContext(Dispatchers.Default) { plain = unpack() }
            val chars = plain ?: return KrillResult.Failure(KrillError.Unauthorized)
            if (synchronized(this) { closed }) return KrillResult.Failure(KrillError.Unauthorized)
            return vault.save(id, chars, session)
        } finally {
            plain?.fill('\u0000')
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        key.fill(0)
        sealed.fill(0)
    }
}
