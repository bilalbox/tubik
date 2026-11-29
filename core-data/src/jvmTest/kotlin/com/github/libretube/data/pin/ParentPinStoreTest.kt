package com.github.libretube.data.pin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ParentPinStoreTest {
    @Test
    fun `setPin stores PBKDF2 hash and checkPin verifies trimmed input and rotation`() {
        val storage = InMemoryPinCredentialStorage()
        val store = ParentPinStore(storage)

        assertFalse(store.isPinSet)
        assertFalse(store.setPin("   "))
        assertFalse(store.isPinSet)

        assertTrue(store.setPin(" 1234 "))
        assertTrue(store.isPinSet)
        assertNotEquals("1234", storage.pinHash)
        assertTrue(storage.pinHash.orEmpty().startsWith("pbkdf2_sha256$120000$"))
        assertTrue(store.checkPin("1234"))
        assertTrue(store.checkPin(" 1234 "))
        assertFalse(store.checkPin("0000"))

        assertFalse(store.changePin("9999", "5678"))
        assertTrue(store.checkPin("1234"))

        assertTrue(store.changePin("1234", "5678"))
        assertFalse(store.checkPin("1234"))
        assertTrue(store.checkPin("5678"))
    }

    @Test
    fun `checkPin verifies legacy SHA-256 hash and upgrades storage to PBKDF2`() {
        val saltBytes = ByteArray(16) { it.toByte() }
        val encodedSalt = PinCryptoPlatform.base64Encode(saltBytes)
        val legacyHash = PinCryptoPlatform.base64Encode(PinCryptoPlatform.sha256(saltBytes, "1234"))

        val storage = InMemoryPinCredentialStorage(pinHash = legacyHash, pinSalt = encodedSalt)
        val store = ParentPinStore(storage)

        assertFalse(store.checkPin("9999"))
        assertEquals(legacyHash, storage.pinHash)

        assertTrue(store.checkPin("1234"))
        assertTrue(storage.pinHash.orEmpty().startsWith("pbkdf2_sha256$120000$"))
        assertNotEquals(legacyHash, storage.pinHash)
        assertTrue(store.checkPin("1234"))
    }

    @Test
    fun `verifyPin enforces exponential backoff after 5 failures and resets on success`() {
        var now = 1_000_000L
        val storage = InMemoryPinCredentialStorage()
        val store = ParentPinStore(storage, clockMillis = { now }).apply { setPin("1234") }

        for (attempt in 1..4) {
            assertEquals(PinVerificationResult.Incorrect(attempt), store.verifyPin("0000"))
        }
        assertEquals(PinVerificationResult.LockedOut(30_000L), store.verifyPin("0000"))

        now += 10_000L
        assertEquals(PinVerificationResult.LockedOut(20_000L), store.verifyPin("1234"))
        assertFalse(store.checkPin("1234"))

        now += 20_000L
        assertEquals(PinVerificationResult.LockedOut(60_000L), store.verifyPin("0000"))

        now += 60_000L
        assertEquals(PinVerificationResult.Verified, store.verifyPin("1234"))
        assertEquals(0, storage.failedPinAttempts)
        assertEquals(0L, storage.pinLockedUntilEpochMillis)
    }
}
