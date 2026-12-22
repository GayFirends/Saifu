import SwiftUI
import SaifuCore

struct CurrencyManagementView: View {
    @Environment(SaifuAppState.self) private var appState

    @State private var calcAmountText: String = "100"
    @State private var fromCode: String = "USD"
    @State private var toCode: String = "CNY"

    @State private var editingRate: CurrencyRate?
    @State private var showingAddSheet = false
    @State private var showingResetConfirm = false
    @State private var errorMessage: String?
    @State private var fxStatusMessage: String?
    @State private var fxStatusIsError: Bool = false

    private static let refreshTimeFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm"
        return df
    }()

    private var convertedPreviewCents: Int64 {
        let cents = MoneyFormatter.parseYuanToCents(calcAmountText) ?? 0
        return CurrencyConverter.convertCents(
            amountCents: cents,
            fromCurrency: fromCode,
            toCurrency: toCode,
            rates: appState.currencyRateMap
        )
    }

    private var unitCrossRate: Double {
        let f = CurrencyConverter.rateToCny(currencyCode: fromCode, rates: appState.currencyRateMap)
        let t = CurrencyConverter.rateToCny(currencyCode: toCode, rates: appState.currencyRateMap)
        guard t > 0 else { return 1.0 }
        return f / t
    }

    var body: some View {
        @Bindable var state = appState

        List {
            Section {
                Button {
                    refreshRatesNow()
                } label: {
                    HStack {
                        Label(appState.strings.refreshFxNow, systemImage: "arrow.triangle.2.circlepath")
                            .fontWeight(.semibold)
                        Spacer()
                        if appState.isRefreshingExchangeRates {
                            ProgressView()
                                .controlSize(.small)
                        }
                    }
                }
                .disabled(appState.isRefreshingExchangeRates)

                Toggle(appState.strings.autoRefreshFxTitle, isOn: $state.autoRefreshExchangeRates)

                if let ts = appState.lastExchangeRateRefreshEpochMs {
                    LabeledContent("上次在线同步") {
                        Text(Self.refreshTimeFormatter.string(from: Date(timeIntervalSince1970: Double(ts) / 1000.0)))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }

                if let msg = fxStatusMessage {
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: fxStatusIsError ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                            .foregroundStyle(fxStatusIsError ? SaifuTheme.expenseColor : SaifuTheme.incomeColor)
                        Text(msg)
                            .font(.caption)
                            .foregroundStyle(fxStatusIsError ? SaifuTheme.expenseColor : .secondary)
                    }
                }
            } header: {
                Text(appState.strings.onlineFxTitle)
            } footer: {
                Text("免 API Key 免费实时汇率（主源 ExchangeRate-API，自动容灾回退 Frankfurter / ECB），仅在点击刷新或启用每日自动刷新时发起一次只读查询。")
            }

            Section("快捷汇率换算器") {
                VStack(spacing: 12) {
                    HStack(spacing: 10) {
                        Picker("原币种", selection: $fromCode) {
                            ForEach(appState.currencyRates) { rate in
                                Text("\(rate.currencyCode) \(rate.displayName)").tag(rate.currencyCode)
                            }
                        }
                        .labelsHidden()
                        .pickerStyle(.menu)

                        Button {
                            let tmp = fromCode
                            fromCode = toCode
                            toCode = tmp
                        } label: {
                            Image(systemName: "arrow.left.arrow.right.circle.fill")
                                .font(.title3)
                                .foregroundStyle(SaifuTheme.brandPrimary)
                        }
                        .buttonStyle(.plain)

                        Picker("目标币种", selection: $toCode) {
                            ForEach(appState.currencyRates) { rate in
                                Text("\(rate.currencyCode) \(rate.displayName)").tag(rate.currencyCode)
                            }
                        }
                        .labelsHidden()
                        .pickerStyle(.menu)

                        Spacer()
                    }

                    HStack(alignment: .firstTextBaseline) {
                        Text(CurrencyConverter.symbol(for: fromCode, rates: appState.currencyRateMap))
                            .font(.headline)
                            .foregroundStyle(.secondary)
                        TextField("输入金额", text: $calcAmountText)
                            .font(.title3.weight(.semibold).monospacedDigit())
                            .saifuDecimalKeyboard()
                        Spacer()
                        Text("≈ \(CurrencyConverter.formatCents(convertedPreviewCents, currencyCode: toCode, rates: appState.currencyRateMap))")
                            .font(.title3.weight(.bold).monospacedDigit())
                            .foregroundStyle(SaifuTheme.brandPrimary)
                    }

                    HStack {
                        Text(String(format: "参考汇率：1 %@ = %.4f %@", fromCode, unitCrossRate, toCode))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Spacer()
                    }
                }
                .padding(.vertical, 4)
            }

            Section {
                ForEach(appState.currencyRates) { rate in
                    rateRow(rate)
                }
            } header: {
                Text("汇率表（相对人民币 CNY）")
            } footer: {
                Text("所有跨币种资产净值、收支汇总、预算进度与统计图表均基于此处汇率自动折算为当前账本的基准币种（\(appState.baseCurrencyCode)）。")
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("多币种与汇率")
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItemGroup(placement: .primaryAction) {
                Button {
                    showingAddSheet = true
                } label: {
                    Label("新增币种", systemImage: "plus")
                }
                Menu {
                    Button(role: .destructive) {
                        showingResetConfirm = true
                    } label: {
                        Label("恢复默认汇率表", systemImage: "arrow.counterclockwise")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
            }
        }
        .sheet(isPresented: $showingAddSheet) {
            CurrencyRateEditorSheet(existing: nil)
                .environment(appState)
        }
        .sheet(item: $editingRate) { rate in
            CurrencyRateEditorSheet(existing: rate)
                .environment(appState)
        }
        .confirmationDialog("恢复默认汇率表？", isPresented: $showingResetConfirm, titleVisibility: .visible) {
            Button("恢复默认（11 种常用货币）", role: .destructive) {
                appState.resetDefaultCurrencyRates()
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("这会将内置货币汇率恢复为预设参考值，自定义币种将被移除。")
        }
        .alert("操作提示", isPresented: Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )) {
            Button("确定", role: .cancel) {}
        } message: {
            Text(errorMessage ?? "")
        }
        .onAppear {
            if !appState.currencyRates.contains(where: { $0.currencyCode == fromCode }) {
                fromCode = appState.currencyRates.first(where: { $0.currencyCode != "CNY" })?.currencyCode ?? "CNY"
            }
            if !appState.currencyRates.contains(where: { $0.currencyCode == toCode }) {
                toCode = "CNY"
            }
        }
    }

    private func refreshRatesNow() {
        fxStatusMessage = nil
        fxStatusIsError = false
        Task {
            do {
                let res = try await appState.refreshOnlineExchangeRates()
                let datePart = res.sourceDate.map { " · 基准日 \($0)" } ?? ""
                await MainActor.run {
                    fxStatusMessage = "已通过 \(res.providerName) 更新 \(res.updatedCount) 种实时汇率\(datePart)"
                    fxStatusIsError = false
                }
            } catch {
                await MainActor.run {
                    fxStatusMessage = error.localizedDescription
                    fxStatusIsError = true
                }
            }
        }
    }

    @ViewBuilder
    private func rateRow(_ rate: CurrencyRate) -> some View {
        let isBase = rate.currencyCode.uppercased() == CurrencyConverter.defaultCurrency
        Button {
            if !isBase {
                editingRate = rate
            }
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(isBase ? SaifuTheme.brandPrimary.opacity(0.16) : SaifuTheme.controlFill)
                        .frame(width: 36, height: 36)
                    Text(rate.symbol)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(isBase ? SaifuTheme.brandPrimary : .primary)
                        .minimumScaleFactor(0.6)
                        .lineLimit(1)
                }

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(rate.currencyCode)
                            .font(.body.weight(.semibold))
                            .foregroundStyle(.primary)
                        Text(rate.displayName)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    if isBase {
                        Text("基准锚定货币")
                            .font(.caption)
                            .foregroundStyle(SaifuTheme.brandPrimary)
                    } else {
                        Text(String(format: "1 %@ = %.4f CNY", rate.currencyCode, rate.rateToCny))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }

                Spacer()

                if !isBase {
                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.tertiary)
                }
            }
            .padding(.vertical, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            if !isBase {
                Button(role: .destructive) {
                    do {
                        try appState.deleteCurrencyRate(code: rate.currencyCode)
                    } catch {
                        errorMessage = error.localizedDescription
                    }
                } label: {
                    Label("删除", systemImage: "trash")
                }
            }
        }
    }
}

private struct CurrencyRateEditorSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let existing: CurrencyRate?

    @State private var code: String = ""
    @State private var displayName: String = ""
    @State private var symbol: String = ""
    @State private var rateText: String = ""
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("货币信息") {
                    TextField("ISO 代码（如 THB、CHF）", text: $code)
                        .disabled(existing != nil)
                    TextField("中文名称（如 泰铢）", text: $displayName)
                    TextField("货币符号（如 ฿）", text: $symbol)
                }

                Section {
                    HStack {
                        Text("1 \(code.isEmpty ? "外币" : code.uppercased()) =")
                            .foregroundStyle(.secondary)
                        TextField("例如 7.25", text: $rateText)
                            .saifuDecimalKeyboard()
                            .multilineTextAlignment(.trailing)
                        Text("CNY")
                            .foregroundStyle(.secondary)
                    }
                } header: {
                    Text("兑换人民币汇率")
                } footer: {
                    Text("支持最多 6 位小数，例如日元可填 0.0480。")
                }

                if let err = errorMessage {
                    Section {
                        Text(err)
                            .font(.footnote)
                            .foregroundStyle(SaifuTheme.expenseColor)
                    }
                }
            }
            .formStyle(.grouped)
            .navigationTitle(existing == nil ? "新增币种" : "编辑 \(existing!.currencyCode) 汇率")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save() }
                }
            }
            .onAppear {
                if let e = existing {
                    code = e.currencyCode
                    displayName = e.displayName
                    symbol = e.symbol
                    rateText = String(format: "%.4f", e.rateToCny)
                }
            }
        }
        .saifuMacSheetFrame(width: 420, height: 420)
    }

    private func save() {
        guard let rateVal = Double(rateText.trimmingCharacters(in: .whitespacesAndNewlines)), rateVal > 0 else {
            errorMessage = "请输入大于 0 的有效汇率数值"
            return
        }
        let rate = CurrencyRate(
            currencyCode: code,
            displayName: displayName,
            symbol: symbol,
            rateToCny: rateVal
        )
        do {
            _ = try appState.saveCurrencyRate(rate)
            dismiss()
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
