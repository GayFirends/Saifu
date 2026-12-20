import Foundation

/// Pure integer-cent expression evaluator & keypad reducer for the built-in bookkeeping calculator.
/// Supports digits, decimal point (up to 2 decimal places per operand), and binary '+' / '-' operations.
public enum ExpressionEvaluator {

    private static let maxOperandIntDigits = 9

    public static func hasPendingOperator(_ expression: String) -> Bool {
        guard expression.count > 1 else { return false }
        return expression.dropFirst().contains { $0 == "+" || $0 == "-" }
    }

    public static func evaluateToCents(_ rawExpression: String) -> Int64? {
        var expr = rawExpression.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: " ", with: "")
        guard !expr.isEmpty else { return nil }

        while let last = expr.last, last == "+" || last == "-" || last == "." {
            expr.removeLast()
        }
        guard !expr.isEmpty else { return nil }

        var totalCents: Int64 = 0
        var currentSign: Int64 = 1
        var token = ""

        func flushToken() -> Bool {
            guard !token.isEmpty else { return false }
            guard let cents = MoneyFormatter.parseYuanToCents(token) else { return false }
            totalCents += currentSign * cents
            token.removeAll(keepingCapacity: true)
            return true
        }

        for (index, ch) in expr.enumerated() {
            if ch == "+" || ch == "-" {
                if index == 0 {
                    currentSign = ch == "-" ? -1 : 1
                } else {
                    guard flushToken() else { return nil }
                    currentSign = ch == "-" ? -1 : 1
                }
            } else if (ch.isASCII && ch.isNumber) || ch == "." {
                token.append(ch)
            } else {
                return nil
            }
        }
        guard flushToken() else { return nil }
        return totalCents
    }

    public static func appendDigit(_ current: String, digit: Character) -> String {
        guard digit.isASCII && digit.isNumber else { return current }
        let lastOperand = currentOperand(current)
        if let dotIndex = lastOperand.firstIndex(of: ".") {
            let decimals = lastOperand.distance(from: lastOperand.index(after: dotIndex), to: lastOperand.endIndex)
            if decimals >= 2 { return current }
            return current + String(digit)
        }
        if lastOperand == "0" {
            return digit == "0" ? current : String(current.dropLast()) + String(digit)
        }
        if lastOperand.count >= maxOperandIntDigits { return current }
        return current + String(digit)
    }

    public static func appendDecimalPoint(_ current: String) -> String {
        let lastOperand = currentOperand(current)
        if lastOperand.contains(".") { return current }
        return lastOperand.isEmpty ? current + "0." : current + "."
    }

    public static func appendOperator(_ current: String, op: Character) -> String {
        guard op == "+" || op == "-" else { return current }
        guard let last = current.last else { return "" }
        if last == "+" || last == "-" || last == "." {
            return String(current.dropLast()) + String(op)
        }
        return current + String(op)
    }

    public static func backspace(_ current: String) -> String {
        current.isEmpty ? "" : String(current.dropLast())
    }

    public static func evaluateToDisplayString(_ current: String) -> String {
        guard let cents = evaluateToCents(current) else { return current }
        if cents <= 0 { return "0" }
        return MoneyFormatter.formatEditableYuan(cents)
    }

    private static func currentOperand(_ expression: String) -> String {
        let lastPlus = expression.lastIndex(of: "+")
        let lastMinus = expression.lastIndex(of: "-")
        let splitIdx: String.Index?
        switch (lastPlus, lastMinus) {
        case let (p?, m?): splitIdx = max(p, m)
        case let (p?, nil): splitIdx = p
        case let (nil, m?): splitIdx = m
        case (nil, nil): splitIdx = nil
        }
        guard let idx = splitIdx else { return expression }
        return String(expression[expression.index(after: idx)...])
    }
}
