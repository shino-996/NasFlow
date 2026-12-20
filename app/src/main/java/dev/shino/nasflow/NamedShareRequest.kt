package dev.shino.nasflow

import com.rapid7.client.dcerpc.RPCException
import com.rapid7.client.dcerpc.io.PacketOutput
import com.rapid7.client.dcerpc.io.ndr.Alignment
import com.rapid7.client.dcerpc.mssrvs.messages.NetrShareEnumRequest.NetShareEnumRequest1
import com.rapid7.client.dcerpc.objects.WChar
import com.rapid7.client.dcerpc.transport.RPCTransport
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

private const val MAX_PREFERRED_LENGTH = 0xffff_ffffL
private const val ERROR_MORE_DATA = 234

// MS-SRVS 3.1.4.8. The library always sends a null ServerName. Some NAS servers
// require an explicit UNC server name, even though we already have an SMB session.
internal class NamedShareRequest(host: String, private val resume: Long? = null) :
    NetShareEnumRequest1(MAX_PREFERRED_LENGTH, resume) {
    private val serverName = WChar.NullTerminated.of("\\\\$host")

    override fun marshal(out: PacketOutput) {
        out.writeReferentID()
        out.writeMarshallable(serverName)
        out.align(Alignment.FOUR)
        val level = shareEnumLevel.infoLevel
        out.writeInt(level)
        out.writeInt(level) // SHARE_ENUM_UNION discriminator
        out.writeReferentID()
        out.writeInt(0) // Empty SHARE_INFO_1_CONTAINER
        out.writeNull()
        out.writeInt(MAX_PREFERRED_LENGTH)
        if (out.writeReferentID(resume)) out.writeInt(checkNotNull(resume))
    }
}

internal suspend fun namedDiskShares(transport: RPCTransport, host: String): List<String> {
    val names = mutableListOf<String>()
    val seen = mutableSetOf<Long>()
    var resume: Long? = null
    while (true) {
        currentCoroutineContext().ensureActive()
        val page = transport.call(NamedShareRequest(host, resume))
        val code = page.returnValue
        if (code != 0 && code != ERROR_MORE_DATA) throw RPCException("NetrShareEnum[1]", code)
        // Retry a truncated one-shot response with paging enabled. Never combine
        // that partial first response with the restarted enumeration.
        if (code == ERROR_MORE_DATA && resume == null && page.resumeHandle == null) {
            resume = 0L
            continue
        }
        page.shareEnumStruct?.shareInfoContainer?.buffer?.forEach { entry ->
            val name = entry.netName?.value?.trimEnd('\u0000') ?: return@forEach
            if (visibleDiskShare(name, entry.type)) names.add(name)
        }
        if (code == 0) return names
        val next = page.resumeHandle
        if (next == null || next == 0L || !seen.add(next)) throw IOException("Invalid share cursor")
        resume = next
    }
}
