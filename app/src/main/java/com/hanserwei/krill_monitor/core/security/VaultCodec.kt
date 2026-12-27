package com.hanserwei.krill_monitor.core.security

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

internal data class VaultKey(val userId: Long, val keyId: Long) {
    init { require(userId > 0 && keyId > 0) }
    val aad: ByteArray get() = ByteBuffer.allocate(16).putLong(userId).putLong(keyId).array()
}

internal enum class VaultAction { View, Copy }

internal interface VaultKeys {
    fun publicKey(allowCreation: Boolean): PublicKey
    fun newUnwrapCipher(): Cipher
    suspend fun authenticate(cipher: Cipher, action: VaultAction): Cipher?
}

/** V1: version | RSA-2048 wrapped AES key | GCM nonce | ciphertext and 128-bit tag. */
internal object VaultCodec {
    private const val WRAPPED = 256
    private const val IV = 12
    private const val HEADER = 1 + WRAPPED + IV
    private const val MAX_BYTES = 65_536
    const val MAX_RECORD = HEADER + MAX_BYTES + 16
    const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    // Explicit MGF1 digest matches Android Keystore when sealing with a software public key.
    val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    private val random = SecureRandom()

    fun seal(publicKey: PublicKey, id: VaultKey, secret: CharArray): ByteArray {
        require(secret.size in 1..MAX_BYTES)
        val plain = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(secret))
        val key = ByteArray(32)
        try {
            require(plain.remaining() in 1..MAX_BYTES)
            random.nextBytes(key)
            val aes = Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            aes.updateAAD(id.aad)
            val payload = aes.doFinal(plain.array(), plain.arrayOffset() + plain.position(), plain.remaining())
            val rsa = Cipher.getInstance(RSA)
            rsa.init(Cipher.ENCRYPT_MODE, publicKey, oaep)
            val wrapped = rsa.doFinal(key)
            check(wrapped.size == WRAPPED && aes.iv.size == IV)
            return byteArrayOf(1) + wrapped + aes.iv + payload
        } finally {
            key.fill(0)
            plain.array().fill(0)
        }
    }

    fun validate(record: ByteArray) {
        require(record.size in (HEADER + 17)..MAX_RECORD && record[0] == 1.toByte())
    }

    fun open(authenticated: Cipher, id: VaultKey, record: ByteArray): CharArray {
        validate(record)
        val key = authenticated.doFinal(record, 1, WRAPPED)
        try {
            require(key.size == 32)
            val aes = Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, record, 1 + WRAPPED, IV))
            aes.updateAAD(id.aad)
            val bytes = aes.doFinal(record, HEADER, record.size - HEADER)
            try {
                val chars = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
                return try {
                    CharArray(chars.remaining()).also { chars.get(it) }
                } finally {
                    chars.array().fill('\u0000')
                }
            } finally {
                bytes.fill(0)
            }
        } finally {
            key.fill(0)
        }
    }
}
