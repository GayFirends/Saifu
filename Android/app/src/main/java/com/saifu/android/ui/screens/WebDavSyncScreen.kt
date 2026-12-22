package com.saifu.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.saifu.android.system.WebDavAutoSyncWorker
import com.saifu.android.ui.theme.LocalSaifuColors
import com.saifu.android.ui.viewmodel.WebDavSyncViewModel
import com.saifu.domain.model.WebDavConfig
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SYNC_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebDavSyncScreen(
    viewModel: WebDavSyncViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LocalSaifuColors.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var serverUrl by remember(state.config.serverUrl) { mutableStateOf(state.config.serverUrl) }
    var username by remember(state.config.username) { mutableStateOf(state.config.username) }
    var password by remember(state.config.password) { mutableStateOf(state.config.password) }
    var remoteFolder by remember(state.config.remoteFolder) { mutableStateOf(state.config.remoteFolder) }
    var syncAttachments by remember(state.config.syncAttachments) { mutableStateOf(state.config.syncAttachments) }
    var e2eeEnabled by remember(state.config.e2eeEnabled) { mutableStateOf(state.config.e2eeEnabled) }
    var e2eePassphrase by remember(state.config.e2eePassphrase) { mutableStateOf(state.config.e2eePassphrase) }
    var showPassword by remember { mutableStateOf(false) }
    var showPassphrase by remember { mutableStateOf(false) }
    var showPullConfirm by remember { mutableStateOf(false) }
    var autoSyncEnabled by remember { mutableStateOf(WebDavAutoSyncWorker.isEnabled(context)) }

    fun currentConfig(): WebDavConfig = WebDavConfig(
        serverUrl = serverUrl.trim(),
        username = username.trim(),
        password = password,
        remoteFolder = remoteFolder.trim().ifBlank { "/Saifu" },
        lastSyncEpochMs = state.config.lastSyncEpochMs,
        syncAttachments = syncAttachments,
        e2eeEnabled = e2eeEnabled,
        e2eePassphrase = e2eePassphrase
    )

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatus()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("WebDAV 云同步") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.cardContainer)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "支持坚果云、Nextcloud、群晖 NAS 等标准 WebDAV 服务。升级至 Schema v5 双向增量合并（含存钱目标、共享账本成员与 AA 分摊，向下兼容 v4/v3 快照），可选开启端到端加密（PBKDF2-SHA256 + AES-256-GCM，Android/iOS/macOS 通用）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtleText
                    )
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("服务器地址（如 https://dav.jianguoyun.com/dav）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("用户名 / 邮箱") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("应用密码") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "显示/隐藏密码"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = remoteFolder,
                        onValueChange = { remoteFolder = it },
                        label = { Text("远端目录（默认 /Saifu）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.saveConfig(currentConfig()) },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("保存配置")
                        }
                        OutlinedButton(
                            onClick = { viewModel.testConnection(currentConfig()) },
                            enabled = !state.isBusy && serverUrl.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("测试连接")
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.cardContainer)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text("端到端加密（E2EE）", style = MaterialTheme.typography.titleSmall)
                            }
                            Text(
                                text = "使用自定义口令在本地执行 AES-256-GCM 加密后上传，云端存储密文信封",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                        Switch(
                            checked = e2eeEnabled,
                            onCheckedChange = { checked ->
                                e2eeEnabled = checked
                                viewModel.saveConfig(currentConfig().copy(e2eeEnabled = checked))
                            }
                        )
                    }
                    if (e2eeEnabled) {
                        OutlinedTextField(
                            value = e2eePassphrase,
                            onValueChange = { e2eePassphrase = it },
                            label = { Text("E2EE 加密口令（至少 6 位，多端需保持一致）") },
                            supportingText = {
                                Text(
                                    if (e2eePassphrase.length < 6) {
                                        "口令长度至少 6 位，遗忘口令将无法解密云端密文"
                                    } else {
                                        "已就绪：Android / iOS / macOS 使用相同 PBKDF2-SHA256 + AES-256-GCM 格式互通"
                                    }
                                )
                            },
                            isError = e2eePassphrase.isNotEmpty() && e2eePassphrase.length < 6,
                            singleLine = true,
                            visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassphrase = !showPassphrase }) {
                                    Icon(
                                        imageVector = if (showPassphrase) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "显示/隐藏口令"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.cardContainer)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val lastSyncLabel = state.config.lastSyncEpochMs?.let { ms ->
                        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(SYNC_TIME_FMT)
                    } ?: "尚未同步"
                    Text(
                        text = "上次同步：$lastSyncLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtleText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("同步票据图片附件", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "按 SHA-256 哈希增量上传/下载附件至 attachments/ 目录",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                        Switch(
                            checked = syncAttachments,
                            onCheckedChange = { checked ->
                                syncAttachments = checked
                                viewModel.saveConfig(currentConfig().copy(syncAttachments = checked))
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("每日自动双向增量同步", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "联网时每天后台自动拉取合并云端变更并回推最新快照",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtleText
                            )
                        }
                        Switch(
                            checked = autoSyncEnabled,
                            onCheckedChange = { checked ->
                                autoSyncEnabled = checked
                                WebDavAutoSyncWorker.setEnabled(context, checked)
                            }
                        )
                    }
                    Button(
                        onClick = { viewModel.syncIncremental(currentConfig()) },
                        enabled = !state.isBusy && serverUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CloudSync, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.isBusy) "同步中..." else "双向增量合并同步（推荐）")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.pushToCloud(currentConfig()) },
                            enabled = !state.isBusy && serverUrl.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("覆盖上传")
                        }
                        OutlinedButton(
                            onClick = { showPullConfirm = true },
                            enabled = !state.isBusy && serverUrl.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("覆盖拉取")
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showPullConfirm) {
        AlertDialog(
            onDismissRequest = { showPullConfirm = false },
            title = { Text("确认从云端恢复？") },
            text = { Text("从云端拉取快照将覆盖本地所有账本与流水数据，建议先上传或本地导出备份。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPullConfirm = false
                        viewModel.pullFromCloud(currentConfig())
                    }
                ) {
                    Text("确认恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPullConfirm = false }) { Text("取消") }
            }
        )
    }
}
