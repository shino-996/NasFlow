package dev.shino.nasflow

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlin.math.abs

@Composable
internal fun ImmersiveSystemBars() {
    val view = LocalView.current
    val window = checkNotNull(LocalActivity.current).window
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, view)
        val previous = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = previous
        }
    }
}

@Composable
internal fun PhotoViewer(images: ImageLoader, browser: SmbBrowser, photos: List<Photo>, start: Int, close: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { photos.size }
    var controls by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { photos[it].path }) { page ->
            ZoomablePhoto(images, PhotoSource(browser, photos[page]), close) { controls = !controls }
        }
        if (controls) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .54f)).displayCutoutPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.Default.Close, "返回瀑布流", tint = Color.White) }
                Text(photos[pager.currentPage].name, modifier = Modifier.weight(1f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = Color.White)
                Text("${pager.currentPage + 1} / ${photos.size}", Modifier.padding(horizontal = 12.dp),
                    color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ZoomablePhoto(images: ImageLoader, source: PhotoSource, close: () -> Unit, toggle: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    var ratio by remember { mutableFloatStateOf(1f) }
    fun move(next: Float, position: Offset) {
        scale = next.coerceIn(1f, 6f)
        val width = minOf(bounds.width.toFloat(), bounds.height * ratio)
        val height = width / ratio
        val dx = ((width * scale - bounds.width) / 2).coerceAtLeast(0f)
        val dy = ((height * scale - bounds.height) / 2).coerceAtLeast(0f)
        offset = Offset(position.x.coerceIn(-dx, dx), position.y.coerceIn(-dy, dy))
    }
    val zoom = rememberTransformableState { change, pan, _ -> move(scale * change, offset + pan) }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { bounds = it }
        .transformable(state = zoom, canPan = { scale > 1f })
        .pointerInput(Unit) {
            detectTapGestures(onTap = { toggle() }, onDoubleTap = { point ->
                if (scale > 1f) move(1f, Offset.Zero)
                else move(2.5f, (Offset(size.width / 2f, size.height / 2f) - point) * 1.5f)
            })
        }
        .pointerInput(Unit) {
            // Observe only. Pinches and horizontal page turns belong to the other handlers.
            val threshold = 96.dp.toPx()
            awaitEachGesture {
                val start = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (scale > 1f) return@awaitEachGesture
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.singleOrNull() ?: break
                    if (!finger.pressed) {
                        val delta = finger.position - start.position
                        if (delta.y > threshold && delta.y > abs(delta.x) * 2) close()
                        break
                    }
                }
            }
        }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        }) { PhotoImage(images, source, full = true) { ratio = it } }
    }
}

@Composable
internal fun PhotoImage(images: ImageLoader, source: PhotoSource, full: Boolean, onRatio: (Float) -> Unit) {
    val context = LocalContext.current
    var failed by remember(source) { mutableStateOf(false) }
    var loading by remember(source) { mutableStateOf(true) }
    var retry by remember(source) { mutableIntStateOf(0) }
    val request = remember(source, full, context) {
        ImageRequest.Builder(context)
            .data(source)
            .memoryCacheKey("${source.key}:$full")
            .size(if (full) 3072 else 800)
            .build()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        key(retry) {
            AsyncImage(model = request, imageLoader = images, contentDescription = source.photo.name,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                onSuccess = {
                    loading = false
                    val image = it.result.image
                    if (image.width > 0 && image.height > 0) onRatio(image.width.toFloat() / image.height)
                },
                onError = { failed = true; loading = false })
        }
        if (full && loading) CircularProgressIndicator(color = Color.White)
        if (failed && !full) Icon(Icons.Default.BrokenImage, "图片加载失败")
        if (failed && full) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("图片加载失败或格式不受支持", color = Color.White)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { failed = false; loading = true; retry++ }) { Text("重试") }
            }
        }
    }
}
