import SwiftUI
import AppIntents
import SaifuCore

struct ShortcutsGuideView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.openURL) private var openURL

    @State private var phraseInput: String = ""
    @State private var previewResult: QuickParsedTransaction?
    @State private var feedbackMessage: String?

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    TextField("如：昨天午饭 35 微信 #出差 / 星巴克 $5.8 信用卡 / 从储蓄卡转到微信 2000", text: $phraseInput)
                        .textFieldStyle(.roundedBorder)
                        .onChange(of: phraseInput) { _, newValue in
                            previewResult = QuickBookkeepingParser.parseQuickPhrase(
                                phrase: newValue,
                                categories: appState.allCategories,
                                accounts: appState.accounts,
                                tags: appState.tags,
                                currencyRates: appState.currencyRates
                            )
                        }

                    if let parsed = previewResult {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    let typeTitle: String = {
                                        switch parsed.type {
                                        case .income: return "收入"
                                        case .transfer: return "转账"
                                        case .refund: return "退款"
                                        case .expense: return "支出"
                                        }
                                    }()
                                    let detailLine = parsed.type == .transfer
                                        ? "\(typeTitle) · \(parsed.suggestedAccountName) → \(parsed.suggestedToAccountName)"
                                        : "\(typeTitle) · \(parsed.suggestedCategoryName) · \(parsed.suggestedAccountName)"
                                    Text(detailLine)
                                        .font(.subheadline.weight(.medium))
                                    Text("备注：\(parsed.note)")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                let amtColor: Color = parsed.type == .income ? SaifuTheme.incomeColor : (parsed.type == .transfer ? SaifuTheme.transferColor : SaifuTheme.expenseColor)
                                Text(appState.formatCents(parsed.amountCents, currencyCode: parsed.currencyCode))
                                    .font(.headline.monospacedDigit())
                                    .foregroundStyle(amtColor)
                            }

                            if !parsed.suggestedTagNames.isEmpty || (parsed.installmentPeriods ?? 0) >= 2 {
                                HStack(spacing: 6) {
                                    ForEach(parsed.suggestedTagNames, id: \.self) { tagName in
                                        Text("#\(tagName)")
                                            .font(.caption2.weight(.medium))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(SaifuTheme.brandPrimary.opacity(0.14), in: Capsule())
                                            .foregroundStyle(SaifuTheme.brandPrimary)
                                    }
                                    if let periods = parsed.installmentPeriods, periods >= 2 {
                                        Text("分 \(periods) 期")
                                            .font(.caption2.weight(.medium))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(SaifuTheme.warningColor.opacity(0.16), in: Capsule())
                                            .foregroundStyle(SaifuTheme.warningColor)
                                    }
                                }
                            }
                        }
                        .padding(10)
                        .background(Color.secondary.opacity(0.08), in: RoundedRectangle(cornerRadius: 10))

                        Button {
                            saveParsedPhrase(parsed)
                        } label: {
                            Label("立即入账到「\(appState.activeLedger.name)」", systemImage: "checkmark.circle.fill")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                    }

                    if let feedback = feedbackMessage {
                        Text(feedback)
                            .font(.caption)
                            .foregroundStyle(SaifuTheme.incomeColor)
                    }
                }
                .padding(.vertical, 4)
            } header: {
                Text("一句话快记（本地解析体验）")
            } footer: {
                Text("与 Siri / 快捷指令共享同一套本地解析引擎，完全离线运行，不上传任何消费内容。")
            }

            Section("系统快捷指令入口") {
#if os(iOS)
                ShortcutsLink()
                    .shortcutsLinkStyle(.automatic)
#else
                Button {
                    if let url = URL(string: "shortcuts://") {
                        openURL(url)
                    }
                } label: {
                    Label("打开「快捷指令」App", systemImage: "square.stack.3d.up.fill")
                }
                Text("在 macOS 快捷指令或聚焦搜索（Spotlight）中搜索「财簿」即可直接触发已注册的 App Intents。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
#endif
            }

            Section("已注册的 App Intents 动作") {
                intentRow(
                    icon: "text.bubble.fill",
                    title: "一句话记账",
                    subtitle: "Siri 说「用财簿一句话记账」，或传入自然语言文本自动解析分类与账户。"
                )
                intentRow(
                    icon: "plus.circle.fill",
                    title: "快速记一笔",
                    subtitle: "支持结构化传入金额、商户备注与账户，完美配合「快捷指令 → 自动化 → 钱包交易（Apple Pay）」实现刷卡自动入账。"
                )
                intentRow(
                    icon: "chart.pie.fill",
                    title: "查询本月收支",
                    subtitle: "Siri 说「用财簿查本月收支」，即时播报当前账本支出、收入与结余。"
                )
            }

            Section("推荐自动化玩法") {
                Label {
                    Text("iPhone 轻点背面 / 操作按钮：在「系统设置 → 辅助功能 / 操作按钮」中绑定「一句话记账」快捷指令，随时一键弹窗记账。")
                        .font(.subheadline)
                } icon: {
                    Image(systemName: "iphone.radiowaves.left.and.right")
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }

                Label {
                    Text("Apple Pay 自动记账：在「快捷指令 → 自动化 → 交易」中，添加动作「财簿 · 快速记一笔」，将「金额」和「商户」变量直接拖入参数即可。")
                        .font(.subheadline)
                } icon: {
                    Image(systemName: "creditcard.and.123")
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }

                Label {
                    Text("macOS 聚焦搜索 / 菜单栏：在 Spotlight 搜索「一句话记账」或将其固定至 macOS 快捷指令菜单栏，键盘敲完即入账。")
                        .font(.subheadline)
                } icon: {
                    Image(systemName: "desktopcomputer")
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("快捷指令与 Siri")
        .saifuInlineNavigationTitle()
    }

    private func intentRow(icon: String, title: String, subtitle: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon)
                .font(.title3)
                .foregroundStyle(SaifuTheme.brandPrimary)
                .frame(width: 28)
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.headline)
                Text(subtitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 2)
    }

    private func saveParsedPhrase(_ parsed: QuickParsedTransaction) {
        do {
            let msg = try appState.quickSaveParsed(
                parsed,
                createInstallmentPlan: (parsed.installmentPeriods ?? 0) >= 2
            )
            feedbackMessage = msg
            phraseInput = ""
            previewResult = nil
        } catch {
            feedbackMessage = "入账失败：\(error.localizedDescription)"
        }
    }
}
