package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.core.model.KrillResult

data class VaultKey(val accountId: Long, val keyId: Long)

interface BiometricVault {
    suspend fun save(key: VaultKey, secret: CharArray): KrillResult<Unit>

    /** Authenticate for each use. The implementation clears the buffer after the callback returns. */
    suspend fun useAfterAuthentication(key: VaultKey, use: (CharArray) -> Unit): KrillResult<Unit>

    suspend fun remove(key: VaultKey): KrillResult<Unit>
}
