package dev.shino.nasflow

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.NamedPipe
import com.hierynomus.smbj.share.PipeShare
import com.rapid7.client.dcerpc.Interface
import com.rapid7.client.dcerpc.RPCException
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.RPCTransport
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import com.rapid7.client.dcerpc.transport.exceptions.RPCFaultException
import com.rapid7.helper.smbj.io.SMB2Exception
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.EOFException
import java.io.IOException

// Keep SMBJ in charge of the negotiated session. Separate pipe writes and reads
// also work on servers that don't implement the combined PIPE_TRANSCEIVE ioctl.
private class SrvsvcTransport(private val pipe: NamedPipe) : RPCTransport() {
    override fun transact(packetOut: ByteArray, packetIn: ByteArray): Int {
        write(packetOut)
        return read(packetIn)
    }

    override fun write(packetOut: ByteArray) {
        if (pipe.write(packetOut) != packetOut.size) throw IOException("Short RPC write")
    }

    override fun read(packetIn: ByteArray): Int {
        val size = pipe.read(packetIn)
        if (size <= 0) throw EOFException()
        return size
    }
}

private const val ERROR_ACCESS_DENIED = 5
private const val ERROR_INVALID_PARAMETER = 87
private const val ERROR_NOT_SUPPORTED = 50
private const val ERROR_INVALID_LEVEL = 124

internal class ShareFailure(val stage: String, cause: Exception) : IOException(stage, cause) {
    private val chain = generateSequence<Throwable>(cause) { it.cause }.take(10).toList()
    val denied = chain.any {
        when (it) {
            is SMBApiException -> it.status == NtStatus.STATUS_ACCESS_DENIED
            is SMB2Exception -> it.status == NtStatus.STATUS_ACCESS_DENIED
            is RPCException -> it.returnValue == ERROR_ACCESS_DENIED
            is RPCFaultException -> it.rpcFaultValue == ERROR_ACCESS_DENIED
            else -> false
        }
    }
    // An RPC result means the pipe worked. Reopening it cannot repair a request
    // parameter and can replace the real error with an unrelated SMB failure.
    val retryTransport = !denied && chain.none { it is RPCException || it is RPCFaultException }

    // Never display the raw exception: SMB exceptions can include server and account details.
    fun diagnostic(): String {
        val code = chain.firstNotNullOfOrNull {
            when (it) {
                is SMBApiException -> it.status?.name
                is SMB2Exception -> it.status?.name
                is RPCException -> "RPC ${it.returnValue}"
                is RPCFaultException -> "RPC fault ${it.rpcFaultValue}"
                else -> null
            }
        } ?: chain.last().javaClass.simpleName
        return "$stage：$code"
    }
}

internal inline fun <T> shareStep(stage: String, block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    throw ShareFailure(stage, e)
}

private suspend fun readShares(transport: RPCTransport, host: String): List<String> {
    val service = ServerService(transport)
    try {
        return shareStep("读取共享列表") {
            service.getShares1().mapNotNull { entry ->
                entry?.netName?.trimEnd('\u0000')?.takeIf { visibleDiskShare(it, entry.type) }
            }
        }
    } catch (first: ShareFailure) {
        currentCoroutineContext().ensureActive()
        return when ((first.cause as? RPCException)?.returnValue) {
            ERROR_INVALID_PARAMETER -> shareStep("指定 NAS 名称读取共享") { namedDiskShares(transport, host) }
            ERROR_NOT_SUPPORTED, ERROR_INVALID_LEVEL -> shareStep("读取共享名") {
                service.getShares0().mapNotNull { entry ->
                    entry?.netName?.trimEnd('\u0000')?.takeIf { validName(it) && !it.endsWith('$') }
                }
            }
            else -> throw first
        }
    }
}

internal suspend fun enumerateShares(session: Session, host: String): List<String> {
    val ipc = shareStep("连接 IPC$") { session.connectShare("IPC$") as PipeShare }
    val names = try {
        val pipe = shareStep("打开 srvsvc") {
            ipc.open("srvsvc", SMB2ImpersonationLevel.Impersonation,
                setOf(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), emptySet(),
                setOf(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OPEN, emptySet())
        }
        pipe.use {
            val transport = SrvsvcTransport(it)
            shareStep("绑定 srvsvc") { transport.bind(Interface.SRVSVC_V3_0, Interface.NDR_32BIT_V2) }
            currentCoroutineContext().ensureActive()
            readShares(transport, host)
        }
    } catch (first: ShareFailure) {
        currentCoroutineContext().ensureActive()
        if (!first.retryTransport) throw first
        // Keep the original transport for servers that require pipe transactions.
        try {
            val transport = shareStep("兼容连接") { SMBTransportFactories.SRVSVC.getTransport(session) }
            readShares(transport, host)
        } catch (second: ShareFailure) {
            first.addSuppressed(second)
            throw first
        }
    }
    return names.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
}

internal fun shareFailureMessage(e: Exception): String {
    if (e !is ShareFailure) return "读取共享失败：${e.javaClass.simpleName}。可手动输入共享名。"
    val details = (listOf(e) + e.suppressed.filterIsInstance<ShareFailure>()).joinToString("\n") { it.diagnostic() }
    val hint = when {
        e.stage == "连接 NAS" || e.stage == "登录 SMB" -> connectionError(e)
        e.denied -> "NAS 拒绝列出共享。可手动打开已获授权的共享，不必重新添加账号。"
        (e.cause as? RPCException)?.returnValue == ERROR_INVALID_PARAMETER ->
            "NAS 不接受列出共享的请求参数。可点「手动输入」直接打开共享。"
        else -> "共享列表不可用。如果已知共享名，可点上方「手动输入」直接打开。"
    }
    return "$hint\n\n$details"
}
