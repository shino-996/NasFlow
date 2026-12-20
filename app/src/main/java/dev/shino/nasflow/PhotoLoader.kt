package dev.shino.nasflow

import android.app.Application
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path.Companion.toOkioPath
import okio.buffer

class NasFlowApp : Application() {
    val images by lazy {
        ImageLoader.Builder(this)
            .fetcherCoroutineContext(Dispatchers.IO)
            .diskCache {
                DiskCache.Builder().directory(cacheDir.resolve("photos").toOkioPath())
                    .maxSizeBytes(384L * 1024 * 1024).build()
            }
            .components { add(SmbFetcherFactory()) }
            .build()
    }
}

internal data class PhotoSource(val browser: SmbBrowser, val photo: Photo) {
    val key get() = photo.key(browser.server.id, browser.server.share)
}

private class SmbFetcherFactory : Fetcher.Factory<PhotoSource> {
    // Serialize requests for the same file (a tile and its full-screen view can overlap).
    private val locks = Array(64) { Mutex() }

    override fun create(data: PhotoSource, options: coil3.request.Options, imageLoader: ImageLoader) = Fetcher {
        val cache = checkNotNull(imageLoader.diskCache)
        val key = data.key
        locks[key.hashCode().and(Int.MAX_VALUE) % locks.size].withLock {
            val hit = cache.openSnapshot(key)
            val snapshot = hit ?: download(cache, key, data)
            SourceFetchResult(
                source = ImageSource(file = snapshot.data, fileSystem = cache.fileSystem,
                    diskCacheKey = key, closeable = snapshot),
                mimeType = null,
                dataSource = if (hit != null) DataSource.DISK else DataSource.NETWORK,
            )
        }
    }

    private suspend fun download(cache: DiskCache, key: String, data: PhotoSource): DiskCache.Snapshot {
        val editor = checkNotNull(cache.openEditor(key))
        try {
            cache.fileSystem.sink(editor.data).buffer().outputStream().use { output ->
                data.browser.copyPhoto(data.photo, output)
            }
        } catch (t: Throwable) {
            editor.abort()
            throw t
        }
        return checkNotNull(editor.commitAndOpenSnapshot())
    }
}
