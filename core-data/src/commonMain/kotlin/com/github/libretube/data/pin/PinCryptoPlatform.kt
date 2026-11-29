package com.github.libretube.data.pin

expect object PinCryptoPlatform {
    fun randomSaltBytes(size: Int): ByteArray

    fun pbkdf2HmacSha256(pin: String, salt: ByteArray, iterations: Int, keyBits: Int): ByteArray

    fun sha256(salt: ByteArray, pin: String): ByteArray

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean

    fun base64Encode(bytes: ByteArray): String

    fun base64Decode(value: String): ByteArray?
}
