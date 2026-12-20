package dev.shino.nasflow

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One stack per open share. Pages retain metadata, never SMB sessions or decoded images. */
internal class FolderStack {
    private val pages = mutableStateListOf(FolderPage(Folder()))
    val current get() = pages.last()

    operator fun contains(page: FolderPage) = page in pages

    fun enter(name: String): Boolean {
        val parent = current
        if (parent.listing?.folders?.contains(name) != true) return false
        pages.add(FolderPage(parent.folder.child(name)))
        return true
    }

    fun enterAllPhotos(): Boolean {
        val parent = current
        if (parent.recursive || parent.listing?.folders.isNullOrEmpty()) return false
        pages.add(FolderPage(parent.folder, recursive = true))
        return true
    }

    fun pop(): Boolean {
        if (pages.size == 1) return false
        pages.removeAt(pages.lastIndex)
        return true
    }
}

internal class FolderPage(val folder: Folder, val recursive: Boolean = false) {
    val stateKey = if (recursive) "all:${folder.relative}" else "folder:${folder.relative}"
    var progress by mutableStateOf(ScanProgress())
    var listing by mutableStateOf<Listing?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var showFolders by mutableStateOf(true)

    fun startLoading() {
        progress = ScanProgress()
        listing = null
        error = null
    }

    fun loaded(result: Listing) {
        listing = result
        error = null
        showFolders = result.folders.isNotEmpty() && (showFolders || result.photos.isEmpty())
    }

    fun failed(message: String) {
        error = message
    }
}
