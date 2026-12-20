package dev.shino.nasflow

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit

private fun newClient() = SMBClient(SmbConfig.builder()
    .withTimeout(20, TimeUnit.SECONDS)
    .withReadBufferSize(256 * 1024)
    .build())

private fun Server.login(connection: Connection) = connection.authenticate(
    if (user.isEmpty()) AuthenticationContext.anonymous()
    else AuthenticationContext(user, password.toCharArray(), domain)
)

// The short-lived IPC connection is separate from the disk session. Closing it also
// releases the named pipe. A NAS can allow file access but deny this operation.
internal suspend fun listShares(server: Server): List<String> = withContext(Dispatchers.IO) {
    newClient().use { smb ->
        val connection = shareStep("连接 NAS") { smb.connect(server.host, server.port) }
        val session = shareStep("登录 SMB") { server.login(connection) }
        currentCoroutineContext().ensureActive()
        enumerateShares(session, server.host)
    }
}

/** One shared session per open server. All blocking operations run off the main thread. */
internal class SmbBrowser(val server: Server) {
    private val downloads = Semaphore(3)
    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var disk: DiskShare? = null
    private var closed = false

    @Synchronized
    private fun share(): DiskShare {
        check(!closed)
        disk?.takeIf { it.isConnected && connection?.isConnected == true }?.let { return it }
        disconnect()
        val smb = newClient()
        client = smb
        try {
            val conn = smb.connect(server.host, server.port)
            connection = conn
            val session = server.login(conn)
            return (session.connectShare(server.share) as DiskShare).also { disk = it }
        } catch (e: Exception) {
            disconnect()
            throw e
        }
    }

    private fun disconnect() {
        client?.close()
        disk = null
        connection = null
        client = null
    }

    @Synchronized
    fun close() {
        closed = true
        disconnect()
    }

    suspend fun list(folder: Folder, order: PhotoOrder): Listing = withContext(Dispatchers.IO) {
        val entries = share().list(folder.remotePath(server.root))
        val dirs = mutableListOf<String>()
        val photos = mutableListOf<Photo>()
        val context = currentCoroutineContext()
        for (entry in entries) {
            context.ensureActive()
            val name = entry.fileName
            if (!validName(name) || name.startsWith(".") || name == "@eaDir") continue
            val flags = entry.fileAttributes
            if (flags and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) continue
            if (flags and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L) {
                dirs.add(name)
            } else if (isPhoto(name) && entry.endOfFile > 0L) {
                photos.add(Photo(folder.child(name).remotePath(server.root), entry.endOfFile,
                    entry.lastWriteTime.toEpochMillis(), entry.creationTime?.toEpochMillis()))
            }
        }
        dirs.sortWith(String.CASE_INSENSITIVE_ORDER)
        photos.sortWith(order.comparator())
        Listing(dirs, photos, order)
    }

    suspend fun copyPhoto(photo: Photo, output: OutputStream) = downloads.withPermit {
        withContext(Dispatchers.IO) {
            val context = currentCoroutineContext()
            share().openFile(
                photo.path, setOf(AccessMask.FILE_READ_DATA), setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            ).use { file ->
                file.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var received = 0L
                    while (received < photo.bytes) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count <= 0) throw IOException("Incomplete image")
                        received += count
                        if (received > photo.bytes) throw IOException("Image changed during transfer")
                        output.write(buffer, 0, count)
                    }
                }
            }
        }
    }
}

private fun Exception.smbFailure() = generateSequence<Throwable>(this) { it.cause }
    .filterIsInstance<SMBApiException>().firstOrNull()

internal fun Exception.isUnavailableFolder(): Boolean {
    val failure = smbFailure() ?: return false
    if (failure.failedCommand != SMB2MessageCommandCode.SMB2_CREATE &&
        failure.failedCommand != SMB2MessageCommandCode.SMB2_QUERY_DIRECTORY) return false
    return when (failure.status) {
        NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
        NtStatus.STATUS_NO_SUCH_FILE, NtStatus.STATUS_NOT_A_DIRECTORY -> true
        else -> false
    }
}

internal fun connectionError(error: Exception): String {
    return when (val status = error.smbFailure()?.status?.name) {
        "STATUS_LOGON_FAILURE", "STATUS_WRONG_PASSWORD", "STATUS_NO_SUCH_USER" -> "登录失败，请检查账号、密码和域名。"
        "STATUS_ACCESS_DENIED" -> "没有读取权限，请检查 NAS 的共享权限。"
        "STATUS_BAD_NETWORK_NAME" -> "找不到共享，请检查共享名。"
        "STATUS_OBJECT_PATH_NOT_FOUND", "STATUS_OBJECT_NAME_NOT_FOUND", "STATUS_NOT_A_DIRECTORY" -> "找不到目录，请检查路径是否存在。"
        null -> "连接失败，请确认手机能访问 NAS，且主机、端口与 SMB 服务正常。"
        else -> "NAS 返回错误：$status"
    }
}
