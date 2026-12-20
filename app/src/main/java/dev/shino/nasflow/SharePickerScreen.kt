package dev.shino.nasflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun SharePickerScreen(vm: NasViewModel, server: Server) {
    val shares = vm.shares
    val error = vm.shareError
    val known = remember(vm.servers, server) {
        vm.servers.filter { it.host.equals(server.host, ignoreCase = true) && it.port == server.port &&
            it.user == server.user && it.domain == server.domain && it.share.isNotEmpty() }
            .map { it.share }.distinct()
    }
    var manual by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回连接列表") }
            Column(Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(server.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = vm::reloadShares, enabled = shares != null || error != null) {
                Icon(Icons.Default.Refresh, "刷新共享文件夹")
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("共享文件夹", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { manual = true }) { Text("手动输入") }
        }
        when {
            error == null && shares == null -> Loading()
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (shares.isNullOrEmpty()) {
                    item {
                        Column(Modifier.padding(8.dp)) {
                            Text(error ?: "NAS 没有列出可浏览的共享，可手动输入共享名。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = vm::reloadShares) { Text("重试") }
                            if (known.isNotEmpty()) Text("此账号已保存的共享", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                items(shares.orEmpty().ifEmpty { known }, key = { it }) { name ->
                    FolderRow(name, shared = true) { vm.chooseShare(name) }
                }
            }
        }
    }
    if (manual) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { manual = false }, title = { Text("打开共享文件夹") }, text = {
            OutlinedTextField(name, { name = it }, label = { Text("共享名") }, singleLine = true,
                supportingText = { Text("例如 smb://nas/Photos 中的 Photos，不含子目录。") })
        }, dismissButton = { TextButton(onClick = { manual = false }) { Text("取消") } }, confirmButton = {
            TextButton(enabled = validName(name.trim()), onClick = {
                manual = false
                vm.chooseShare(name.trim())
            }) { Text("打开") }
        })
    }
}

@Composable
internal fun FolderRow(name: String, shared: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (shared) Icons.Default.FolderShared else Icons.Default.Folder, null,
                tint = MaterialTheme.colorScheme.primary)
            Text(name, Modifier.weight(1f).padding(horizontal = 14.dp))
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}
