package dev.shino.nasflow

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ServersScreen(vm: NasViewModel) {
    var clearing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_nasflow), null, Modifier.size(40.dp))
            Spacer(Modifier.width(12.dp))
            Text("NasFlow", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            TextButton(onClick = { clearing = true }) { Text("清空缓存") }
        }
        Spacer(Modifier.height(18.dp))
        Text("我的连接", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("通过 SMB 直连 NAS，照片按目录浏览。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(22.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (vm.servers.isEmpty()) item {
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(24.dp)) {
                        Icon(Icons.Default.FolderOpen, null, Modifier.size(40.dp))
                        Spacer(Modifier.height(20.dp))
                        Text("连接第一台 NAS", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text("输入 NAS 地址和登录账号，连接后选择共享文件夹。",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            items(vm.servers, key = { it.id }) { server ->
                Surface(onClick = { vm.open(server) }, shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp).padding(vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Storage, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(server.name, style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val location = listOf(server.host, server.share, server.root).filter(String::isNotEmpty)
                            Text(location.joinToString("/"), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { vm.editing = server }) { Icon(Icons.Default.Edit, "编辑连接") }
                    }
                }
            }
        }
        Button(onClick = { vm.editing = Server() },
            modifier = Modifier.padding(vertical = 18.dp).fillMaxWidth().height(54.dp)) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("添加连接")
        }
    }
    if (clearing) ConfirmDialog("清空图片缓存？", "不会删除 NAS 上的照片或已保存的连接。", "清空",
        onCancel = { clearing = false }, onConfirm = { clearing = false; vm.clearCache() })
}

@Composable
internal fun ServerEditor(vm: NasViewModel, original: Server) {
    val existing = vm.servers.any { it.id == original.id }
    var form by remember { mutableStateOf(original) }
    var port by remember { mutableStateOf(original.port.toString()) }
    var invalid by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(original.share.isNotEmpty()) }
    val enabled = !vm.busy
    val fieldShape = RoundedCornerShape(15.dp)
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.editing = null }, enabled = enabled) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Text(if (existing) "编辑连接" else "添加连接", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f))
            if (existing) IconButton(onClick = { deleting = true }, enabled = enabled) {
                Icon(Icons.Default.DeleteOutline, "删除连接", tint = MaterialTheme.colorScheme.error)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("只需填写主机名或 IP 和登录信息，连接后即可选择共享文件夹。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(form.name, { form = form.copy(name = it) }, Modifier.fillMaxWidth(),
                label = { Text("连接名称（可选）") }, shape = fieldShape, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(form.host, { form = form.copy(host = it) }, Modifier.weight(1f),
                    label = { Text("NAS 地址") }, placeholder = { Text("192.168.1.8") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), shape = fieldShape, singleLine = true)
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(94.dp),
                    label = { Text("端口") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = fieldShape, singleLine = true)
            }
            OutlinedTextField(form.user, { form = form.copy(user = it) }, Modifier.fillMaxWidth(),
                label = { Text("用户名（匿名访问留空）") }, shape = fieldShape, singleLine = true)
            OutlinedTextField(form.password, { form = form.copy(password = it) }, Modifier.fillMaxWidth(),
                label = { Text("密码") }, shape = fieldShape, singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            if (showPassword) "隐藏密码" else "显示密码")
                    }
                })
            OutlinedTextField(form.domain, { form = form.copy(domain = it) }, Modifier.fillMaxWidth(),
                label = { Text("域（可选）") }, shape = fieldShape, singleLine = true)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("直接打开指定共享", style = MaterialTheme.typography.titleMedium)
                    Text(if (pinned) "适用于固定相册或不允许列出共享的 NAS。" else "每次连接时显示共享文件夹列表。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = pinned, onCheckedChange = { pinned = it; invalid = null })
            }
            if (pinned) {
                OutlinedTextField(form.share, { form = form.copy(share = it) }, Modifier.fillMaxWidth(),
                    label = { Text("共享名") }, placeholder = { Text("Photos") },
                    supportingText = { Text("例如 smb://nas/Photos/旅行 中的 Photos") },
                    shape = fieldShape, singleLine = true)
                OutlinedTextField(form.root, { form = form.copy(root = it) }, Modifier.fillMaxWidth(),
                    label = { Text("起始目录（可选）") }, placeholder = { Text("旅行/京都") },
                    shape = fieldShape, singleLine = true)
            }
            Text("连接信息使用本机密钥加密保存。建议使用只读账号。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
        }
        invalid?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        Button(onClick = {
            // A new identity prevents cache collisions after changing a host or account.
            val share = if (pinned) form.share.trim() else ""
            val server = Server(name = form.name.trim().ifBlank { share.ifBlank { form.host.trim() } }, host = form.host.trim(),
                port = port.toIntOrNull() ?: 0, share = share, root = if (pinned) normalizeRoot(form.root) else "",
                user = form.user.trim(), password = form.password, domain = form.domain.trim())
            invalid = if (pinned && share.isBlank()) "请填写共享名或关闭指定共享" else server.validationError()
            if (invalid == null) vm.save(server)
        }, enabled = enabled, modifier = Modifier.padding(vertical = 14.dp).fillMaxWidth().height(52.dp)) {
            Text(if (enabled) "保存并打开" else "正在保存…")
        }
    }
    if (deleting) ConfirmDialog("删除连接？", "仅移除本机连接，不删除 NAS 文件。已缓存的图片可在首页清空。", "删除",
        onCancel = { deleting = false }, onConfirm = { deleting = false; vm.delete(original) })
}

@Composable
private fun ConfirmDialog(title: String, description: String, confirm: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel, title = { Text(title) }, text = { Text(description) },
        dismissButton = { TextButton(onClick = onCancel) { Text("取消") } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } })
}
