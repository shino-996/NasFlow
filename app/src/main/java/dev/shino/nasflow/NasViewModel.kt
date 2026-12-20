package dev.shino.nasflow

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class NasViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ServerStore(app)
    val images = (app as NasFlowApp).images
    var servers by mutableStateOf(emptyList<Server>())
        private set
    var editing by mutableStateOf<Server?>(null)
    var busy by mutableStateOf(false)
        private set
    var storageFailed by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var browser by mutableStateOf<SmbBrowser?>(null)
        private set
    var folderStack by mutableStateOf(FolderStack())
        private set
    var order by mutableStateOf(PhotoOrder())
        private set
    var columns by mutableStateOf(defaultColumns)
        private set
    var sharePicker by mutableStateOf<Server?>(null)
        private set
    var shares by mutableStateOf<List<String>?>(null)
        private set
    var shareError by mutableStateOf<String?>(null)
        private set
    private var enumerating: Job? = null
    private var loading: Job? = null

    init { restore() }

    fun restore() = storageTask {
        storageFailed = true
        servers = store.load()
        columns = store.loadColumns()
        order = store.loadOrder()
        storageFailed = false
    }

    fun save(server: Server) = storageTask {
        val previous = editing?.id
        val updated = servers.filterNot { it.id == previous } + server
        store.save(updated)
        servers = updated
        editing = null
        open(server)
    }

    fun delete(server: Server) = storageTask {
        val updated = servers.filterNot { it.id == server.id }
        store.save(updated)
        servers = updated
        editing = null
    }

    fun clearCache() = storageTask {
        images.memoryCache?.clear()
        withContext(Dispatchers.IO) { images.diskCache?.clear() }
        message = "已清空图片缓存"
    }

    private fun storageTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "本地存储操作失败，请检查可用空间及设备密钥。"
            } finally {
                busy = false
            }
        }
    }

    fun changeOrder(next: PhotoOrder) {
        if (folderStack.current.listing == null || order == next) return
        order = next
        sortCurrentPage()
        viewModelScope.launch {
            try {
                store.saveOrder(next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "排序已更改，但无法保存到本机。"
            }
        }
    }

    // A child can change the global order while the parent listing is cached.
    private fun sortCurrentPage() {
        loading?.cancel()
        val page = folderStack.current
        val current = page.listing ?: return
        val next = order
        if (current.order == next) return
        loading = viewModelScope.launch {
            val photos = withContext(Dispatchers.Default) { current.photos.sortedWith(next.comparator()) }
            ensureActive()
            page.loaded(current.copy(photos = photos, order = next))
        }
    }

    fun changeColumns(count: Int) {
        if (count == columns || count !in columnRange) return
        columns = count
        viewModelScope.launch {
            try {
                store.saveColumns(count)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "列数已调整，但无法保存到本机。"
            }
        }
    }

    fun open(server: Server) {
        leave()
        if (server.share.isEmpty()) showShares(server) else openDisk(server)
    }

    fun showShares(server: Server) {
        closeDisk()
        if (sharePicker != null) return
        sharePicker = server
        reloadShares()
    }

    fun reloadShares() {
        val server = sharePicker ?: return
        enumerating?.cancel()
        shares = null
        shareError = null
        enumerating = viewModelScope.launch {
            try {
                val result = listShares(server)
                ensureActive()
                shares = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                shareError = shareFailureMessage(e)
            }
        }
    }

    fun chooseShare(name: String) {
        val server = sharePicker ?: return
        openDisk(server.atShare(name))
    }

    fun refresh() {
        val server = browser?.server ?: return
        openDisk(server, folderStack)
    }

    private fun openDisk(server: Server, stack: FolderStack = FolderStack()) {
        disconnect()
        folderStack = stack
        browser = SmbBrowser(server)
        loadCurrentPage()
    }

    fun openFolder(name: String) {
        if (folderStack.enter(name)) loadCurrentPage()
    }

    fun openAllPhotos() {
        if (folderStack.enterAllPhotos()) loadCurrentPage()
    }

    private fun loadCurrentPage() {
        val active = browser ?: return
        val page = folderStack.current
        loading?.cancel()
        page.startLoading()
        loading = viewModelScope.launch {
            try {
                val result = if (page.recursive) {
                    scanPhotos(page.folder, order, onProgress = { progress ->
                        withContext(Dispatchers.Main.immediate) { page.progress = progress }
                    }, read = active::list)
                } else {
                    active.list(page.folder, order)
                }
                ensureActive()
                page.loaded(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                page.failed(connectionError(e))
            }
        }
    }

    fun up() {
        when {
            browser == null -> leave()
            folderStack.pop() -> sortCurrentPage()
            sharePicker != null -> closeDisk()
            else -> leave()
        }
    }

    fun leave() {
        closeDisk()
        enumerating?.cancel()
        sharePicker = null
        shares = null
        shareError = null
    }

    private fun closeDisk() {
        disconnect()
        folderStack = FolderStack()
    }

    private fun disconnect() {
        loading?.cancel()
        browser?.let { old ->
            // SMB logoff is blocking and must also run when the ViewModel is being cleared.
            CoroutineScope(Dispatchers.IO).launch { old.close() }
        }
        browser = null
    }

    override fun onCleared() { leave() }
}
