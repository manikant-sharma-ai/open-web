package com.manikantlab.openweb.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONArray
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * On-device secrets vault.
 *
 * Values are encrypted with an AES-256-GCM key that lives in the Android Keystore (non-exportable);
 * only a strict Base64 IV + ciphertext envelope ever reaches SharedPreferences — zero plaintext is
 * stored, logged or exported. Access to vault UI surfaces is gated behind BiometricPrompt and
 * fails closed on cancel, lockout, unavailable hardware or prompt errors.
 */
object Vault {
    private const val ALIAS = "open_web_vault_key"
    private const val PREFS = "open_web_vault"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val CREDENTIALS_KEY = "credentials"
    private const val GCM_TAG_BITS = 128

    private val keyLock = Any()
    private val authGate = VaultAuthGate()

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun deleteAliasLocked() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private fun loadKeyLocked(): SecretKey? {
        val entry = keyStore().getEntry(ALIAS, null) ?: return null
        val key = (entry as? KeyStore.SecretKeyEntry)?.secretKey
            ?: throw InvalidKeyException("Vault key alias is not a secret key")
        if (!key.algorithm.equals(KeyProperties.KEY_ALGORITHM_AES, ignoreCase = true)) {
            throw InvalidKeyException("Vault key alias is not AES")
        }
        return key
    }

    private fun generateKeyLocked(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val builder = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
        generator.init(builder.build())
        return generator.generateKey()
    }

    /** Encryption may recreate a missing/invalidated key once; decryption never does. */
    private fun getOrCreateKey(): SecretKey = synchronized(keyLock) {
        try {
            loadKeyLocked()?.let { return it }
        } catch (e: Exception) {
            if (!isVaultKeyInvalidation(e)) throw e
            deleteAliasLocked()
        }
        generateKeyLocked()
    }

    private fun getExistingKey(): SecretKey = synchronized(keyLock) {
        val key = try {
            loadKeyLocked()
        } catch (e: Exception) {
            if (isVaultKeyInvalidation(e)) deleteAliasLocked()
            throw e
        }
        key ?: throw KeyPermanentlyInvalidatedException("Vault key is missing")
    }

    private fun resetKey() {
        synchronized(keyLock) { deleteAliasLocked() }
    }

    private fun encryptOnce(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return VaultEnvelope.encode(iv, ciphertext)
            ?: throw GeneralSecurityException("Invalid vault envelope")
    }

    private fun encrypt(plain: String): String {
        return try {
            encryptOnce(plain)
        } catch (e: Exception) {
            if (!isVaultKeyInvalidation(e)) throw e
            // The old key can never be used again; rotate once and retry the new write.
            resetKey()
            encryptOnce(plain)
        }
    }

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Stores an encrypted value. Missing/corrupt/failed operations are reported, never ignored. */
    fun putSecretChecked(context: Context, name: String, value: String): VaultResult<Unit> {
        val prefs = sp(context)
        if (value.isEmpty()) {
            return if (prefs.edit().remove(name).commit()) {
                VaultResult.Success(Unit)
            } else {
                VaultResult.Failure(VaultFailure.STORAGE_ERROR)
            }
        }
        val stored = try {
            encrypt(value)
        } catch (e: Exception) {
            return VaultResult.Failure(
                if (isVaultKeyInvalidation(e)) VaultFailure.KEY_INVALIDATED else classifyVaultCryptoFailure(e)
            )
        }
        return if (prefs.edit().putString(name, stored).commit()) {
            VaultResult.Success(Unit)
        } else {
            VaultResult.Failure(VaultFailure.STORAGE_ERROR)
        }
    }

    /** Reads and decrypts a stored value, distinguishing missing data from corruption/key failure. */
    fun getSecretChecked(context: Context, name: String): VaultResult<String> {
        val stored = sp(context).getString(name, null) ?: return VaultResult.Missing
        val decoded = VaultEnvelope.decode(stored)
            ?: return VaultResult.Failure(VaultFailure.CORRUPT_DATA)
        return try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(GCM_TAG_BITS, decoded.iv))
            val plain = String(cipher.doFinal(decoded.ciphertext), Charsets.UTF_8)
            VaultResult.Success(plain)
        } catch (e: Exception) {
            VaultResult.Failure(classifyVaultCryptoFailure(e))
        }
    }

    /** Legacy convenience API; use the checked variants where failure must be surfaced. */
    fun putSecret(context: Context, name: String, value: String) {
        putSecretChecked(context, name, value)
    }

    /** Legacy convenience API; use [getSecretChecked] where failure must be distinguishable. */
    fun getSecret(context: Context, name: String): String =
        (getSecretChecked(context, name) as? VaultResult.Success)?.value.orEmpty()

    fun hasSecret(context: Context, name: String): Boolean = sp(context).contains(name)

    fun clear(context: Context) {
        val cleared = sp(context).edit().clear().commit()
        if (cleared) resetKey()
    }

    // ------------------------------------------------------------------ password manager records

    fun loadCredentialsChecked(context: Context): VaultResult<List<Credential>> {
        val raw = when (val result = getSecretChecked(context, CREDENTIALS_KEY)) {
            VaultResult.Missing -> return VaultResult.Success(emptyList())
            is VaultResult.Failure -> return result
            is VaultResult.Success -> result.value
        }
        if (raw.isBlank()) return VaultResult.Success(emptyList())
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<Credential>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    Credential(
                        o.optString("id"),
                        o.optString("site"),
                        o.optString("username"),
                        o.optString("password"),
                        o.optString("note"),
                        o.optLong("updatedAt", 0L)
                    )
                )
            }
            VaultResult.Success(out)
        } catch (e: Exception) {
            VaultResult.Failure(VaultFailure.CORRUPT_DATA)
        }
    }

    fun saveCredentialsChecked(context: Context, list: List<Credential>): VaultResult<Unit> {
        val json = try {
            val arr = JSONArray()
            list.forEach {
                arr.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("site", it.site)
                        .put("username", it.username)
                        .put("password", it.password)
                        .put("note", it.note)
                        .put("updatedAt", it.updatedAt)
                )
            }
            arr.toString()
        } catch (e: Exception) {
            return VaultResult.Failure(VaultFailure.STORAGE_ERROR)
        }
        return putSecretChecked(context, CREDENTIALS_KEY, json)
    }

    /** Legacy convenience API; UI paths should use [loadCredentialsChecked]/[saveCredentialsChecked]. */
    fun loadCredentials(context: Context): MutableList<Credential> =
        (loadCredentialsChecked(context) as? VaultResult.Success)?.value.orEmpty().toMutableList()

    fun saveCredentials(context: Context, list: List<Credential>) {
        saveCredentialsChecked(context, list)
    }

    // ------------------------------------------------------------------ BiometricPrompt gate

    fun biometricAvailable(activity: FragmentActivity): Boolean {
        val allowed = if (Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        return runCatching {
            BiometricManager.from(activity).canAuthenticate(allowed) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }

    private fun authResultForError(errorCode: Int): VaultAuthResult = when (errorCode) {
        BiometricPrompt.ERROR_USER_CANCELED,
        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
        BiometricPrompt.ERROR_CANCELED,
        BiometricPrompt.ERROR_TIMEOUT -> VaultAuthResult.CANCELLED
        BiometricPrompt.ERROR_LOCKOUT -> VaultAuthResult.LOCKED_OUT
        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> VaultAuthResult.LOCKED_OUT_PERMANENT
        BiometricPrompt.ERROR_HW_UNAVAILABLE,
        BiometricPrompt.ERROR_HW_NOT_PRESENT,
        BiometricPrompt.ERROR_NO_BIOMETRICS,
        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> VaultAuthResult.UNAVAILABLE
        else -> VaultAuthResult.ERROR
    }

    fun authMessage(result: VaultAuthResult): String = when (result) {
        VaultAuthResult.CANCELLED -> "Authentication cancelled"
        VaultAuthResult.LOCKED_OUT -> "Too many attempts. Try again in 30 seconds."
        VaultAuthResult.LOCKED_OUT_PERMANENT ->
            "Biometrics locked. Unlock your device with your PIN, pattern or password, then try again."
        VaultAuthResult.UNAVAILABLE ->
            "Authentication unavailable. Set up a secure screen lock or biometrics to continue."
        VaultAuthResult.BUSY -> "Authentication is already in progress."
        VaultAuthResult.ERROR -> "Authentication failed. No action was taken."
    }

    fun failureMessage(failure: VaultFailure): String = when (failure) {
        VaultFailure.KEY_INVALIDATED ->
            "The vault encryption key was reset or invalidated. Existing secrets can no longer be decrypted."
        VaultFailure.CORRUPT_DATA -> "Stored vault data could not be decrypted."
        VaultFailure.CRYPTO_ERROR -> "Vault encryption is unavailable right now."
        VaultFailure.STORAGE_ERROR -> "Could not write to the vault. Nothing was changed."
    }

    /**
     * Prompts for biometric / device credential confirmation before running [onSuccess].
     * Fails closed: unavailable hardware, cancellation, lockout, prompt failures and duplicate
     * prompts never invoke [onSuccess].
     */
    fun requireAuth(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onDenied: (VaultAuthResult) -> Unit = {},
        onSuccess: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onDenied(VaultAuthResult.UNAVAILABLE)
            return
        }
        if (!authGate.begin(activity)) {
            onDenied(VaultAuthResult.BUSY)
            return
        }
        val session = VaultAuthSession { authGate.finish(activity) }
        if (!biometricAvailable(activity)) {
            session.complete(VaultAuthResult.UNAVAILABLE, {}, onDenied)
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val complete = { result: VaultAuthResult? ->
            val effective = if (result == null && (activity.isFinishing || activity.isDestroyed)) {
                VaultAuthResult.UNAVAILABLE
            } else {
                result
            }
            session.complete(effective, onSuccess, onDenied)
            Unit
        }
        val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                complete(null)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                complete(authResultForError(errorCode))
            }

            override fun onAuthenticationFailed() {
                // Retryable mismatch: BiometricPrompt keeps the prompt open.
            }
        })
        try {
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .apply {
                    if (Build.VERSION.SDK_INT >= 30) {
                        setAllowedAuthenticators(
                            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                BiometricManager.Authenticators.DEVICE_CREDENTIAL
                        )
                    } else {
                        setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                        setNegativeButtonText("Cancel")
                    }
                }
                .build()
            prompt.authenticate(info)
        } catch (e: Exception) {
            complete(VaultAuthResult.ERROR)
        }
    }
}
