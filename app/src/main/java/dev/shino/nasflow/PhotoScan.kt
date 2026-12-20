package dev.shino.nasflow

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class ScanProgress(val directories: Int = 0, val photos: Int = 0, val skipped: Int = 0)

/** Walk only children returned by the normal, filtered SMB listing. Never fetch image bytes here. */
internal suspend fun scanPhotos(
    root: Folder,
    order: PhotoOrder,
    onProgress: suspend (ScanProgress) -> Unit,
    read: suspend (Folder, PhotoOrder) -> Listing,
): Listing = withContext(Dispatchers.Default) {
    val pending = ArrayDeque<Folder>()
    pending.addLast(root)
    val photos = ArrayList<Photo>()
    var directories = 0
    var skipped = 0
    while (pending.isNotEmpty()) {
        ensureActive()
        val folder = pending.removeLast()
        val entries = try {
            read(folder, order)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A missing/denied branch is local. Root, authentication and transport failures are not.
            if (folder == root || !e.isUnavailableFolder()) throw e
            skipped++
            null
        }
        ensureActive()
        if (entries != null) {
            photos.addAll(entries.photos)
            for (name in entries.folders.asReversed()) {
                ensureActive()
                pending.addLast(folder.child(name))
            }
        }
        directories++
        onProgress(ScanProgress(directories, photos.size, skipped))
    }
    ensureActive()
    photos.sortWith(order.comparator())
    Listing(emptyList(), photos, order)
}
