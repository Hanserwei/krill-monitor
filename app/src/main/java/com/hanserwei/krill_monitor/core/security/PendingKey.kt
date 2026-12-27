package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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

    @Synchronized
    private fun unpack(): CharArray? {
        if (closed) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val bytes = cipher.doFinal(sealed)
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
    }

    suspend fun saveTo(vault: LocalKeyVault): KrillResult<Unit> {
        val chars = unpack() ?: return KrillResult.Failure(KrillError.Unauthorized)
        return vault.save(id, chars, session)
    }

    @Synchronized
    override fun close() {
        closed = true
        key.fill(0)
        sealed.fill(0)
    }
}
