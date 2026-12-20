package dev.shino.nasflow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(
                primary = Color(0xFF8BDBC3), onPrimary = Color(0xFF00382D),
                primaryContainer = Color(0xFF174C41), onPrimaryContainer = Color(0xFFBCF4DD),
                surface = Color(0xFF111714), surfaceContainer = Color(0xFF1C2622),
                onSurface = Color(0xFFE5EFE8), onSurfaceVariant = Color(0xFFBBCBC4),
            ) else lightColorScheme(
                primary = Color(0xFF116858), onPrimary = Color.White,
                primaryContainer = Color(0xFFD8F2E5), onPrimaryContainer = Color(0xFF124F42),
                surface = Color(0xFFF6F7F3), surfaceContainer = Color.White,
                onSurface = Color(0xFF172520), onSurfaceVariant = Color(0xFF52665E),
            )
            MaterialTheme(colorScheme = colors) { NasFlow() }
        }
    }
}

@Composable
private fun NasFlow(vm: NasViewModel = viewModel()) {
    val snack = remember { SnackbarHostState() }
    val browser = vm.browser
    val editing = vm.editing
    val picker = vm.sharePicker
    val stack = vm.folderStack
    val page = stack.current
    val listing = page.listing
    var immersive by remember(browser, page) { mutableStateOf(false) }
    var selected by remember(browser, page, listing) { mutableStateOf<Int?>(null) }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snack.showSnackbar(it)
            vm.message = null
        }
    }
    // Closing a photo over an immersive grid must not restore the status bar.
    if (immersive || selected != null) HideStatusBar()
    BackHandler(enabled = editing != null || browser != null || picker != null) {
        when {
            selected != null -> selected = null
            editing != null -> if (!vm.busy) vm.editing = null
            else -> vm.up()
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { insets ->
        // The browser uses stable insets and draws its controls over the grid.
        Box(Modifier.fillMaxSize().then(if (browser != null) Modifier else Modifier.padding(insets))) {
            when {
                editing != null -> key(editing.id) { ServerEditor(vm, editing) }
                browser != null -> key(stack) {
                    val pageStates = rememberSaveableStateHolder()
                    val stateKey = page.stateKey
                    DisposableEffect(page) {
                        // Retain covered pages, but don't keep scroll state for popped branches.
                        onDispose { if (page !in stack) pageStates.removeState(stateKey) }
                    }
                    pageStates.SaveableStateProvider(stateKey) {
                        BrowserScreen(vm, browser, page, viewerOpen = selected != null, immersive = immersive,
                            onImmersiveChange = { immersive = it }, onPhoto = { selected = it })
                    }
                }
                picker != null -> SharePickerScreen(vm, picker)
                vm.busy -> Loading()
                vm.storageFailed -> Notice("无法读取已保存的连接", "重试", vm::restore)
                else -> ServersScreen(vm)
            }
        }
    }
    val start = selected
    if (start != null && browser != null && listing != null) {
        PhotoViewer(vm.images, browser, listing.photos, start) { selected = null }
    }
}

@Composable
internal fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
internal fun Notice(message: String, action: String? = null, onClick: () -> Unit = {}) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null) {
                Spacer(Modifier.height(16.dp))
                Button(onClick = onClick) { Text(action) }
            }
        }
    }
}
