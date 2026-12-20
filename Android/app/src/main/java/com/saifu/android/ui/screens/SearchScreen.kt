package com.saifu.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saifu.android.ui.components.EmptyStateCard
import com.saifu.android.ui.components.TransactionItemRow
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.SearchViewModel
import com.saifu.domain.model.ReimbursementStatus
import com.saifu.domain.model.TransactionType
import com.saifu.domain.util.MoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onNavigateBack: () -> Unit,
    onEditTransaction: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSaifuColors.current
    val hasActiveFilter = state.filter.query.isNotEmpty() ||
        state.filter.type != null ||
        state.filter.accountId != null ||
        state.filter.categoryId != null ||
        state.filter.tagId != null ||
        state.filter.reimbursementStatus != null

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
                title = { Text("搜索与筛选") },
                actions = {
                    if (hasActiveFilter) {
                        TextButton(onClick = viewModel::resetFilters) {
                            Text("重置")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = state.filter.query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("搜索备注、分类、标签或账户名称...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.filter.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setQuery("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Type + Reimbursement filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val typeOptions = listOf(
                    null to "全部类型",
                    TransactionType.EXPENSE to "支出",
                    TransactionType.INCOME to "收入",
                    TransactionType.TRANSFER to "转账",
                    TransactionType.REFUND to "退款/报销"
                )
                items(typeOptions) { (type, label) ->
                    FilterChip(
                        selected = state.filter.type == type,
                        onClick = { viewModel.setType(type) },
                        label = { Text(label) }
                    )
                }
                item(key = "reimb_pending") {
                    val selected = state.filter.reimbursementStatus == ReimbursementStatus.PENDING
                    FilterChip(
                        selected = selected,
                        onClick = {
                            viewModel.setReimbursementStatus(if (selected) null else ReimbursementStatus.PENDING)
                        },
                        label = { Text("待报销") }
                    )
                }
                item(key = "reimb_done") {
                    val selected = state.filter.reimbursementStatus == ReimbursementStatus.REIMBURSED
                    FilterChip(
                        selected = selected,
                        onClick = {
                            viewModel.setReimbursementStatus(if (selected) null else ReimbursementStatus.REIMBURSED)
                        },
                        label = { Text("已报销") }
                    )
                }
            }

            // Account filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = state.filter.accountId == null,
                        onClick = { viewModel.setAccount(null) },
                        label = { Text("全部账户") }
                    )
                }
                items(state.accounts, key = { it.id }) { acc ->
                    FilterChip(
                        selected = state.filter.accountId == acc.id,
                        onClick = { viewModel.setAccount(if (state.filter.accountId == acc.id) null else acc.id) },
                        label = { Text(acc.name) }
                    )
                }
            }

            // Tag filter chips
            if (state.tags.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = state.filter.tagId == null,
                            onClick = { viewModel.setTag(null) },
                            label = { Text("全部标签") }
                        )
                    }
                    items(state.tags, key = { it.id }) { tag ->
                        FilterChip(
                            selected = state.filter.tagId == tag.id,
                            onClick = { viewModel.setTag(if (state.filter.tagId == tag.id) null else tag.id) },
                            label = { Text("#${tag.name}") }
                        )
                    }
                }
            }

            // Summary bar
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.cardContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "共 ${state.summary.transactionCount} 笔",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "净支 ${MoneyFormatter.formatCents(state.summary.totalExpenseCents)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.expense
                        )
                        Text(
                            text = "收 ${MoneyFormatter.formatCents(state.summary.totalIncomeCents)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.income
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.results.isEmpty()) {
                    item {
                        EmptyStateCard(
                            title = "未找到匹配的账单",
                            subtitle = "请尝试更换关键词或放宽筛选条件"
                        )
                    }
                } else {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.cardContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                state.results.forEachIndexed { idx, detail ->
                                    TransactionItemRow(
                                        detail = detail,
                                        onClick = { onEditTransaction(detail.transaction.id) }
                                    )
                                    if (idx < state.results.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
