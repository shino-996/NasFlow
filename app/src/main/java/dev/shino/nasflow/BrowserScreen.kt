package dev.shino.nasflow

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowserScreen(
    vm: NasViewModel, browser: SmbBrowser, page: FolderPage,
    viewerOpen: Boolean, immersive: Boolean,
    onImmersiveChange: (Boolean) -> Unit, onPhoto: (Int) -> Unit,
) {
    val listing = page.listing
    val failure = page.error
    val hasFolders = !listing?.folders.isNullOrEmpty()
    val showFolders = page.showFolders
    val folderList = rememberLazyListState()
    val grid = key(listing?.order ?: vm.order) { rememberLazyStaggeredGridState() }
    var playing by remember { mutableStateOf(false) }
    val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    val edges = safe.asPaddingValues()
    // Loading only measures the header. Wait for the complete toolbar before restoring
    // a folder list, or the larger initial viewport can clamp positions near the end.
    var toolbarPx by rememberSaveable(hasFolders) { mutableIntStateOf(0) }
    val toolbarHeight = with(LocalDensity.current) { toolbarPx.toDp() }
    val hidden by animateFloatAsState(if (immersive) 1f else 0f, tween(190), label = "toolbar")
    val padding = PaddingValues(start = 6.dp, end = 6.dp, top = toolbarHeight + 6.dp,
        bottom = edges.calculateBottomPadding() + 6.dp)
    Box(Modifier.fillMaxSize().windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal))) {
        // Only translate the overlay. Neither the viewport nor the grid's padding depends
        // on bar visibility. Near the first row, slide no further than the content did.
        Surface(Modifier.fillMaxWidth().zIndex(1f).onSizeChanged { toolbarPx = it.height }.offset {
            val travel = if (grid.firstVisibleItemIndex == 0) minOf(toolbarPx, grid.firstVisibleItemScrollOffset)
                else toolbarPx
            IntOffset(0, -(travel * hidden).toInt())
        }, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(top = edges.calculateTopPadding())) {
                BrowserHeader(vm, browser.server, page)
                if (listing != null && (listing.folders.isNotEmpty() || listing.photos.isNotEmpty())) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (page.recursive) {
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text("共 ${listing.photos.size} 张 · 含子目录", style = MaterialTheme.typography.labelLarge)
                                if (page.progress.skipped > 0) {
                                    Text("已跳过 ${page.progress.skipped} 个目录", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        } else {
                            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = !showFolders, onClick = { page.showFolders = false },
                                    enabled = listing.photos.isNotEmpty(), modifier = Modifier.weight(1f, fill = false),
                                    label = { Text("照片 ${listing.photos.size}", maxLines = 1, overflow = TextOverflow.Ellipsis) })
                                FilterChip(selected = showFolders, onClick = { page.showFolders = true; playing = false },
                                    enabled = hasFolders, modifier = Modifier.weight(1f, fill = false),
                                    label = { Text("子目录 ${listing.folders.size}", maxLines = 1, overflow = TextOverflow.Ellipsis) })
                            }
                        }
                        if (showFolders) {
                            TextButton(onClick = vm::openAllPhotos) {
                                Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("全部照片")
                            }
                        } else {
                            SortPicker(vm.order) { playing = false; vm.changeOrder(it) }
                            ColumnPicker(vm.columns, vm::changeColumns)
                            IconButton(onClick = { playing = !playing }) {
                                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    if (playing) "停止自动滚动" else "开始自动滚动")
                            }
                        }
                    }
                }
            }
        }
        when {
            failure != null -> Notice(failure, "重新连接", vm::refresh)
            listing == null && page.recursive -> ScanStatus(page.progress, padding, vm::up)
            listing == null || (showFolders && toolbarPx == 0) -> Loading()
            page.recursive && listing.photos.isEmpty() -> {
                val skipped = page.progress.skipped
                val extra = if (skipped > 0) "\n已跳过 $skipped 个无法读取的目录。" else ""
                Notice("当前目录及子目录中未找到支持的照片。$extra", "返回", vm::up)
            }
            listing.photos.isEmpty() && listing.folders.isEmpty() -> Notice("这里没有子目录或支持的照片。", "返回", vm::up)
            showFolders -> {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 6.dp), state = folderList,
                    contentPadding = padding, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listing.folders, key = { it }) { name ->
                        FolderRow(name, shared = false) { vm.openFolder(name) }
                    }
                }
            }
            else -> {
                if (playing && !viewerOpen) AutoScroll(grid) { playing = false }
                val scroll = rememberImmersiveScroll(grid, immersive, onImmersiveChange)
                Waterfall(vm.images, browser, listing.photos, grid, vm.columns, padding, Modifier.nestedScroll(scroll)) { index ->
                    playing = false
                    onPhoto(index)
                }
            }
        }
    }
}

@Composable
private fun ScanStatus(progress: ScanProgress, padding: PaddingValues, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        CircularProgressIndicator()
        Text("正在扫描当前目录及子目录", style = MaterialTheme.typography.titleMedium)
        Text("已扫描 ${progress.directories} 个目录 · 找到 ${progress.photos} 张照片",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onCancel) { Text("取消扫描") }
    }
}

@Composable
private fun BrowserHeader(vm: NasViewModel, server: Server, page: FolderPage) {
    val folder = page.folder
    val title = when {
        page.recursive -> "全部照片"
        folder.isRoot -> server.name
        else -> folder.name
    }
    val path = listOf(server.share, server.root, folder.relative).filter(String::isNotEmpty).joinToString(" / ")
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = vm::up) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, when {
                page.recursive -> "返回当前目录"
                folder.isRoot && vm.sharePicker == null -> "返回连接列表"
                else -> "上一级"
            })
        }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(path, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { vm.showShares(server) }) { Icon(Icons.Default.FolderShared, "切换共享文件夹") }
        if (!page.recursive || page.listing != null || page.error != null) {
            IconButton(onClick = vm::refresh) {
                Icon(Icons.Default.Refresh, if (page.recursive) "重新扫描全部照片" else "重新连接并刷新当前目录")
            }
        }
        if (page.recursive || !folder.isRoot || vm.sharePicker != null) {
            IconButton(onClick = vm::leave) { Icon(Icons.Default.Home, "返回连接列表") }
        }
    }
}

@Composable
private fun SortPicker(order: PhotoOrder, onSelect: (PhotoOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.SwapVert, "排序：${order.field.label}，${if (order.descending) "倒序" else "正序"}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (field in SortField.entries) {
                DropdownMenuItem(text = { Text(field.label) }, onClick = {
                    expanded = false
                    onSelect(order.copy(field = field))
                }, trailingIcon = { if (field == order.field) Icon(Icons.Default.Check, "已选中") })
            }
            HorizontalDivider()
            for (descending in listOf(false, true)) {
                val label = when {
                    order.field == SortField.NAME -> if (descending) "倒序 · Z → A" else "正序 · A → Z"
                    descending -> "倒序 · 最新在前"
                    else -> "正序 · 最早在前"
                }
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    expanded = false
                    onSelect(order.copy(descending = descending))
                }, trailingIcon = { if (descending == order.descending) Icon(Icons.Default.Check, "已选中") })
            }
        }
    }
}

@Composable
private fun ColumnPicker(columns: Int, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("$columns 列")
            Icon(Icons.Default.ArrowDropDown, "选择瀑布流列数", Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (count in columnRange) {
                DropdownMenuItem(text = { Text("$count 列") }, onClick = { expanded = false; onSelect(count) },
                    trailingIcon = { if (columns == count) Icon(Icons.Default.Check, "已选中") })
            }
        }
    }
}

@Composable
private fun rememberImmersiveScroll(
    grid: LazyStaggeredGridState, immersive: Boolean, onChange: (Boolean) -> Unit,
): NestedScrollConnection {
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val hidden by rememberUpdatedState(immersive)
    val update by rememberUpdatedState(onChange)
    return remember(grid, threshold) {
        val intent = ScrollIntent(threshold)
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    val top = !grid.canScrollBackward
                    val dy = if (top && available.y > 0f) available.y else consumed.y
                    val next = intent.onDrag(dy, top, hidden)
                    if (next != hidden) update(next)
                }
                return Offset.Zero
            }
        }
    }
}

/** Scrolling is opt-in for this view only. A manual drag cancels the scroll mutation. */
@Composable
private fun AutoScroll(grid: LazyStaggeredGridState, onStop: () -> Unit) {
    val speed = with(LocalDensity.current) { 36.dp.toPx() }
    LaunchedEffect(grid) {
        try {
            grid.scroll {
                var last = withFrameNanos { it }
                while (grid.canScrollForward) {
                    val now = withFrameNanos { it }
                    scrollBy(speed * (now - last).coerceAtMost(100_000_000L) / 1_000_000_000f)
                    last = now
                }
            }
        } finally {
            onStop()
        }
    }
}

@Composable
private fun Waterfall(images: ImageLoader, browser: SmbBrowser, photos: List<Photo>,
                      grid: LazyStaggeredGridState, columns: Int, padding: PaddingValues,
                      modifier: Modifier, onPhoto: (Int) -> Unit) {
    val ratios = remember(browser) { mutableMapOf<String, Float>() }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns), state = grid, modifier = modifier.fillMaxSize(),
        contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalItemSpacing = 6.dp,
    ) {
        itemsIndexed(photos, key = { _, photo -> photo.path }) { index, photo ->
            var ratio by remember(photo) { mutableFloatStateOf(ratios[photo.path] ?: 0.8f) }
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable { onPhoto(index) }) {
                PhotoImage(images, PhotoSource(browser, photo), full = false, onRatio = { value ->
                    ratios[photo.path] = value
                    ratio = value
                })
            }
        }
    }
}
