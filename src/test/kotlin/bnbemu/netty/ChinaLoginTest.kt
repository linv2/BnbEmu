package bnbemu.netty

import bnbemu.handler.AskFirstSession
import bnbemu.packet.ConnEstablished
import bnbemu.packet.ResConnectToSvr
import bnbemu.packet.loginServers
import bnbemu.utils.CN_TCP_PORT
import bnbemu.utils.CN_VER
import bnbemu.utils.EN_TCP_PORT
import bnbemu.utils.Ver
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * nation=china 客户端登录支持（2026-12-11 REA + 真机，china-login-findings.md）：
 * - banner 版本精确相等：english 18 / china 63，双端口区分；
 * - china 首连握手期望 193→2→67→61→1→51，english 193→2→67→1→51 不变；
 * - op0 载荷 english 22B / china 30B（opcode 已消费时 readableBytes 20/28）；
 * - op1 login 条目与 op7 通告端口按客户端类型（3838/3848）。
 */
class ChinaLoginTest {

    private fun bannerVersions(version: Int): Pair<Int, Int> {
        val ch = EmbeddedChannel(Encoder())
        assertTrue(ch.writeOutbound(ConnEstablished(version)))
        val buf = ch.readOutbound<ByteBuf>()
        try {
            val bytes = ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
            // 帧 = [0x00][len:2 BE][20B body 明文]，body = u8(0) u16(min) u16(cur) ...
            fun e2(off: Int) = ((bytes[off].toInt() and 0xFF) shl 8) or
                (bytes[off + 1].toInt() and 0xFF)
            return e2(4) to e2(6)
        } finally {
            buf.release()
            ch.close()
        }
    }

    @Test
    fun `banner 版本 english 18 china 63`() {
        assertEquals(Ver to Ver, bannerVersions(Ver))
        assertEquals(CN_VER to CN_VER, bannerVersions(CN_VER))
        assertEquals(18, Ver)
        assertEquals(63, CN_VER)
    }

    private fun firstSessionOps(payloadBytes: Int, presetChina: Boolean = false): Pair<ClientSocket, List<Int>> {
        OpcodeManager // ensure send opcodes registered
        val socket = ClientSocket().apply { isChinaClient = presetChina }
        val channel = EmbeddedChannel(socket)
        val buf = Unpooled.wrappedBuffer(ByteArray(payloadBytes))
        with(AskFirstSession) { buf.handle(socket) }
        val ops = generateSequence { channel.readOutbound<PKT>() }
            .map { OpcodeManager.getSendOp(it.javaClass) }
            .toList()
        channel.close()
        return socket to ops
    }

    @Test
    fun `english 首连序列不变 无 op61`() {
        val (socket, ops) = firstSessionOps(payloadBytes = 20)
        assertFalse(socket.isChinaClient)
        assertEquals(listOf(193, 2, 67, 1, 51), ops)
    }

    @Test
    fun `china op0 30B 首连序列含 op61`() {
        val (socket, ops) = firstSessionOps(payloadBytes = 28)
        assertTrue(socket.isChinaClient, "op0 载荷 28B（总 30B）应判定 china")
        assertEquals(listOf(193, 2, 67, 61, 1, 51), ops)
    }

    @Test
    fun `china 端口预置标志首连序列含 op61`() {
        val (_, ops) = firstSessionOps(payloadBytes = 20, presetChina = true)
        assertEquals(listOf(193, 2, 67, 61, 1, 51), ops)
    }

    @Test
    fun `op1 login 条目端口按客户端类型 flag 全覆盖`() {
        assertEquals(List(7) { EN_TCP_PORT }, loginServers(EN_TCP_PORT).map { it.port })
        assertEquals(List(7) { CN_TCP_PORT }, loginServers(CN_TCP_PORT).map { it.port })
        assertEquals((0..6).toList(), loginServers(CN_TCP_PORT).map { it.flag })
    }

    @Test
    fun `op7 通告端口按参数编码`() {
        fun lastE2(pkt: PKT): Int {
            val buf = Unpooled.buffer()
            pkt.encode(SendPacketBase(buf))
            val bytes = ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
            buf.release()
            val n = bytes.size
            return (((bytes[n - 2].toInt() and 0xFF) shl 8) or
                (bytes[n - 1].toInt() and 0xFF)) xor 0xA569
        }
        assertEquals(EN_TCP_PORT, lastE2(ResConnectToSvr(true, 10, 2)))
        assertEquals(CN_TCP_PORT, lastE2(ResConnectToSvr(true, 10, 2, port = CN_TCP_PORT)))
    }
}
