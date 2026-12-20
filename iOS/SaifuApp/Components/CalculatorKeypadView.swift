import SwiftUI
import SaifuCore

struct CalculatorKeypadView: View {
    @Binding var expression: String
    let accentColor: Color
    let onSaveAndContinue: () -> Void
    let onSave: () -> Void

    private var hasOperator: Bool {
        ExpressionEvaluator.hasPendingOperator(expression)
    }

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                keyButton("7") { expression = ExpressionEvaluator.appendDigit(expression, digit: "7") }
                keyButton("8") { expression = ExpressionEvaluator.appendDigit(expression, digit: "8") }
                keyButton("9") { expression = ExpressionEvaluator.appendDigit(expression, digit: "9") }
                actionButton(systemName: "delete.left") {
                    expression = ExpressionEvaluator.backspace(expression)
                }
            }
            HStack(spacing: 8) {
                keyButton("4") { expression = ExpressionEvaluator.appendDigit(expression, digit: "4") }
                keyButton("5") { expression = ExpressionEvaluator.appendDigit(expression, digit: "5") }
                keyButton("6") { expression = ExpressionEvaluator.appendDigit(expression, digit: "6") }
                keyButton("+") { expression = ExpressionEvaluator.appendOperator(expression, op: "+") }
            }
            HStack(spacing: 8) {
                keyButton("1") { expression = ExpressionEvaluator.appendDigit(expression, digit: "1") }
                keyButton("2") { expression = ExpressionEvaluator.appendDigit(expression, digit: "2") }
                keyButton("3") { expression = ExpressionEvaluator.appendDigit(expression, digit: "3") }
                keyButton("-") { expression = ExpressionEvaluator.appendOperator(expression, op: "-") }
            }
            HStack(spacing: 8) {
                keyButton(".") { expression = ExpressionEvaluator.appendDecimalPoint(expression) }
                keyButton("0") { expression = ExpressionEvaluator.appendDigit(expression, digit: "0") }
                Button(action: onSaveAndContinue) {
                    Text("再记一笔")
                        .font(.subheadline.weight(.medium))
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(Color(.secondarySystemFill))
                        .foregroundStyle(.primary)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                }
                Button {
                    if hasOperator {
                        expression = ExpressionEvaluator.evaluateToDisplayString(expression)
                    } else {
                        onSave()
                    }
                } label: {
                    Text(hasOperator ? "=" : "保存")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(accentColor)
                        .foregroundStyle(.white)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(.ultraThinMaterial)
    }

    private func keyButton(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.title3.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Color(.systemBackground))
                .foregroundStyle(.primary)
                .clipShape(RoundedRectangle(cornerRadius: 12))
        }
    }

    private func actionButton(systemName: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.title3)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Color(.secondarySystemFill))
                .foregroundStyle(.primary)
                .clipShape(RoundedRectangle(cornerRadius: 12))
        }
    }
}
