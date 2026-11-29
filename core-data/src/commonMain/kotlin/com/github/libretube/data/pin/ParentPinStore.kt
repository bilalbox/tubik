package com.github.libretube.data.pin

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import kotlin.time.Clock

/** Result of a Parent PIN verification attempt, including exponential backoff lockouts. */
sealed interface PinVerificationResult {
    data object Verified : PinVerificationResult

    data class Incorrect(val failedAttempts: Int) : PinVerificationResult

    data class LockedOut(val remainingMillis: Long) : PinVerificationResult
}

interface PinCredentialStorage {
    var pinHash: String?
    var pinSalt: String?
    var failedPinAttempts: Int
    var pinLockedUntilEpochMillis: Long
}

class InMemoryPinCredentialStorage(
    override var pinHash: String? = null,
    override var pinSalt: String? = null,
    override var failedPinAttempts: Int = 0,
    override var pinLockedUntilEpochMillis: Long = 0L,
) : PinCredentialStorage

class SettingsPinCredentialStorage(
    private val authStore: SettingsStore,
) : PinCredentialStorage {
    override var pinHash: String?
        get() = authStore.getStringOrNull(PreferenceKeys.PARENT_PIN_HASH)
        set(value) = authStore.putString(PreferenceKeys.PARENT_PIN_HASH, value)

    override var pinSalt: String?
        get() = authStore.getStringOrNull(PreferenceKeys.PARENT_PIN_SALT)
        set(value) = authStore.putString(PreferenceKeys.PARENT_PIN_SALT, value)

    override var failedPinAttempts: Int
        get() = authStore.getInt(PreferenceKeys.PARENT_PIN_FAILED_ATTEMPTS, 0)
        set(value) = authStore.putInt(PreferenceKeys.PARENT_PIN_FAILED_ATTEMPTS, value)

    override var pinLockedUntilEpochMillis: Long
        get() = authStore.getLong(PreferenceKeys.PARENT_PIN_LOCKED_UNTIL, 0L)
        set(value) = authStore.putLong(PreferenceKeys.PARENT_PIN_LOCKED_UNTIL, value)
}

class ParentPinStore(
    private val storage: PinCredentialStorage,
    private val clockMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    val isPinSet: Boolean
        get() = !storage.pinHash.isNullOrBlank() && !storage.pinSalt.isNullOrBlank()

    fun setPin(pin: String): Boolean {
        val normalized = pin.trim()
        val valid = normalized.isNotEmpty()
        if (valid) {
            val saltBytes = PinCryptoPlatform.randomSaltBytes(SALT_BYTES)
            storage.pinSalt = PinCryptoPlatform.base64Encode(saltBytes)
            storage.pinHash = hashPin(normalized, saltBytes)
            storage.failedPinAttempts = 0
            storage.pinLockedUntilEpochMillis = 0L
        }
        return valid
    }

    fun verifyPin(pin: String): PinVerificationResult {
        val now = clockMillis()
        val lockedUntil = storage.pinLockedUntilEpochMillis
        if (lockedUntil > now) {
            return PinVerificationResult.LockedOut(lockedUntil - now)
        }
        val storedHash = storage.pinHash
        val saltBytes = storage.pinSalt?.let(PinCryptoPlatform::base64Decode)
        val normalized = pin.trim()
        return when {
            storedHash == null || saltBytes == null -> PinVerificationResult.Incorrect(0)
            normalized.isNotEmpty() && matchesStoredHash(normalized, saltBytes, storedHash) -> {
                storage.failedPinAttempts = 0
                storage.pinLockedUntilEpochMillis = 0L
                if (!storedHash.startsWith(PBKDF2_PREFIX)) {
                    setPin(normalized)
                }
                PinVerificationResult.Verified
            }
            else -> recordFailedAttempt(now)
        }
    }

    fun checkPin(pin: String): Boolean = verifyPin(pin) == PinVerificationResult.Verified

    fun changePin(currentPin: String, newPin: String): Boolean =
        checkPin(currentPin) && setPin(newPin)

    private fun recordFailedAttempt(now: Long): PinVerificationResult {
        val failedAttempts = storage.failedPinAttempts + 1
        storage.failedPinAttempts = failedAttempts
        return if (failedAttempts >= MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT) {
            val shift =
                (failedAttempts - MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT).coerceAtMost(
                    MAX_BACKOFF_SHIFT,
                )
            val cooldown = minOf(BASE_LOCKOUT_MILLIS shl shift, MAX_LOCKOUT_MILLIS)
            storage.pinLockedUntilEpochMillis = now + cooldown
            PinVerificationResult.LockedOut(cooldown)
        } else {
            PinVerificationResult.Incorrect(failedAttempts)
        }
    }

    companion object {
        const val PBKDF2_PREFIX = "pbkdf2_sha256$"
        private const val PBKDF2_ITERATIONS = 120_000
        private const val PBKDF2_KEY_BITS = 256
        private const val SALT_BYTES = 16
        private const val MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT = 5
        private const val BASE_LOCKOUT_MILLIS = 30_000L
        private const val MAX_LOCKOUT_MILLIS = 900_000L
        private const val MAX_BACKOFF_SHIFT = 5

        private fun hashPin(
            pin: String,
            saltBytes: ByteArray,
            iterations: Int = PBKDF2_ITERATIONS,
        ): String {
            val key =
                PinCryptoPlatform.pbkdf2HmacSha256(pin, saltBytes, iterations, PBKDF2_KEY_BITS)
            return "${PBKDF2_PREFIX}${iterations}$${PinCryptoPlatform.base64Encode(key)}"
        }

        private fun legacySha256Hash(pin: String, saltBytes: ByteArray): String =
            PinCryptoPlatform.base64Encode(PinCryptoPlatform.sha256(saltBytes, pin))

        private fun matchesStoredHash(
            normalizedPin: String,
            saltBytes: ByteArray,
            storedHash: String,
        ): Boolean {
            val candidateHash =
                if (storedHash.startsWith(PBKDF2_PREFIX)) {
                    val parts = storedHash.removePrefix(PBKDF2_PREFIX).split('$', limit = 2)
                    val iterations = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 }
                    if (parts.size != 2 || iterations == null) return false
                    hashPin(normalizedPin, saltBytes, iterations)
                } else {
                    legacySha256Hash(normalizedPin, saltBytes)
                }
            return PinCryptoPlatform.constantTimeEquals(
                storedHash.encodeToByteArray(),
                candidateHash.encodeToByteArray(),
            )
        }
    }
}
