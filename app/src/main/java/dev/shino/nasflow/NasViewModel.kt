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
    var folder by mutableStateOf(Folder())
        private set
    var listing by mutableStateOf<Listing?>(null)
        private set
    var error by mutableStateOf<String?>(null)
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
        val current = listing ?: return
        if (order == next) return
        order = next
        // Share one ordered list with the full-screen pager. No new SMB listing is needed.
        loading?.cancel()
        loading = viewModelScope.launch {
            val photos = withContext(Dispatchers.Default) { current.photos.sortedWith(next.comparator()) }
            ensureActive()
            listing = current.copy(photos = photos, order = next)
        }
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
        openDisk(server, folder)
    }

    private fun openDisk(server: Server, target: Folder = Folder()) {
        closeDisk()
        browser = SmbBrowser(server)
        navigate(target)
    }

    fun navigate(target: Folder) {
        val active = browser ?: return
        loading?.cancel()
        folder = target
        listing = null
        error = null
        loading = viewModelScope.launch {
            try {
                val result = active.list(target, order)
                ensureActive()
                listing = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                error = connectionError(e)
            }
        }
    }

    fun up() {
        when {
            browser == null -> leave()
            !folder.isRoot -> navigate(folder.parent())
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
        loading?.cancel()
        browser?.let { old ->
            // SMB logoff is blocking and must also run when the ViewModel is being cleared.
            CoroutineScope(Dispatchers.IO).launch { old.close() }
        }
        browser = null
        listing = null
        error = null
    }

    override fun onCleared() { leave() }
}
