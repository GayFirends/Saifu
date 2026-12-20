package com.saifu.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyFormatterTest {

    @Test
    fun `formats positive negative and thousands grouped amounts`() {
        assertEquals("¥1,234.56", MoneyFormatter.formatCents(123456L))
        assertEquals("-¥50.00", MoneyFormatter.formatCents(-5000L))
        assertEquals("+¥100.05", MoneyFormatter.formatCents(10005L, showPlus = true))
        assertEquals("¥0.00", MoneyFormatter.formatCents(0L))
    }

    @Test
    fun `parses valid yuan strings and rejects malformed inputs`() {
        assertEquals(12345L, MoneyFormatter.parseYuanToCents("123.45"))
        assertEquals(12340L, MoneyFormatter.parseYuanToCents("123.4"))
        assertEquals(12300L, MoneyFormatter.parseYuanToCents("123"))
        assertEquals(-505L, MoneyFormatter.parseYuanToCents("-5.05"))
        assertNull(MoneyFormatter.parseYuanToCents("12.345"))
        assertNull(MoneyFormatter.parseYuanToCents("12.3.4"))
        assertNull(MoneyFormatter.parseYuanToCents(""))
    }
}
