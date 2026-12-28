package com.hanserwei.krill_monitor.core.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.PersistableBundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.hanserwei.krill_monitor.R
import java.nio.CharBuffer
import java.security.KeyPairGenerator
import java.security.PublicKey
import javax.crypto.Cipher
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private const val VAULT_ALIAS = "krill.vault.v1"

internal fun Activity.createVault(sessions: SessionStore) =
    LocalKeyVault({ noBackupFilesDir }, sessions, AndroidVaultKeys(this)) { chars ->
        val clip = ClipData.newPlainText("Krill", CharBuffer.wrap(chars))
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

private class AndroidVaultKeys(private val activity: Activity) : VaultKeys {
    override fun publicKey(allowCreation: Boolean): PublicKey {
        check(activity.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        val store = androidKeyStore()
        if (!store.containsAlias(VAULT_ALIAS)) {
            // Never replace a lost key behind the user's back while ciphertext still exists.
            check(allowCreation)
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(VAULT_ALIAS, KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(
                        0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                    .build(),
            )
            generator.generateKeyPair()
            store.load(null)
        }
        // Check for a permanently invalidated private key before overwriting a record.
        newUnwrapCipher()
        return store.getCertificate(VAULT_ALIAS).publicKey
    }

    override fun newUnwrapCipher(): Cipher =
        Cipher.getInstance(VaultCodec.RSA).apply {
            init(Cipher.DECRYPT_MODE, androidKeyStore().getKey(VAULT_ALIAS, null), VaultCodec.oaep)
        }

    override suspend fun authenticate(cipher: Cipher, action: VaultAction): Cipher? =
        suspendCancellableCoroutine { continuation ->
            check(!activity.isFinishing && !activity.isDestroyed)
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            val title = if (action == VaultAction.View) R.string.vault_view else R.string.vault_copy
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(title))
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                .build()
            prompt.authenticate(
                BiometricPrompt.CryptoObject(cipher), signal, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (continuation.isActive) continuation.resume(result.cryptoObject?.cipher)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                },
            )
        }
}
