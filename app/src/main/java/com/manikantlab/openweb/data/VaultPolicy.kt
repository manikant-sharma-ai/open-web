package com.manikantlab.openweb.data

import java.lang.ref.WeakReference
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.AEADBadTagException

/** Result of a vault authentication gate. Cancellation, lockout and errors never mean success. */
enum class VaultAuthResult {
    CANCELLED,
    LOCKED_OUT,
    LOCKED_OUT_PERMANENT,
    UNAVAILABLE,
    BUSY,
    ERROR
}

/** Result classes for vault reads/writes so missing, corrupt and failed operations stay distinct. */
enum class VaultFailure {
    KEY_INVALIDATED,
    CORRUPT_DATA,
    CRYPTO_ERROR,
    STORAGE_ERROR
}

sealed class VaultResult<out T> {
    data class Success<T>(val value: T) : VaultResult<T>()
    object Missing : VaultResult<Nothing>()
    data class Failure(val reason: VaultFailure) : VaultResult<Nothing>()
}

/** Strict, backwards-compatible parser for the persisted `base64(iv):base64(ciphertext)` envelope. */
internal object VaultEnvelope {
    private const val IV_SIZE = 12
    private const val MIN_CIPHERTEXT_SIZE = 16 // 128-bit GCM authentication tag

    class Decoded(val iv: ByteArray, val ciphertext: ByteArray)

    fun encode(iv: ByteArray, ciphertext: ByteArray): String? {
        if (iv.size != IV_SIZE || ciphertext.size < MIN_CIPHERTEXT_SIZE) return null
        val encoder = Base64.getEncoder()
        return encoder.encodeToString(iv) + ":" + encoder.encodeToString(ciphertext)
    }

    fun decode(stored: String): Decoded? {
        if (stored.isEmpty()) return null
        val separator = stored.indexOf(':')
        if (separator <= 0 || separator != stored.lastIndexOf(':') || separator == stored.lastIndex) return null
        val decoder = Base64.getDecoder()
        val iv = try {
            decoder.decode(stored.substring(0, separator))
        } catch (_: IllegalArgumentException) {
            return null
        }
        val ciphertext = try {
            decoder.decode(stored.substring(separator + 1))
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (iv.size != IV_SIZE || ciphertext.size < MIN_CIPHERTEXT_SIZE) return null
        return Decoded(iv, ciphertext)
    }
}

/** Serializes the vault auth gate by owner activity so a double-tap cannot open two prompts. */
internal class VaultAuthGate {
    private var ownerRef: WeakReference<Any>? = null

    @Synchronized
    fun begin(owner: Any): Boolean {
        if (ownerRef?.get() === owner) return false
        ownerRef = WeakReference(owner)
        return true
    }

    @Synchronized
    fun finish(owner: Any): Boolean {
        if (ownerRef?.get() !== owner) return false
        ownerRef = null
        return true
    }
}

/** Per-prompt terminal state: only the first terminal callback can invoke a result callback. */
internal class VaultAuthSession(private val release: () -> Unit) {
    private val terminal = AtomicBoolean(false)

    fun complete(
        result: VaultAuthResult?,
        onSuccess: () -> Unit,
        onDenied: (VaultAuthResult) -> Unit
    ): Boolean {
        if (!terminal.compareAndSet(false, true)) return false
        release()
        if (result == null) onSuccess() else onDenied(result)
        return true
    }

    fun isTerminal(): Boolean = terminal.get()
}

internal fun isVaultKeyInvalidation(throwable: Throwable): Boolean {
    var current: Throwable? = throwable
    var depth = 0
    while (current != null && depth < 8) {
        if (current is UnrecoverableKeyException || current is InvalidKeyException) return true
        if (current.javaClass.simpleName == "KeyPermanentlyInvalidatedException") return true
        current = current.cause
        depth++
    }
    return false
}

internal fun classifyVaultCryptoFailure(throwable: Throwable): VaultFailure = when {
    throwable is AEADBadTagException -> VaultFailure.CORRUPT_DATA
    isVaultKeyInvalidation(throwable) -> VaultFailure.KEY_INVALIDATED
    throwable is GeneralSecurityException -> VaultFailure.CRYPTO_ERROR
    else -> VaultFailure.CRYPTO_ERROR
}
