package com.manikantlab.openweb.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.AEADBadTagException

/** Pure JVM unit tests for the vault envelope, auth gate and failure policies. */
class VaultTest {

    @Test
    fun envelopeRoundTripsAndMatchesLegacyFormat() {
        val iv = ByteArray(12) { (it + 1).toByte() }
        val ciphertext = ByteArray(32) { (it * 3 + 7).toByte() }

        val encoded = VaultEnvelope.encode(iv, ciphertext)
        assertNotNull(encoded)
        assertEquals(1, encoded!!.count { it == ':' })

        val encoder = Base64.getEncoder()
        val legacy = encoder.encodeToString(iv) + ":" + encoder.encodeToString(ciphertext)
        assertEquals(legacy, encoded)

        val decoded = VaultEnvelope.decode(encoded)
        assertNotNull(decoded)
        assertArrayEquals(iv, decoded!!.iv)
        assertArrayEquals(ciphertext, decoded.ciphertext)
    }

    @Test
    fun envelopeRejectsMalformedOrWeakValues() {
        val iv = ByteArray(12) { 1 }
        val ciphertext = ByteArray(32) { 2 }
        assertNull(VaultEnvelope.encode(ByteArray(11), ciphertext))
        assertNull(VaultEnvelope.encode(iv, ByteArray(15)))

        val encoder = Base64.getEncoder()
        val iv64 = encoder.encodeToString(iv)
        val fullCt64 = encoder.encodeToString(ciphertext)
        val shortIv64 = encoder.encodeToString(ByteArray(11) { 1 })
        val shortCt64 = encoder.encodeToString(ByteArray(15) { 2 })

        listOf(
            "",
            ":",
            "abc",
            "abc:",
            ":$fullCt64",
            "a:b:c",
            "$iv64:$shortCt64",
            "$shortIv64:$fullCt64",
            "!!!!:$fullCt64",
            "$iv64:!!!!",
            " $iv64:$fullCt64",
            "$iv64:$fullCt64 "
        ).forEach { stored ->
            assertNull("Expected invalid envelope: $stored", VaultEnvelope.decode(stored))
        }
    }

    @Test
    fun authGateSerializesPerOwnerAndReleasesOnTerminalCallback() {
        val gate = VaultAuthGate()
        val ownerA = Any()
        val ownerB = Any()

        assertTrue(gate.begin(ownerA))
        assertFalse(gate.begin(ownerA))
        assertFalse(gate.finish(ownerB))
        assertFalse(gate.begin(ownerA))
        assertTrue(gate.finish(ownerA))
        assertFalse(gate.finish(ownerA))

        assertTrue(gate.begin(ownerA))
        assertTrue(gate.begin(ownerB)) // replacement for a stale/new activity is allowed
        assertFalse(gate.finish(ownerA))
        assertTrue(gate.finish(ownerB))
    }

    @Test
    fun authSessionInvokesSuccessAtMostOnce() {
        var released = 0
        var success = 0
        val denied = mutableListOf<VaultAuthResult>()
        val session = VaultAuthSession { released++ }

        assertTrue(session.complete(null, { success++ }, { denied.add(it) }))
        assertFalse(session.complete(VaultAuthResult.CANCELLED, { success++ }, { denied.add(it) }))
        assertFalse(session.complete(VaultAuthResult.ERROR, { success++ }, { denied.add(it) }))

        assertTrue(session.isTerminal())
        assertEquals(1, released)
        assertEquals(1, success)
        assertTrue(denied.isEmpty())
    }

    @Test
    fun cancelLockoutUnavailableAndErrorsNeverInvokeSuccess() {
        val deniedResults = listOf(
            VaultAuthResult.CANCELLED,
            VaultAuthResult.LOCKED_OUT,
            VaultAuthResult.LOCKED_OUT_PERMANENT,
            VaultAuthResult.UNAVAILABLE,
            VaultAuthResult.BUSY,
            VaultAuthResult.ERROR
        )
        deniedResults.forEach { result ->
            var released = 0
            var success = 0
            val denied = mutableListOf<VaultAuthResult>()
            val session = VaultAuthSession { released++ }

            assertTrue(session.complete(result, { success++ }, { denied.add(it) }))
            assertFalse(session.complete(null, { success++ }, { denied.add(it) }))

            assertEquals(1, released)
            assertEquals(0, success)
            assertEquals(listOf(result), denied)
        }
    }

    @Test
    fun keyInvalidationDetectionWalksCauseChain() {
        assertTrue(isVaultKeyInvalidation(InvalidKeyException("invalid")))
        assertTrue(isVaultKeyInvalidation(UnrecoverableKeyException("unrecoverable")))
        assertTrue(isVaultKeyInvalidation(RuntimeException("wrapped", InvalidKeyException("inner"))))
        assertFalse(isVaultKeyInvalidation(IllegalStateException("not a key failure")))
    }

    @Test
    fun cryptoFailureClassificationSeparatesCorruptionAndKeyInvalidation() {
        assertEquals(VaultFailure.CORRUPT_DATA, classifyVaultCryptoFailure(AEADBadTagException("tampered")))
        assertEquals(VaultFailure.KEY_INVALIDATED, classifyVaultCryptoFailure(InvalidKeyException("invalid")))
        assertEquals(VaultFailure.CRYPTO_ERROR, classifyVaultCryptoFailure(GeneralSecurityException("provider")))
        assertEquals(VaultFailure.CRYPTO_ERROR, classifyVaultCryptoFailure(IllegalArgumentException("bad input")))
    }
}
