package com.saifu.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.CurrencyManagementViewModel
import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.util.CurrencyConverter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FX_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurrencyManagementScreen(
    viewModel: CurrencyManagementViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LocalSaifuColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var editingRate by remember { mutableStateOf<CurrencyRate?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("多币种与汇率") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.resetDefaults() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "恢复默认汇率")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "添加币种")
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "online_fx_card") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.cardContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val lastRefreshText = state.lastRefreshEpochMs?.let { ms ->
                            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(FX_TIME_FMT)
                        } ?: "尚未在线刷新（使用内置参考汇率）"
                        Text("在线实时汇率", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "上次刷新：$lastRefreshText · 优先使用 ExchangeRate-API，失败时自动回退至 Frankfurter (ECB) 并在离线时保留本地汇率。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtleText
                        )
                        Button(
                            onClick = { viewModel.refreshOnlineRates() },
                            enabled = !state.isRefreshing,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.CloudSync, contentDescription = null)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (state.isRefreshing) "正在获取最新汇率..." else "立即在线刷新汇率")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("每日自动刷新汇率", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "联网状态下每天在后台静默更新汇率表",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtleText
                                )
                            }
                            Switch(
                                checked = state.autoRefreshEnabled,
                                onCheckedChange = { viewModel.setAutoRefreshEnabled(it) }
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "所有汇率均以人民币 (CNY) 为基准。点击币种可自定义汇率，右上角可恢复默认汇率。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtleText
                )
            }

            items(state.rates, key = { it.currencyCode }) { rate ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = rate.currencyCode != "CNY") { editingRate = rate },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.cardContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = rate.symbol,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${rate.currencyCode} · ${rate.displayName}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (rate.currencyCode == "CNY") {
                                    "基准货币"
                                } else {
                                    String.format(Locale.US, "1 %s = %.4f CNY", rate.currencyCode, rate.rateToCny)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                        if (rate.currencyCode != "CNY") {
                            IconButton(onClick = { editingRate = rate }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "修改汇率")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        CurrencyRateDialog(
            initial = null,
            onDismiss = { showAddDialog = false },
            onConfirm = { code, rateText ->
                val rateVal = rateText.toDoubleOrNull() ?: return@CurrencyRateDialog
                viewModel.saveRate(code, code, code, rateVal) { showAddDialog = false }
            }
        )
    }

    editingRate?.let { rate ->
        CurrencyRateDialog(
            initial = rate,
            onDismiss = { editingRate = null },
            onConfirm = { code, rateText ->
                val rateVal = rateText.toDoubleOrNull() ?: return@CurrencyRateDialog
                viewModel.saveRate(code, rate.displayName, rate.symbol, rateVal) { editingRate = null }
            }
        )
    }
}

@Composable
private fun CurrencyRateDialog(
    initial: CurrencyRate?,
    onDismiss: () -> Unit,
    onConfirm: (code: String, rateText: String) -> Unit
) {
    var code by remember(initial) { mutableStateOf(initial?.currencyCode ?: "") }
    var rateText by remember(initial) {
        mutableStateOf(
            initial?.let { String.format(Locale.US, "%.4f", it.rateToCny) } ?: ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加币种" else "编辑 ${initial.currencyCode} 汇率") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(3) },
                    label = { Text("3 位 ISO 币种代码（如 USD）") },
                    enabled = initial == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("对人民币汇率（1 外币 = ? CNY）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(code, rateText) },
                enabled = code.length == 3 && rateText.toDoubleOrNull()?.let { it > 0.0 } == true
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
