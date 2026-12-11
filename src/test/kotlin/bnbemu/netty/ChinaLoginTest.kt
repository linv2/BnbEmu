package bnbemu.netty

import bnbemu.codec.unpackSsdBlock
import bnbemu.data.ItemDefCatalog
import bnbemu.data.ItemDefEntry
import bnbemu.handler.AskFirstSession
import bnbemu.packet.CN_MULTI_SERVERS
import bnbemu.packet.ConnEstablished
import bnbemu.packet.MultiServerInit
import bnbemu.packet.ResConnectToSvr
import bnbemu.packet.loginServers
import bnbemu.packet.multisvrInfoStream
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
 * - op1 login 条目与 op7 通告端口按客户端类型（3838/3848）；
 * - china op1 服务器组恒 6 组（区服选择窗硬编码读 6 条，mCnt=1 时 vector
 *   越界崩溃）且包尾多一个 u8；english mCnt=1、无尾字节，逐字节不变；
 * - china op60 物品条目每条末尾多一个 u8（config7），english 不补。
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
    fun `china op1 服务器组 6 组且包尾多一个 u8`() {
        val info = multisvrInfoStream(CN_MULTI_SERVERS, loginServers(CN_TCP_PORT), 0)
        assertEquals(6, info[0].toInt(), "mCnt 必须为 6，否则区服选择窗 vector 越界崩溃")
        assertEquals(
            (1..6).map { "Server $it" }, CN_MULTI_SERVERS.map { it.name },
        )
        assertEquals(List(6) { "Main Server" }, CN_MULTI_SERVERS.map { it.label })

        fun body(pkt: PKT): ByteArray {
            val buf = Unpooled.buffer()
            pkt.encode(SendPacketBase(buf))
            val bytes = ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
            buf.release()
            return bytes
        }
        val cn = body(
            MultiServerInit(
                multiServers = CN_MULTI_SERVERS,
                loginServers = loginServers(CN_TCP_PORT),
                china = true,
            ),
        )
        val cnNoTail = body(
            MultiServerInit(
                multiServers = CN_MULTI_SERVERS,
                loginServers = loginServers(CN_TCP_PORT),
            ),
        )
        assertEquals(cnNoTail.size + 1, cn.size, "china op1 包尾多一个字节")
        // 末两字节均为 Encode1(0)=0x5A（flag2 + china 尾部 u8）
        assertEquals(0x5A.toByte(), cn[cn.size - 2])
        assertEquals(0x5A.toByte(), cn[cn.size - 1])
        // english 默认形态不变：mCnt=1
        val enInfo = multisvrInfoStream(
            listOf(bnbemu.packet.MultiServerEntry(name = "PopTag", label = "Main Server")),
            loginServers(EN_TCP_PORT), 0,
        )
        assertEquals(1, enInfo[0].toInt())
    }

    @Test
    fun `china op60 每条物品定义多一个 u8`() {
        val items = listOf(
            ItemDefEntry(itemId = 1, category = 15, name = "Dao", desc = "刀"),
            ItemDefEntry(itemId = 2, category = 3, name = "x", desc = "y", flags = 7, status = 1),
            ItemDefEntry(itemId = 3, category = 1, name = "abc", desc = ""),
        )
        val en = unpackSsdBlock(ItemDefCatalog.buildBlock(items, compress = false))
        val cn = unpackSsdBlock(ItemDefCatalog.buildBlock(items, compress = false, china = true))
        assertEquals(en.size + items.size, cn.size, "china 每条多 1B")
        // 逐条比对：china 条目 = english 条目 + 0x00
        var ePos = 2
        var cPos = 2
        fun entryLen(plain: ByteArray, pos: Int): Int {
            var p = pos + 4 + 1
            val nameLen = plain[p].toInt() and 0xFF or ((plain[p + 1].toInt() and 0xFF) shl 8) or
                ((plain[p + 2].toInt() and 0xFF) shl 16) or ((plain[p + 3].toInt() and 0xFF) shl 24)
            p += 4 + nameLen + 12
            val descLen = plain[p].toInt() and 0xFF or ((plain[p + 1].toInt() and 0xFF) shl 8) or
                ((plain[p + 2].toInt() and 0xFF) shl 16) or ((plain[p + 3].toInt() and 0xFF) shl 24)
            p += 4 + descLen + 2 + 1
            return p - pos
        }
        repeat(items.size) {
            val len = entryLen(en, ePos)
            assertTrue(
                en.copyOfRange(ePos, ePos + len)
                    .contentEquals(cn.copyOfRange(cPos, cPos + len)),
                "条目本体逐字节一致",
            )
            assertEquals(0.toByte(), cn[cPos + len], "china 条目尾部 u8=0")
            ePos += len
            cPos += len + 1
        }
        assertEquals(en.size, ePos)
        assertEquals(cn.size, cPos)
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
