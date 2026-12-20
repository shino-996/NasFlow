package dev.shino.nasflow

import com.rapid7.client.dcerpc.RPCException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ShareDiscoveryTest {
    @Test fun explicitServerRequestUsesUncAndAlignedLevelOneContainer() {
        for (host in listOf("nas", "nas1", "192.168.1.8")) {
            val input = ByteBuffer.wrap(NamedShareRequest(host).stub).order(ByteOrder.LITTLE_ENDIAN)
            val unc = "\\\\$host\u0000"
            assertTrue(input.int != 0)
            assertEquals(unc.length, input.int)
            assertEquals(0, input.int)
            assertEquals(unc.length, input.int)
            val chars = ByteArray(unc.length * 2)
            input.get(chars)
            assertEquals(unc, String(chars, Charsets.UTF_16LE))
            while (input.position() % 4 != 0) assertEquals(0, input.get().toInt())
            assertEquals(1, input.int)
            assertEquals(1, input.int)
            assertTrue(input.int != 0)
            assertEquals(0, input.int)
            assertEquals(0, input.int)
            assertEquals(-1, input.int)
            assertEquals(0, input.int)
            assertFalse(input.hasRemaining())
        }
    }

    @Test fun pagingPreservesUnsignedResumeHandle() {
        val bytes = NamedShareRequest("nas", 0x80000001L).stub
        val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(input.getInt(bytes.size - 8) != 0)
        assertEquals(0x80000001L, input.getInt(bytes.size - 4).toLong() and 0xffffffffL)
    }

    @Test fun applicationErrorsMustNotOpenAnotherPipe() {
        val badParameter = ShareFailure("读取共享列表", RPCException("NetrShareEnum", 87))
        val denied = ShareFailure("读取共享列表", RPCException("NetrShareEnum", 5))
        assertFalse(badParameter.retryTransport)
        assertFalse(badParameter.denied)
        assertTrue(shareFailureMessage(badParameter).contains("RPC 87"))
        assertFalse(denied.retryTransport)
        assertTrue(denied.denied)
        assertTrue(ShareFailure("绑定 srvsvc", IOException()).retryTransport)
    }
}
