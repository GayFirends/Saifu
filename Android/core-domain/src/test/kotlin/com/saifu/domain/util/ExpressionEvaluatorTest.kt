package com.saifu.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressionEvaluatorTest {

    @Test
    fun `evaluates single numbers and addition subtraction in exact cents`() {
        assertEquals(3550L, ExpressionEvaluator.evaluateToCents("35.5"))
        assertEquals(2000L, ExpressionEvaluator.evaluateToCents("12.5+7.5"))
        assertEquals(8655L, ExpressionEvaluator.evaluateToCents("100-23.45+10"))
        assertEquals(30L, ExpressionEvaluator.evaluateToCents("0.1+0.2"))
        assertEquals(-1500L, ExpressionEvaluator.evaluateToCents("10-25"))
    }

    @Test
    fun `handles trailing operators and decimal gracefully`() {
        assertEquals(1250L, ExpressionEvaluator.evaluateToCents("12.5+"))
        assertEquals(1250L, ExpressionEvaluator.evaluateToCents("12.5-"))
        assertEquals(1200L, ExpressionEvaluator.evaluateToCents("12."))
        assertNull(ExpressionEvaluator.evaluateToCents(""))
        assertNull(ExpressionEvaluator.evaluateToCents("abc"))
    }

    @Test
    fun `keypad reducers enforce decimal precision and operator replacement`() {
        var expr = ""
        expr = ExpressionEvaluator.appendDigit(expr, '1')
        expr = ExpressionEvaluator.appendDigit(expr, '2')
        expr = ExpressionEvaluator.appendDecimalPoint(expr)
        expr = ExpressionEvaluator.appendDecimalPoint(expr) // ignored
        expr = ExpressionEvaluator.appendDigit(expr, '5')
        expr = ExpressionEvaluator.appendDigit(expr, '6')
        expr = ExpressionEvaluator.appendDigit(expr, '7') // 3rd decimal ignored
        assertEquals("12.56", expr)

        expr = ExpressionEvaluator.appendOperator(expr, '+')
        expr = ExpressionEvaluator.appendOperator(expr, '-') // replaces '+'
        assertEquals("12.56-", expr)
        assertTrue(ExpressionEvaluator.hasPendingOperator(expr))

        expr = ExpressionEvaluator.appendDigit(expr, '2')
        expr = ExpressionEvaluator.appendDecimalPoint(expr)
        expr = ExpressionEvaluator.appendDigit(expr, '5')
        expr = ExpressionEvaluator.appendDigit(expr, '6')
        assertEquals("10", ExpressionEvaluator.evaluateToDisplayString(expr))
        assertFalse(ExpressionEvaluator.hasPendingOperator("10"))
    }

    @Test
    fun `leading decimal point auto prefixes zero`() {
        assertEquals("0.", ExpressionEvaluator.appendDecimalPoint(""))
        assertEquals("5+0.", ExpressionEvaluator.appendDecimalPoint("5+"))
    }
}
