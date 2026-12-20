package com.saifu.domain.util

import com.saifu.domain.model.CurrencyRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrencyConverterTest {

    @Test
    fun `convertCents handles same currency without rounding drift`() {
        assertEquals(12345L, CurrencyConverter.convertCents(12345L, "CNY", "CNY"))
        assertEquals(9999L, CurrencyConverter.convertCents(9999L, "USD", "USD"))
    }

    @Test
    fun `convertCents converts USD to CNY and cross-currency USD to JPY`() {
        val rates = mapOf(
            "CNY" to CurrencyRate("CNY", "人民币", "¥", 1.0),
            "USD" to CurrencyRate("USD", "美元", "$", 7.20),
            "JPY" to CurrencyRate("JPY", "日元", "JP¥", 0.048)
        )
        // $10.00 -> ¥72.00
        assertEquals(7200L, CurrencyConverter.convertCents(1000L, "USD", "CNY", rates))
        // ¥72.00 -> $10.00
        assertEquals(1000L, CurrencyConverter.convertCents(7200L, "CNY", "USD", rates))
        // $10.00 -> 1500.00 JPY (1000 * 7.20 / 0.048 = 150000 cents)
        assertEquals(150000L, CurrencyConverter.convertCents(1000L, "USD", "JPY", rates))
    }

    @Test
    fun `symbolFor and formatCents format currencies cleanly`() {
        assertEquals("¥", CurrencyConverter.symbolFor("CNY"))
        assertEquals("$", CurrencyConverter.symbolFor("USD"))
        assertEquals("€", CurrencyConverter.symbolFor("EUR"))
        assertEquals("$12.34", CurrencyConverter.formatCents(1234L, "USD"))
        assertEquals("-$5.00", CurrencyConverter.formatCents(-500L, "USD"))
        assertTrue(CurrencyConverter.defaultCurrencies().size >= 10)
    }
}
