package com.saifu.domain.util

import java.security.MessageDigest
import java.security.SecureRandom

object PinSecurityHelper {

    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 6

    private val random = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean {
        return pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it.isDigit() }
    }

    fun hashPin(pin: String): String {
        require(isValidPinFormat(pin)) { "PIN 必须为 $MIN_PIN_LENGTH-$MAX_PIN_LENGTH 位数字" }
        val salt = ByteArray(16)
        random.nextBytes(salt)
        val saltHex = salt.toHex()
        val digestHex = sha256Hex("$saltHex:$pin")
        return "$saltHex:$digestHex"
    }

    fun verifyPin(pin: String, storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank() || !isValidPinFormat(pin)) return false
        val parts = storedHash.split(':')
        if (parts.size != 2) return false
        val (saltHex, expectedDigest) = parts
        val actualDigest = sha256Hex("$saltHex:$pin")
        return constantTimeEquals(actualDigest, expectedDigest)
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
