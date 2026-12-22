import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import SaifuCore

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

/// Hand-off payload when the user taps "填入表单微调" from Voice/NLP or Receipt OCR.
struct SmartCapturePrefill: Equatable {
    let parsed: QuickParsedTransaction
    let overrideAmountCents: Int64?
    let attachmentPath: String?

    var effectiveAmountCents: Int64 {
        overrideAmountCents ?? parsed.amountCents
    }
}

// MARK: - 1. Voice & Natural-Language Quick Input Sheet

struct VoiceQuickInputSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    var onFillForm: ((SmartCapturePrefill) -> Void)? = nil
    var onSaved: ((String) -> Void)? = nil

    @State private var speechService = SpeechRecognitionService()
    @State private var inputText: String = ""
    @State private var createInstallmentPlan: Bool = true
    @State private var errorMessage: String?

    private let examplePhrases: [String] = [
        "昨天午饭 35 微信 #出差",
        "星巴克 $5.8 信用卡",
        "从储蓄卡转到微信 2000",
        "买电脑 6000 分12期 每期手续费15"
    ]

    private var parsedResult: QuickParsedTransaction? {
        let trimmed = inputText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        return QuickBookkeepingParser.parseQuickPhrase(
            phrase: trimmed,
            categories: appState.allCategories,
            accounts: appState.accounts,
            source: speechService.isRecording ? .voiceInput : .manualText,
            tags: appState.tags,
            currencyRates: appState.currencyRates
        )
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    // Microphone Hero Control
                    VStack(spacing: 10) {
                        Button {
                            speechService.toggleRecording()
                        } label: {
                            ZStack {
                                Circle()
                                    .fill(speechService.isRecording ? SaifuTheme.expenseColor.opacity(0.16) : SaifuTheme.brandPrimary.opacity(0.14))
                                    .frame(width: 80, height: 80)
                                Circle()
                                    .fill(speechService.isRecording ? SaifuTheme.expenseColor : SaifuTheme.brandPrimary)
                                    .frame(width: 60, height: 60)
                                Image(systemName: speechService.isRecording ? "stop.fill" : "mic.fill")
                                    .font(.title2.weight(.semibold))
                                    .foregroundStyle(.white)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(speechService.isRecording ? "停止录音" : "开始语音记账")

                        Text(speechService.isRecording
                             ? (speechService.statusHint.isEmpty ? "正在聆听，轻点停止…" : speechService.statusHint)
                             : "轻点麦克风说话，或直接输入自然语言记账")
                            .font(.caption)
                            .foregroundStyle(speechService.isRecording ? SaifuTheme.expenseColor : .secondary)

                        if let speechErr = speechService.errorMessage {
                            Text(speechErr)
                                .font(.caption)
                                .foregroundStyle(SaifuTheme.warningColor)
                                .multilineTextAlignment(.center)
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)

                    // Editable Phrase Field
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("记账文本（支持多币种、相对日期、转账、分期、#标签）")
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                            if !inputText.isEmpty {
                                Button("清空") {
                                    inputText = ""
                                    speechService.transcript = ""
                                }
                                .font(.caption)
                                .buttonStyle(.plain)
                                .foregroundStyle(SaifuTheme.brandPrimary)
                            }
                        }

                        TextField("例：昨天星巴克 $5.8 信用卡 #出差", text: $inputText, axis: .vertical)
                            .lineLimit(2...4)
                            .textFieldStyle(.plain)
                            .padding(12)
                            .background(SaifuTheme.cardSurface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(SaifuTheme.separatorColor.opacity(0.6), lineWidth: 0.8)
                            )

                        // Quick Example Chips
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(examplePhrases, id: \.self) { sample in
                                    Button {
                                        speechService.stopRecording()
                                        inputText = sample
                                    } label: {
                                        Text(sample)
                                            .font(.caption)
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 6)
                                            .background(SaifuTheme.controlFill, in: Capsule())
                                            .foregroundStyle(.primary)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }

                    // Live Parsed Preview Card
                    if let parsed = parsedResult {
                        parsedPreviewCard(parsed)
                    } else if !inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        HStack(spacing: 8) {
                            Image(systemName: "info.circle")
                                .foregroundStyle(.secondary)
                            Text("暂未识别到有效金额，请包含数字金额（如：午饭 35 微信）")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(SaifuTheme.cardSurface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if let errorMessage {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundStyle(SaifuTheme.expenseColor)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(16)
            }
            .background(SaifuTheme.windowBackground)
            .navigationTitle("语音 / 自然语言快记")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") {
                        speechService.stopRecording()
                        dismiss()
                    }
                }
            }
            .onChange(of: speechService.transcript) { _, newTranscript in
                if !newTranscript.isEmpty {
                    inputText = newTranscript
                }
            }
            .onDisappear {
                speechService.stopRecording()
            }
        }
        .saifuMacSheetFrame(width: 480, height: 600)
    }

    @ViewBuilder
    private func parsedPreviewCard(_ parsed: QuickParsedTransaction) -> some View {
        let typeMeta = badgeInfo(for: parsed.type)
        let formattedAmount = appState.formatCents(parsed.amountCents, currencyCode: parsed.currencyCode)
        let dateText: String = {
            let ms = parsed.occurredAtEpochMs ?? Int64(Date().timeIntervalSince1970 * 1000)
            let d = Date(timeIntervalSince1970: Double(ms) / 1000.0)
            let fmt = DateFormatter()
            fmt.dateFormat = "yyyy-MM-dd HH:mm"
            return fmt.string(from: d)
        }()

        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                Text(typeMeta.label)
                    .font(.caption.weight(.bold))
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(typeMeta.color.opacity(0.16), in: Capsule())
                    .foregroundStyle(typeMeta.color)

                Text(parsed.currencyCode)
                    .font(.caption2.weight(.semibold))
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(SaifuTheme.controlFill, in: Capsule())
                    .foregroundStyle(.secondary)

                Spacer()

                Text("置信度 \(Int((parsed.confidence * 100).rounded()))%")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
            }

            HStack(alignment: .firstTextBaseline) {
                Text(formattedAmount)
                    .font(.system(size: 30, weight: .bold, design: .rounded).monospacedDigit())
                    .foregroundStyle(typeMeta.color)
                Spacer()
                if parsed.currencyCode.uppercased() != appState.baseCurrencyCode.uppercased() {
                    let converted = appState.convertToBaseCents(parsed.amountCents, fromCurrency: parsed.currencyCode)
                    Text("≈ \(appState.formatBaseCents(converted))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }

            Divider()

            VStack(alignment: .leading, spacing: 6) {
                if parsed.type == .transfer {
                    previewRow(icon: "arrow.left.arrow.right", title: "账户", value: "\(parsed.suggestedAccountName) → \(parsed.suggestedToAccountName)")
                } else {
                    previewRow(icon: "folder", title: "分类", value: parsed.suggestedCategoryName)
                    previewRow(icon: "creditcard", title: "账户", value: parsed.suggestedAccountName.isEmpty ? (appState.accounts.first?.name ?? "默认账户") : parsed.suggestedAccountName)
                }
                previewRow(icon: "calendar", title: "时间", value: dateText)
                previewRow(icon: "text.alignleft", title: "备注", value: parsed.note)
            }

            if !parsed.suggestedTagNames.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(parsed.suggestedTagNames, id: \.self) { tagName in
                            Text("#\(tagName)")
                                .font(.caption2.weight(.medium))
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(SaifuTheme.brandPrimary.opacity(0.14), in: Capsule())
                                .foregroundStyle(SaifuTheme.brandPrimary)
                        }
                    }
                }
            }

            if let periods = parsed.installmentPeriods, periods >= 2 {
                Divider()
                Toggle(isOn: $createInstallmentPlan) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("同步创建 \(periods) 期信用卡分期计划")
                            .font(.subheadline.weight(.medium))
                        if parsed.installmentFeePerPeriodCents > 0 {
                            Text("每期手续费 \(appState.formatCents(parsed.installmentFeePerPeriodCents, currencyCode: parsed.currencyCode))")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }

            HStack(spacing: 10) {
                if let onFillForm {
                    Button {
                        speechService.stopRecording()
                        onFillForm(SmartCapturePrefill(parsed: parsed, overrideAmountCents: nil, attachmentPath: nil))
                        dismiss()
                    } label: {
                        Text("填入表单微调")
                            .font(.subheadline.weight(.medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.bordered)
                }

                Button {
                    speechService.stopRecording()
                    do {
                        let msg = try appState.quickSaveParsed(
                            parsed,
                            overrideAmountCents: nil,
                            attachmentPath: nil,
                            createInstallmentPlan: createInstallmentPlan && (parsed.installmentPeriods ?? 0) >= 2
                        )
                        onSaved?(msg)
                        dismiss()
                    } catch {
                        errorMessage = error.localizedDescription
                    }
                } label: {
                    Label("一键入账", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.borderedProminent)
            }
            .padding(.top, 4)
        }
        .padding(14)
        .background(SaifuTheme.cardSurface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func previewRow(icon: String, title: String, value: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon)
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(width: 16)
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            Spacer()
            Text(value)
                .font(.subheadline.weight(.medium))
                .lineLimit(1)
        }
    }

    private func badgeInfo(for type: TransactionType) -> (label: String, color: Color) {
        switch type {
        case .expense: return ("支出", SaifuTheme.expenseColor)
        case .income: return ("收入", SaifuTheme.incomeColor)
        case .transfer: return ("转账", SaifuTheme.transferColor)
        case .refund: return ("退款", SaifuTheme.incomeColor)
        }
    }
}

// MARK: - 2. On-Device Apple Vision Receipt OCR Sheet

struct ReceiptOcrSheet: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    var onFillForm: ((SmartCapturePrefill) -> Void)? = nil
    var onSaved: ((String) -> Void)? = nil

    @State private var pickedPhotoItem: PhotosPickerItem?
    @State private var showingFileImporter: Bool = false
    @State private var showingCamera: Bool = false
    @State private var selectedImageData: Data?
    @State private var isProcessing: Bool = false
    @State private var ocrResult: ReceiptOcrResult?
    @State private var selectedAmountCents: Int64?
    @State private var attachReceiptImage: Bool = true
    @State private var showRawText: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    // Input Action Buttons
                    VStack(spacing: 10) {
                        HStack(spacing: 10) {
                            #if os(iOS)
                            if UIImagePickerController.isSourceTypeAvailable(.camera) {
                                Button {
                                    showingCamera = true
                                } label: {
                                    Label("拍照识别", systemImage: "camera.fill")
                                        .font(.subheadline.weight(.semibold))
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 8)
                                }
                                .buttonStyle(.borderedProminent)
                            }
                            #endif

                            PhotosPicker(selection: $pickedPhotoItem, matching: .images) {
                                Label("从相册选择", systemImage: "photo.on.rectangle.angled")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                            }
                            .buttonStyle(.borderedProminent)

                            Button {
                                showingFileImporter = true
                            } label: {
                                Label("图片文件", systemImage: "folder")
                                    .font(.subheadline.weight(.medium))
                                    .padding(.vertical, 8)
                                    .padding(.horizontal, 4)
                            }
                            .buttonStyle(.bordered)
                        }

                        Text("基于 Apple Vision 本地离线识别购物小票、微信/支付宝付款截图与电子发票，全程不上传云端。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }

                    // Selected Image Preview
                    if let data = selectedImageData, let preview = makeSwiftUIImage(from: data) {
                        preview
                            .resizable()
                            .scaledToFit()
                            .frame(maxHeight: 200)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(SaifuTheme.separatorColor.opacity(0.6), lineWidth: 0.8)
                            )
                    }

                    if isProcessing {
                        HStack(spacing: 10) {
                            ProgressView()
                            Text("Apple Vision 本地识别中…")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(18)
                        .background(SaifuTheme.cardSurface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if let errorMessage {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundStyle(SaifuTheme.warningColor)
                            Text(errorMessage)
                                .font(.caption)
                                .foregroundStyle(.primary)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(SaifuTheme.warningColor.opacity(0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if let result = ocrResult {
                        ocrResultCard(result)
                    } else if selectedImageData == nil && !isProcessing {
                        ContentUnavailableView {
                            Label("扫描小票或付款截图", systemImage: "doc.viewfinder")
                        } description: {
                            Text("自动提取实付金额、商户名称、消费时间、商品明细与分类建议。")
                        }
                        .padding(.vertical, 20)
                    }
                }
                .padding(16)
            }
            .background(SaifuTheme.windowBackground)
            .navigationTitle("小票 / 截图 OCR 识别")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
            .onChange(of: pickedPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    if let data = try? await newItem.loadTransferable(type: Data.self) {
                        await runOcr(on: data)
                    } else {
                        errorMessage = "无法读取所选照片，请重试。"
                    }
                    pickedPhotoItem = nil
                }
            }
            .fileImporter(
                isPresented: $showingFileImporter,
                allowedContentTypes: [.image],
                allowsMultipleSelection: false
            ) { outcome in
                switch outcome {
                case .success(let urls):
                    guard let url = urls.first else { return }
                    let accessing = url.startAccessingSecurityScopedResource()
                    defer { if accessing { url.stopAccessingSecurityScopedResource() } }
                    if let data = try? Data(contentsOf: url) {
                        Task { await runOcr(on: data) }
                    } else {
                        errorMessage = "无法读取该图片文件。"
                    }
                case .failure(let err):
                    errorMessage = err.localizedDescription
                }
            }
            #if os(iOS)
            .sheet(isPresented: $showingCamera) {
                ReceiptCameraPicker { imageData in
                    if let imageData {
                        Task { await runOcr(on: imageData) }
                    }
                }
                .ignoresSafeArea()
            }
            #endif
        }
        .saifuMacSheetFrame(width: 500, height: 660)
    }

    @ViewBuilder
    private func ocrResultCard(_ result: ReceiptOcrResult) -> some View {
        let parsed = result.parsed
        let effectiveAmount = selectedAmountCents ?? parsed.amountCents
        let typeColor: Color = parsed.type == .income || parsed.type == .refund
            ? SaifuTheme.incomeColor
            : SaifuTheme.expenseColor
        let dateText: String = {
            let ms = result.occurredAtEpochMs ?? parsed.occurredAtEpochMs ?? Int64(Date().timeIntervalSince1970 * 1000)
            let d = Date(timeIntervalSince1970: Double(ms) / 1000.0)
            let fmt = DateFormatter()
            fmt.dateFormat = "yyyy-MM-dd HH:mm"
            return fmt.string(from: d)
        }()

        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("识别结果", systemImage: "sparkles")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(SaifuTheme.brandPrimary)
                Spacer()
                Text("\(parsed.currencyCode) · 置信度 \(Int((result.confidence * 100).rounded()))%")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
            }

            Text(appState.formatCents(effectiveAmount, currencyCode: parsed.currencyCode))
                .font(.system(size: 30, weight: .bold, design: .rounded).monospacedDigit())
                .foregroundStyle(typeColor)

            // Candidate amount chips when multiple totals exist on the receipt
            if result.candidateAmountsCents.count > 1 {
                VStack(alignment: .leading, spacing: 6) {
                    Text("备选金额（若识别有误可点选切换）")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(result.candidateAmountsCents, id: \.self) { cand in
                                let isChosen = cand == effectiveAmount
                                Button {
                                    selectedAmountCents = cand
                                } label: {
                                    Text(appState.formatCents(cand, currencyCode: parsed.currencyCode))
                                        .font(.caption.weight(.semibold).monospacedDigit())
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(isChosen ? SaifuTheme.brandPrimary : SaifuTheme.controlFill, in: Capsule())
                                        .foregroundStyle(isChosen ? .white : .primary)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
            }

            Divider()

            VStack(alignment: .leading, spacing: 6) {
                infoRow(title: "商户 / 备注", value: result.merchant.isEmpty ? parsed.note : result.merchant)
                infoRow(title: "建议分类", value: parsed.suggestedCategoryName)
                infoRow(title: "建议账户", value: parsed.suggestedAccountName.isEmpty ? (appState.accounts.first?.name ?? "默认账户") : parsed.suggestedAccountName)
                infoRow(title: "识别时间", value: dateText)
            }

            if !result.lineItems.isEmpty {
                Divider()
                VStack(alignment: .leading, spacing: 4) {
                    Text("小票明细（\(result.lineItems.count) 项）")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                    ForEach(result.lineItems.prefix(6)) { item in
                        HStack {
                            Text(item.name)
                                .font(.caption)
                                .lineLimit(1)
                            Spacer()
                            Text(appState.formatCents(item.amountCents, currencyCode: parsed.currencyCode))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }

            Divider()

            Toggle(isOn: $attachReceiptImage) {
                Label("保存此小票图片为凭证附件", systemImage: "paperclip")
                    .font(.subheadline)
            }

            DisclosureGroup("查看识别原文", isExpanded: $showRawText) {
                Text(result.rawText)
                    .font(.caption2.monospaced())
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.top, 4)
            }
            .font(.caption)

            HStack(spacing: 10) {
                if let onFillForm {
                    Button {
                        let savedPath = attachReceiptImage ? selectedImageData.flatMap { AttachmentStorage.saveImageData($0) } : nil
                        onFillForm(SmartCapturePrefill(
                            parsed: parsed,
                            overrideAmountCents: effectiveAmount,
                            attachmentPath: savedPath
                        ))
                        dismiss()
                    } label: {
                        Text("填入表单微调")
                            .font(.subheadline.weight(.medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.bordered)
                }

                Button {
                    let savedPath = attachReceiptImage ? selectedImageData.flatMap { AttachmentStorage.saveImageData($0) } : nil
                    do {
                        let msg = try appState.quickSaveParsed(
                            parsed,
                            overrideAmountCents: effectiveAmount,
                            attachmentPath: savedPath,
                            createInstallmentPlan: false
                        )
                        onSaved?(msg)
                        dismiss()
                    } catch {
                        errorMessage = error.localizedDescription
                    }
                } label: {
                    Label("一键入账", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.borderedProminent)
            }
            .padding(.top, 4)
        }
        .padding(14)
        .background(SaifuTheme.cardSurface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func infoRow(title: String, value: String) -> some View {
        HStack {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            Spacer()
            Text(value)
                .font(.subheadline.weight(.medium))
                .lineLimit(1)
        }
    }

    @MainActor
    private func runOcr(on data: Data) async {
        selectedImageData = data
        errorMessage = nil
        ocrResult = nil
        selectedAmountCents = nil
        isProcessing = true
        defer { isProcessing = false }

        do {
            let rawText = try await VisionReceiptOcrService.recognizeText(from: data)
            if let parsed = ReceiptOcrParser.parse(
                rawText: rawText,
                categories: appState.allCategories,
                accounts: appState.accounts,
                tags: appState.tags,
                currencyRates: appState.currencyRates
            ) {
                ocrResult = parsed
                selectedAmountCents = parsed.parsed.amountCents
            } else {
                errorMessage = "已识别文字，但未定位到有效交易金额。建议裁剪至包含金额与商户区域后重试。"
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func makeSwiftUIImage(from data: Data) -> Image? {
        #if canImport(UIKit)
        guard let img = UIImage(data: data) else { return nil }
        return Image(uiImage: img)
        #elseif canImport(AppKit)
        guard let img = NSImage(data: data) else { return nil }
        return Image(nsImage: img)
        #else
        return nil
        #endif
    }
}

#if os(iOS)
private struct ReceiptCameraPicker: UIViewControllerRepresentable {
    var onImageCaptured: (Data?) -> Void
    @Environment(\.dismiss) private var dismiss

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {}

    final class Coordinator: NSObject, UINavigationControllerDelegate, UIImagePickerControllerDelegate {
        let parent: ReceiptCameraPicker

        init(parent: ReceiptCameraPicker) {
            self.parent = parent
        }

        func imagePickerController(
            _ picker: UIImagePickerController,
            didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]
        ) {
            let image = info[.originalImage] as? UIImage
            let data = image?.jpegData(compressionQuality: 0.9)
            parent.dismiss()
            parent.onImageCaptured(data)
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            parent.dismiss()
            parent.onImageCaptured(nil)
        }
    }
}
#endif
