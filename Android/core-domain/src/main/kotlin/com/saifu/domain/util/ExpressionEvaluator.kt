package com.saifu.domain.util

/**
 * Pure integer-cent expression evaluator & keypad reducer for the built-in bookkeeping calculator.
 * Supports digits, decimal point (up to 2 decimal places per operand), and binary '+' / '-' operations.
 */
object ExpressionEvaluator {

    private const val MAX_OPERAND_INT_DIGITS = 9 // up to 999,999,999.99 yuan

    fun hasPendingOperator(expression: String): Boolean {
        if (expression.isEmpty()) return false
        return expression.drop(1).any { it == '+' || it == '-' }
    }

    /**
     * Evaluates an expression like "12.5+7.5", "100-23.45+10", or "35.5" into exact cents.
     * Trailing '+' or '-' is gracefully ignored when evaluating on Save/Equals.
     * Returns null if expression is empty or malformed.
     */
    fun evaluateToCents(rawExpression: String): Long? {
        var expr = rawExpression.trim().replace(" ", "")
        if (expr.isEmpty()) return null
        while (expr.endsWith("+") || expr.endsWith("-") || expr.endsWith(".")) {
            expr = expr.dropLast(1)
        }
        if (expr.isEmpty()) return null

        var totalCents = 0L
        var currentSign = 1L
        val token = StringBuilder()

        fun flushToken(): Boolean {
            if (token.isEmpty()) return false
            val cents = MoneyFormatter.parseYuanToCents(token.toString()) ?: return false
            totalCents += currentSign * cents
            token.clear()
            return true
        }

        for (i in expr.indices) {
            val ch = expr[i]
            when {
                ch == '+' || ch == '-' -> {
                    if (i == 0) {
                        currentSign = if (ch == '-') -1L else 1L
                    } else {
                        if (!flushToken()) return null
                        currentSign = if (ch == '-') -1L else 1L
                    }
                }
                ch.isDigit() || ch == '.' -> token.append(ch)
                else -> return null
            }
        }
        if (!flushToken()) return null
        return totalCents
    }

    fun appendDigit(current: String, digit: Char): String {
        require(digit in '0'..'9')
        val lastOperand = currentOperand(current)
        val dotIdx = lastOperand.indexOf('.')
        if (dotIdx >= 0) {
            val decimals = lastOperand.length - dotIdx - 1
            if (decimals >= 2) return current
            return current + digit
        }
        if (lastOperand == "0") {
            return if (digit == '0') current else current.dropLast(1) + digit
        }
        if (lastOperand.length >= MAX_OPERAND_INT_DIGITS) return current
        return current + digit
    }

    fun appendDecimalPoint(current: String): String {
        val lastOperand = currentOperand(current)
        if (lastOperand.contains('.')) return current
        return if (lastOperand.isEmpty()) {
            current + "0."
        } else {
            current + "."
        }
    }

    fun appendOperator(current: String, op: Char): String {
        require(op == '+' || op == '-')
        if (current.isEmpty()) return ""
        val last = current.last()
        return when {
            last == '+' || last == '-' -> current.dropLast(1) + op
            last == '.' -> current.dropLast(1) + op
            else -> current + op
        }
    }

    fun backspace(current: String): String {
        return if (current.isEmpty()) "" else current.dropLast(1)
    }

    fun evaluateToDisplayString(current: String): String {
        val cents = evaluateToCents(current) ?: return current
        if (cents <= 0L) return "0"
        return MoneyFormatter.formatEditableYuan(cents)
    }

    private fun currentOperand(expression: String): String {
        val lastPlus = expression.lastIndexOf('+')
        val lastMinus = expression.lastIndexOf('-')
        val splitIdx = maxOf(lastPlus, lastMinus)
        return if (splitIdx < 0) expression else expression.substring(splitIdx + 1)
    }
}
