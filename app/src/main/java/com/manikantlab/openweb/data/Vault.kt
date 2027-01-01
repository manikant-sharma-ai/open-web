package com.manikantlab.openweb.data

import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

/**
 * On-device secrets vault.
 *
 * Values are encrypted with an AES-256-GCM key that lives in the Android Keystore (non-exportable);
 * only Base64 ciphertext + IV ever reaches SharedPreferences — zero plaintext is stored.
 * Access to the vault UI surfaces is gated behind BiometricPrompt (biometric or device credential).
 */
object Vault {
    private const val ALIAS = "open_web_vault_key"
    private const val PREFS = "open_web_vault"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun secretKey(): SecretKey {
        val ks = keyStore()
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(stored: String): String? = runCatching {
        val parts = stored.split(":")
        if (parts.size != 2) return@runCatching null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun putSecret(context: Context, name: String, value: String) {
        if (value.isEmpty()) {
            sp(context).edit().remove(name).apply()
            return
        }
        val enc = encrypt(value) ?: return
        sp(context).edit().putString(name, enc).apply()
    }

    fun getSecret(context: Context, name: String): String {
        val stored = sp(context).getString(name, null) ?: return ""
        return decrypt(stored) ?: ""
    }

    fun hasSecret(context: Context, name: String): Boolean = sp(context).contains(name)

    fun clear(context: Context) {
        sp(context).edit().clear().apply()
    }

    // ------------------------------------------------------------------ password manager records

    fun loadCredentials(context: Context): MutableList<Credential> {
        val raw = getSecret(context, "credentials")
        val out = mutableListOf<Credential>()
        if (raw.isBlank()) return out
        runCatching {
            val arr = JSONArray(raw)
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
        }
        return out
    }

    fun saveCredentials(context: Context, list: List<Credential>) {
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
        putSecret(context, "credentials", arr.toString())
    }

    // ------------------------------------------------------------------ BiometricPrompt gate

    fun biometricAvailable(activity: FragmentActivity): Boolean {
        val allowed = if (Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        return runCatching { BiometricManager.from(activity).canAuthenticate(allowed) == BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)
    }

    /**
     * Prompts for biometric / device credential confirmation before running [onSuccess].
     * If the device has no enrolled biometric and no secure lock screen, the action proceeds so
     * the app stays usable (the vault still encrypts data with the Keystore).
     */
    fun requireAuth(activity: FragmentActivity, title: String, subtitle: String, onSuccess: () -> Unit) {
        if (!biometricAvailable(activity)) {
            onSuccess()
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .apply {
                if (Build.VERSION.SDK_INT >= 30) {
                    setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                } else {
                    setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    setNegativeButtonText("Cancel")
                }
            }
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { onSuccess() }
    }
}
