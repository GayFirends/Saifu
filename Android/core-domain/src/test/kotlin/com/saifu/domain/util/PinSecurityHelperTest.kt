package com.saifu.domain.util

import java.security.MessageDigest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinSecurityHelperTest {

    @Test
    fun `validates 4 to 6 digit numeric PIN format`() {
        assertTrue(PinSecurityHelper.isValidPinFormat("1234"))
        assertTrue(PinSecurityHelper.isValidPinFormat("01234"))
        assertTrue(PinSecurityHelper.isValidPinFormat("987654"))

        assertFalse(PinSecurityHelper.isValidPinFormat(""))
        assertFalse(PinSecurityHelper.isValidPinFormat("123"))
        assertFalse(PinSecurityHelper.isValidPinFormat("1234567"))
        assertFalse(PinSecurityHelper.isValidPinFormat("12a4"))
    }

    @Test
    fun `hashes PIN with PBKDF2-HMAC-SHA256 and unique random salt and verifies accurately`() {
        val hash1 = PinSecurityHelper.hashPin("2580")
        val hash2 = PinSecurityHelper.hashPin("2580")

        assertNotEquals(hash1, hash2)
        assertTrue(hash1.startsWith("pbkdf2_sha256:120000:"))
        assertFalse(PinSecurityHelper.needsRehash(hash1))
        assertTrue(PinSecurityHelper.verifyPin("2580", hash1))
        assertTrue(PinSecurityHelper.verifyPin("2580", hash2))
        assertFalse(PinSecurityHelper.verifyPin("0852", hash1))
        assertFalse(PinSecurityHelper.verifyPin("25801", hash1))
        assertFalse(PinSecurityHelper.verifyPin("2580", null))
        assertFalse(PinSecurityHelper.verifyPin("2580", "malformed-hash"))
    }

    @Test
    fun `verifies legacy v1 salted SHA-256 hash and flags it for rehash`() {
        val salt = "00112233445566778899aabbccddeeff"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:2580".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val legacyHash = "$salt:$digest"

        assertTrue(PinSecurityHelper.verifyPin("2580", legacyHash))
        assertFalse(PinSecurityHelper.verifyPin("0000", legacyHash))
        assertTrue(PinSecurityHelper.needsRehash(legacyHash))
        assertFalse(PinSecurityHelper.needsRehash(null))
    }
}
