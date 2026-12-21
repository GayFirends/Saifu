import SwiftUI
import SaifuCore

struct CalculatorKeypadView: View {
    @Binding var expression: String
    let accentColor: Color
    let onSaveAndContinue: () -> Void
    let onSave: () -> Void

    @State private var hapticTick: Int = 0

    private var hasOperator: Bool {
        ExpressionEvaluator.hasPendingOperator(expression)
    }

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                keyButton("7") { appendDigit("7") }
                keyButton("8") { appendDigit("8") }
                keyButton("9") { appendDigit("9") }
                symbolButton("delete.left", accessibilityLabel: "退格") {
                    expression = ExpressionEvaluator.backspace(expression)
                    hapticTick += 1
                }
            }
            HStack(spacing: 8) {
                keyButton("4") { appendDigit("4") }
                keyButton("5") { appendDigit("5") }
                keyButton("6") { appendDigit("6") }
                operatorButton("+") {
                    expression = ExpressionEvaluator.appendOperator(expression, op: "+")
                    hapticTick += 1
                }
            }
            HStack(spacing: 8) {
                keyButton("1") { appendDigit("1") }
                keyButton("2") { appendDigit("2") }
                keyButton("3") { appendDigit("3") }
                operatorButton("−") {
                    expression = ExpressionEvaluator.appendOperator(expression, op: "-")
                    hapticTick += 1
                }
            }
            HStack(spacing: 8) {
                keyButton(".") {
                    expression = ExpressionEvaluator.appendDecimalPoint(expression)
                    hapticTick += 1
                }
                keyButton("0") { appendDigit("0") }
                Button {
                    hapticTick += 1
                    onSaveAndContinue()
                } label: {
                    Text("再记一笔")
                        .font(.subheadline.weight(.medium))
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .background(SaifuTheme.controlFill)
                        .foregroundStyle(.primary)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)

                Button {
                    hapticTick += 1
                    if hasOperator {
                        expression = ExpressionEvaluator.evaluateToDisplayString(expression)
                    } else {
                        onSave()
                    }
                } label: {
                    Text(hasOperator ? "=" : "保存")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .background(accentColor)
                        .foregroundStyle(.white)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(.regularMaterial)
        .overlay(alignment: .top) {
            Divider()
        }
        .sensoryFeedback(.impact(flexibility: .soft, intensity: 0.6), trigger: hapticTick)
    }

    private func appendDigit(_ ch: Character) {
        expression = ExpressionEvaluator.appendDigit(expression, digit: ch)
        hapticTick += 1
    }

    private func keyButton(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.title3.weight(.medium).monospacedDigit())
                .frame(maxWidth: .infinity, minHeight: 46)
                .background(SaifuTheme.elevatedSurface)
                .foregroundStyle(.primary)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .strokeBorder(SaifuTheme.separatorColor.opacity(0.35), lineWidth: 0.5)
                )
        }
        .buttonStyle(.plain)
    }

    private func operatorButton(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.title3.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 46)
                .background(SaifuTheme.controlFill)
                .foregroundStyle(.primary)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func symbolButton(_ systemName: String, accessibilityLabel: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.body.weight(.medium))
                .frame(maxWidth: .infinity, minHeight: 46)
                .background(SaifuTheme.controlFill)
                .foregroundStyle(.primary)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(accessibilityLabel)
    }
}
