package com.saifu.domain.util

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PinSecurityHelper {

    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 6

    private const val PBKDF2_PREFIX = "pbkdf2_sha256"
    private const val DEFAULT_ITERATIONS = 120_000
    private const val SALT_LENGTH = 16
    private const val KEY_BITS = 256

    private val random = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean {
        return pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it.isDigit() }
    }

    fun hashPin(pin: String): String {
        require(isValidPinFormat(pin)) { "PIN 必须为 $MIN_PIN_LENGTH-$MAX_PIN_LENGTH 位数字" }
        val salt = ByteArray(SALT_LENGTH)
        random.nextBytes(salt)
        val digestHex = pbkdf2Sha256(pin, salt, DEFAULT_ITERATIONS).toHex()
        return "$PBKDF2_PREFIX:$DEFAULT_ITERATIONS:${salt.toHex()}:$digestHex"
    }

    fun needsRehash(storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank()) return false
        val parts = storedHash.split(':')
        if (parts.size != 4 || parts[0] != PBKDF2_PREFIX) return true
        val iterations = parts[1].toIntOrNull() ?: return true
        return iterations < DEFAULT_ITERATIONS
    }

    fun verifyPin(pin: String, storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank() || !isValidPinFormat(pin)) return false
        val parts = storedHash.split(':')
        if (parts.size == 4 && parts[0] == PBKDF2_PREFIX) {
            val iterations = parts[1].toIntOrNull() ?: return false
            if (iterations !in 10_000..2_000_000) return false
            val salt = hexToBytes(parts[2]) ?: return false
            if (salt.size != SALT_LENGTH) return false
            val expectedDigest = parts[3].lowercase()
            val actualDigest = pbkdf2Sha256(pin, salt, iterations).toHex()
            return constantTimeEquals(actualDigest, expectedDigest)
        }
        // Backward compatibility for legacy v1 "<saltHex>:<sha256Hex>" hashes
        if (parts.size != 2) return false
        val (saltHex, expectedDigest) = parts
        val actualDigest = sha256Hex("$saltHex:$pin")
        return constantTimeEquals(actualDigest, expectedDigest.lowercase())
    }

    private fun pbkdf2Sha256(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val byteVal = hex.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null
            out[i] = byteVal.toByte()
        }
        return out
    }

    private fun sha256Hex(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray(Charsets.UTF_8)).toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
