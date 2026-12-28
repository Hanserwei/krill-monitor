package com.hanserwei.krill_monitor.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val SESSION_ALIAS = "krill.session.v1"
internal const val SESSION_DIR = "session"
internal const val VAULT_DIR = "key_vault"
internal const val MAX_TOKEN_SIZE = 16_384

internal fun androidKeyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

private fun sessionKey(): SecretKey {
    val existing = androidKeyStore().getKey(SESSION_ALIAS, null)
    if (existing != null) return existing as SecretKey
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(
        KeyGenParameterSpec.Builder(SESSION_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build(),
    )
    return generator.generateKey()
}

/** Only ciphertext reaches the file system, including temporary files. */
internal fun File.replaceCiphertext(data: ByteArray) {
    val directory = requireNotNull(parentFile)
    check(directory.isDirectory || directory.mkdirs())
    val temporary = File.createTempFile("sealed", ".tmp", directory)
    try {
        temporary.outputStream().use {
            it.write(data)
            it.fd.sync()
        }
        Files.move(temporary.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temporary.delete()
    }
}

internal class EncryptedSessionFile(
    filesDir: () -> File,
    private val key: () -> SecretKey = ::sessionKey,
    private val destroyKey: () -> Unit = { androidKeyStore().deleteEntry(SESSION_ALIAS) },
) : SessionPersistence {
    private val file by lazy { File(filesDir(), "$SESSION_DIR/jwt.bin") }

    override fun write(token: String) {
        val plain = token.encodeToByteArray()
        try {
            require(plain.size in 1..MAX_TOKEN_SIZE)
            val aes = Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.ENCRYPT_MODE, key())
            check(aes.iv.size == 12)
            file.replaceCiphertext(aes.iv + aes.doFinal(plain))
        } finally {
            plain.fill(0)
        }
    }

    override fun read(): String? {
        if (!file.exists()) return null
        require(file.length() in 29L..(MAX_TOKEN_SIZE + 28L))
        val data = file.readBytes()
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        val plain = aes.doFinal(data, 12, data.size - 12)
        return try {
            plain.decodeToString(throwOnInvalidSequence = true)
        } finally {
            plain.fill(0)
        }
    }

    override fun erase() {
        try {
            Files.deleteIfExists(file.toPath())
        } catch (_: Exception) {
            // Fail closed even if an old file cannot be removed.
            destroyKey()
        }
    }
}
