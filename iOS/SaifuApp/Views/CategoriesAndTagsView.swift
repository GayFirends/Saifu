import SwiftUI
import SaifuCore

struct CategoriesAndTagsView: View {
    @Environment(SaifuAppState.self) private var appState

    enum ManageTab: String, CaseIterable {
        case expense = "支出分类"
        case income = "收入分类"
        case tags = "标签管理"
    }

    @State private var selectedTab: ManageTab = .expense
    @State private var showingCategoryEditor = false
    @State private var editingCategory: SaifuCore.Category?
    @State private var newSubCategoryParent: SaifuCore.Category?
    @State private var showingTagEditor = false
    @State private var editingTag: Tag?

    private var parentCategories: [SaifuCore.Category] {
        let target: CategoryType = selectedTab == .income ? .income : .expense
        return appState.categories.filter { $0.type == target }
    }

    var body: some View {
        List {
            Section {
                Picker("类型", selection: $selectedTab) {
                    ForEach(ManageTab.allCases, id: \.self) { tab in
                        Text(tab.rawValue).tag(tab)
                    }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets(top: 6, leading: 0, bottom: 6, trailing: 0))
            }

            if selectedTab == .tags {
                tagsSection
            } else {
                categoriesSection
            }
        }
        .saifuGroupedListStyle()
        .navigationTitle("分类与标签")
        .saifuInlineNavigationTitle()
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    if selectedTab == .tags {
                        editingTag = nil
                        showingTagEditor = true
                    } else {
                        editingCategory = nil
                        newSubCategoryParent = nil
                        showingCategoryEditor = true
                    }
                } label: {
                    Label(selectedTab == .tags ? "新增标签" : "新增分类", systemImage: "plus")
                }
            }
        }
        .sheet(isPresented: $showingCategoryEditor) {
            CategoryEditorView(
                category: editingCategory,
                defaultType: selectedTab == .income ? .income : .expense,
                defaultParent: newSubCategoryParent
            )
        }
        .sheet(isPresented: $showingTagEditor) {
            TagEditorView(tag: editingTag)
        }
    }

    @ViewBuilder
    private var categoriesSection: some View {
        ForEach(parentCategories) { parent in
            let children = appState.subCategories(for: parent.id)
            Section {
                categoryRow(parent, isChild: false)

                ForEach(children) { child in
                    categoryRow(child, isChild: true)
                }

                Button {
                    editingCategory = nil
                    newSubCategoryParent = parent
                    showingCategoryEditor = true
                } label: {
                    Label("为「\(parent.name)」添加二级分类", systemImage: "plus.circle")
                        .font(.subheadline)
                        .foregroundStyle(SaifuTheme.brandPrimary)
                }
            }
        }
    }

    private func categoryRow(_ cat: SaifuCore.Category, isChild: Bool) -> some View {
        let color = Color(hex: cat.colorHex)
        return HStack(spacing: 12) {
            if isChild {
                Image(systemName: "arrow.turn.down.right")
                    .font(.caption)
                    .foregroundStyle(.tertiary)
                    .padding(.leading, 8)
            }

            Image(systemName: SaifuTheme.sfSymbol(for: cat.iconKey))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(color)
                .frame(width: isChild ? 30 : 34, height: isChild ? 30 : 34)
                .background(color.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

            VStack(alignment: .leading, spacing: 2) {
                Text(cat.name)
                    .font(isChild ? .subheadline : .body.weight(.medium))
                if !isChild {
                    let count = appState.subCategories(for: cat.id).count
                    Text(count > 0 ? "含 \(count) 个二级分类" : (cat.isSystem ? "系统一级分类" : "自定义一级分类"))
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }

            Spacer()

            if cat.isSystem {
                Text("内置")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            editingCategory = cat
            newSubCategoryParent = nil
            showingCategoryEditor = true
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            if !cat.isSystem {
                Button(role: .destructive) {
                    appState.archiveCategory(id: cat.id)
                } label: {
                    Label("归档", systemImage: "archivebox")
                }
            }
            Button {
                editingCategory = cat
                newSubCategoryParent = nil
                showingCategoryEditor = true
            } label: {
                Label("编辑", systemImage: "pencil")
            }
            .tint(SaifuTheme.brandPrimary)
        }
        .contextMenu {
            Button {
                editingCategory = cat
                newSubCategoryParent = nil
                showingCategoryEditor = true
            } label: {
                Label("编辑分类", systemImage: "pencil")
            }
            if !isChild {
                Button {
                    editingCategory = nil
                    newSubCategoryParent = cat
                    showingCategoryEditor = true
                } label: {
                    Label("新增二级分类", systemImage: "plus")
                }
            }
            if !cat.isSystem {
                Button(role: .destructive) {
                    appState.archiveCategory(id: cat.id)
                } label: {
                    Label("归档分类", systemImage: "archivebox")
                }
            }
        }
    }

    @ViewBuilder
    private var tagsSection: some View {
        if appState.tags.isEmpty {
            Section {
                ContentUnavailableView {
                    Label("暂无标签", systemImage: "tag")
                } description: {
                    Text("用标签跨分类标记出差、聚餐、旅行或报销项目。")
                } actions: {
                    Button("新增标签") {
                        editingTag = nil
                        showingTagEditor = true
                    }
                    .buttonStyle(.borderedProminent)
                }
                .padding(.vertical, 14)
            }
        } else {
            Section("全部标签（\(appState.tags.count)）") {
                ForEach(appState.tags) { tag in
                    let usageCount = appState.transactions.filter { $0.tagIds.contains(tag.id) }.count
                    HStack(spacing: 12) {
                        Circle()
                            .fill(Color(hex: tag.colorHex))
                            .frame(width: 12, height: 12)
                        Text("#\(tag.name)")
                            .font(.body.weight(.medium))
                        Spacer()
                        Text("\(usageCount) 笔")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    .contentShape(Rectangle())
                    .onTapGesture {
                        editingTag = tag
                        showingTagEditor = true
                    }
                    .swipeActions(edge: .trailing) {
                        Button(role: .destructive) {
                            appState.archiveTag(id: tag.id)
                        } label: {
                            Label("删除", systemImage: "trash")
                        }
                    }
                    .contextMenu {
                        Button {
                            editingTag = tag
                            showingTagEditor = true
                        } label: {
                            Label("编辑标签", systemImage: "pencil")
                        }
                        Button(role: .destructive) {
                            appState.archiveTag(id: tag.id)
                        } label: {
                            Label("删除标签", systemImage: "trash")
                        }
                    }
                }
            }
        }
    }
}

private let saifuIconKeys: [String] = [
    "food", "coffee", "transport", "shopping", "daily", "housing",
    "entertainment", "medical", "education", "phone", "travel", "gift",
    "salary", "bonus", "investment", "parttime", "redpacket", "wallet", "other"
]

private let saifuColorPalette: [String] = [
    "#0D7A6F", "#F97316", "#0284C7", "#EC4899", "#8B5CF6",
    "#0D9488", "#EAB308", "#EF4444", "#3B82F6", "#10B981", "#64748B"
]

struct CategoryEditorView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let category: SaifuCore.Category?
    let defaultType: CategoryType
    let defaultParent: SaifuCore.Category?

    @State private var name: String = ""
    @State private var type: CategoryType = .expense
    @State private var parentId: Int64? = nil
    @State private var iconKey: String = "food"
    @State private var colorHex: String = "#0D7A6F"

    private var availableParents: [SaifuCore.Category] {
        appState.categories.filter { $0.type == type && $0.id != category?.id }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("分类信息") {
                    TextField("分类名称", text: $name)

                    if category == nil && defaultParent == nil {
                        Picker("分类类型", selection: $type) {
                            Text("支出").tag(CategoryType.expense)
                            Text("收入").tag(CategoryType.income)
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: type) { _, _ in
                            parentId = nil
                        }
                    }

                    Picker("所属一级分类", selection: $parentId) {
                        Text("作为一级分类").tag(Int64?.none)
                        ForEach(availableParents) { p in
                            Text(p.name).tag(Int64?.some(p.id))
                        }
                    }
                }

                Section("颜色") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 34), spacing: 10)], spacing: 10) {
                        ForEach(saifuColorPalette, id: \.self) { hex in
                            let selected = colorHex.uppercased() == hex.uppercased()
                            Button {
                                colorHex = hex
                            } label: {
                                Circle()
                                    .fill(Color(hex: hex))
                                    .frame(width: 28, height: 28)
                                    .overlay(
                                        Circle()
                                            .strokeBorder(.white, lineWidth: selected ? 2.5 : 0)
                                            .padding(2)
                                    )
                                    .overlay(
                                        Circle()
                                            .strokeBorder(Color(hex: hex), lineWidth: selected ? 2 : 0)
                                            .scaleEffect(1.18)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                Section("图标") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 42), spacing: 10)], spacing: 10) {
                        ForEach(saifuIconKeys, id: \.self) { key in
                            let selected = iconKey == key
                            let tint = Color(hex: colorHex)
                            Button {
                                iconKey = key
                            } label: {
                                Image(systemName: SaifuTheme.sfSymbol(for: key))
                                    .font(.callout.weight(.semibold))
                                    .foregroundStyle(selected ? .white : tint)
                                    .frame(width: 38, height: 38)
                                    .background(selected ? tint : tint.opacity(0.14))
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }
            }
            .formStyle(.grouped)
            .navigationTitle(category == nil ? (defaultParent == nil ? "新增分类" : "新增二级分类") : "编辑分类")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let model = SaifuCore.Category(
                            id: category?.id ?? 0,
                            name: trimmed,
                            type: type,
                            iconKey: iconKey,
                            colorHex: colorHex,
                            parentId: parentId,
                            isSystem: category?.isSystem ?? false,
                            isArchived: false,
                            sortOrder: category?.sortOrder ?? (appState.allCategories.count + 1)
                        )
                        appState.saveCategory(model)
                        dismiss()
                    }
                }
            }
            .onAppear {
                if let category {
                    name = category.name
                    type = category.type
                    parentId = category.parentId
                    iconKey = category.iconKey
                    colorHex = category.colorHex
                } else {
                    type = defaultParent?.type ?? defaultType
                    parentId = defaultParent?.id
                    iconKey = defaultParent?.iconKey ?? (type == .income ? "salary" : "food")
                    colorHex = defaultParent?.colorHex ?? "#0D7A6F"
                }
            }
        }
        .saifuMacSheetFrame(width: 440, height: 520)
    }
}

struct TagEditorView: View {
    @Environment(SaifuAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let tag: Tag?

    @State private var name: String = ""
    @State private var colorHex: String = "#0D7A6F"

    var body: some View {
        NavigationStack {
            Form {
                Section("标签名称") {
                    TextField("例如：出差、聚餐、旅行", text: $name)
                }

                Section("标签颜色") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 34), spacing: 10)], spacing: 10) {
                        ForEach(saifuColorPalette, id: \.self) { hex in
                            let selected = colorHex.uppercased() == hex.uppercased()
                            Button {
                                colorHex = hex
                            } label: {
                                Circle()
                                    .fill(Color(hex: hex))
                                    .frame(width: 28, height: 28)
                                    .overlay(
                                        Circle()
                                            .strokeBorder(.white, lineWidth: selected ? 2.5 : 0)
                                            .padding(2)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }
            }
            .formStyle(.grouped)
            .navigationTitle(tag == nil ? "新增标签" : "编辑标签")
            .saifuInlineNavigationTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let model = Tag(
                            id: tag?.id ?? 0,
                            name: trimmed,
                            colorHex: colorHex,
                            isArchived: false,
                            sortOrder: tag?.sortOrder ?? (appState.tags.count + 1)
                        )
                        appState.saveTag(model)
                        dismiss()
                    }
                }
            }
            .onAppear {
                if let tag {
                    name = tag.name
                    colorHex = tag.colorHex
                }
            }
        }
        .saifuMacSheetFrame(width: 380, height: 320)
    }
}
