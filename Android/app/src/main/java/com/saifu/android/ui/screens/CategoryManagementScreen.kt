package com.saifu.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.IconBadge
import com.saifu.android.ui.components.IconRegistry
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.theme.parseHexColor
import com.saifu.android.ui.viewmodel.CategoryManagementViewModel
import com.saifu.domain.model.Category
import com.saifu.domain.model.CategoryType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryManagementScreen(
    viewModel: CategoryManagementViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    var editingCategory by remember { mutableStateOf<Category?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var presetParentForCreate by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("分类管理（支持二级分类）", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = {
                        presetParentForCreate = null
                        showCreateDialog = true
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = "新增分类")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "type_switch") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = state.selectedType == CategoryType.EXPENSE,
                        onClick = { viewModel.selectType(CategoryType.EXPENSE) },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {}
                    ) { Text("支出分类") }
                    SegmentedButton(
                        selected = state.selectedType == CategoryType.INCOME,
                        onClick = { viewModel.selectType(CategoryType.INCOME) },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {}
                    ) { Text("收入分类") }
                }
            }

            item(key = "active_cats") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.cardContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Text(
                            text = "启用中的分类（点击编辑，支持添加二级子分类）",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.subtleText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        val topLevel = state.topLevelActiveCategories
                        val childrenMap = state.childrenByParentId

                        topLevel.forEachIndexed { idx, parent ->
                            val children = childrenMap[parent.id].orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingCategory = parent }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconBadge(iconKey = parent.iconKey, colorHex = parent.colorHex, size = 38.dp, iconSize = 19.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(parent.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    if (children.isNotEmpty()) {
                                        Text(
                                            text = "${children.size} 个子分类",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.subtleText
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        presetParentForCreate = parent.id
                                        showCreateDialog = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) {
                                    Text("+ 子分类", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(
                                    onClick = { viewModel.setArchived(parent.id, true) },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) {
                                    Text("停用", color = colors.subtleText, style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            children.forEach { child ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { editingCategory = child }
                                        .padding(start = 34.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.SubdirectoryArrowRight,
                                        contentDescription = null,
                                        tint = colors.subtleText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    IconBadge(iconKey = child.iconKey, colorHex = child.colorHex, size = 30.dp, iconSize = 15.dp)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(child.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    TextButton(
                                        onClick = { viewModel.setArchived(child.id, true) },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text("停用", color = colors.subtleText, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }

                            if (idx < topLevel.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                )
                            }
                        }
                    }
                }
            }

            if (state.archivedCategories.isNotEmpty()) {
                item(key = "archived_cats") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = "已停用分类",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.subtleText,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                            state.archivedCategories.forEach { cat ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconBadge(iconKey = cat.iconKey, colorHex = "#64748B", size = 36.dp, iconSize = 18.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(cat.name, style = MaterialTheme.typography.bodyMedium, color = colors.subtleText, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { viewModel.setArchived(cat.id, false) }) {
                                        Text("恢复")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        val presetParent = state.topLevelActiveCategories.firstOrNull { it.id == presetParentForCreate }
        CategoryEditorDialog(
            existing = null,
            type = state.selectedType,
            initialParentId = presetParentForCreate,
            defaultIconKey = presetParent?.iconKey ?: "food",
            defaultColorHex = presetParent?.colorHex ?: "#0F766E",
            availableParents = state.topLevelActiveCategories,
            allowSelectingParent = true,
            onDismiss = { showCreateDialog = false },
            onSave = { name, iconKey, colorHex, parentId ->
                viewModel.saveCategory(null, name, state.selectedType, iconKey, colorHex, parentId)
                showCreateDialog = false
            }
        )
    }

    val toEdit = editingCategory
    if (toEdit != null) {
        val hasChildren = state.childrenByParentId[toEdit.id].orEmpty().isNotEmpty()
        CategoryEditorDialog(
            existing = toEdit,
            type = toEdit.type,
            initialParentId = toEdit.parentId,
            defaultIconKey = toEdit.iconKey,
            defaultColorHex = toEdit.colorHex,
            availableParents = state.topLevelActiveCategories.filter { it.id != toEdit.id },
            allowSelectingParent = !hasChildren,
            onDismiss = { editingCategory = null },
            onSave = { name, iconKey, colorHex, parentId ->
                viewModel.saveCategory(toEdit, name, toEdit.type, iconKey, colorHex, parentId)
                editingCategory = null
            }
        )
    }
}

@Composable
private fun CategoryEditorDialog(
    existing: Category?,
    type: CategoryType,
    initialParentId: Long?,
    defaultIconKey: String,
    defaultColorHex: String,
    availableParents: List<Category>,
    allowSelectingParent: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Long?) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var iconKey by remember { mutableStateOf(existing?.iconKey ?: defaultIconKey) }
    var colorHex by remember { mutableStateOf(existing?.colorHex ?: defaultColorHex) }
    var parentId by remember { mutableStateOf(initialParentId) }
    var error by remember { mutableStateOf<String?>(null) }

    val typeLabel = if (type == CategoryType.EXPENSE) "支出" else "收入"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增${typeLabel}分类" else "编辑分类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("分类名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (allowSelectingParent && availableParents.isNotEmpty()) {
                    Text("所属一级分类（可选，用于二级分类）", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item(key = "none_parent") {
                            FilterChip(
                                selected = parentId == null,
                                onClick = { parentId = null },
                                label = { Text("无（一级）") }
                            )
                        }
                        items(availableParents, key = { it.id }) { p ->
                            FilterChip(
                                selected = parentId == p.id,
                                onClick = {
                                    parentId = p.id
                                    if (existing == null) {
                                        colorHex = p.colorHex
                                    }
                                },
                                label = { Text(p.name) }
                            )
                        }
                    }
                }
                Text("选择图标", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.categoryIconKeys) { (key, _) ->
                        IconBadge(
                            iconKey = key,
                            colorHex = colorHex,
                            size = 38.dp,
                            iconSize = 19.dp,
                            filled = iconKey == key,
                            modifier = Modifier.clickable { iconKey = key }
                        )
                    }
                }
                Text("选择颜色", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IconRegistry.colorHexPalette) { hex ->
                        val c = parseHexColor(hex)
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(c)
                                .then(
                                    if (colorHex == hex) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
                                )
                                .clickable { colorHex = hex }
                        )
                    }
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isBlank()) {
                    error = "请输入分类名称"
                } else {
                    onSave(name, iconKey, colorHex, parentId)
                }
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
