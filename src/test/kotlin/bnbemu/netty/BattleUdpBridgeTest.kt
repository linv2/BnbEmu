package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.repository.InMemoryPlayerRepository
import bnbemu.server.Room
import bnbemu.service.PlayerService
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.channel.socket.DatagramPacket
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress

/**
 * 真人 UDP 端点学习与交叉探测测试（双真人移动不同步修复）：
 *   - 3839 op0 握手包的 userId 解析：载荷首字节 0x01 是前缀，userId 是其后 BE u32
 *   - 每局开局清空上一局的端点映射，Bot 探测不再发向旧端点
 *   - 多真人无 Bot 时，从对方中继端口交叉发探测帧
 */
class BattleUdpBridgeTest {

    private val epA = InetSocketAddress("222.247.17.3", 17162)
    private val epB = InetSocketAddress("222.247.17.3", 17163)
    private val epOld = InetSocketAddress("222.247.17.3", 13891)

    private lateinit var ch0: EmbeddedChannel
    private lateinit var ch1: EmbeddedChannel
    private lateinit var room: Room
    private val extraChannels = mutableListOf<EmbeddedChannel>()

    companion object {
        // 2026-12-11 13:45:55 真机抓包载荷（35B）：首字节 0x01 前缀，
        // 其后 BE u32 为 userId（10000 / 10001），两包仅第 5 字节不同。
        private const val OP0_PAYLOAD_A =
            "01 00 00 27 10 00 4D 00 00 27 10 C0 A8 01 FE 26 35 AC 1F 90 01 26 35 7F BB 1A 08 09 03 01 05 FF FF FF"
        private const val OP0_PAYLOAD_B =
            "01 00 00 27 11 00 4D 00 00 27 10 C0 A8 01 FE 25 8D AC 1F 90 01 25 8D 7F BB 1A 08 00 01 01 05 FF FF FF"

        @JvmStatic
        @BeforeAll
        fun initOpcodes() {
            OpcodeManager.init()
        }
    }

    @BeforeEach
    fun setUp() {
        PlayerService.repository = InMemoryPlayerRepository()
        BattleUdpBridge.resetSessionEndpoints()
        val cs0 = ClientSocket().apply { playerId = 10000 }
        val cs1 = ClientSocket().apply { playerId = 10001 }
        ch0 = EmbeddedChannel(cs0)
        ch1 = EmbeddedChannel(cs1)
        room = Room.enter(Room(executor = ch0.eventLoop()))
        PlayerService.registerProfile(PlayerProfile(userId = 10000, username = "a", charName = "a"))
        PlayerService.registerProfile(PlayerProfile(userId = 10001, username = "b", charName = "b"))
        room.slots[0].assignHuman(10000, cs0)
        room.slots[1].assignHuman(10001, cs1)
    }

    @AfterEach
    fun tearDown() {
        Room.leave()
        BattleUdpBridge.resetSessionEndpoints()
        extraChannels.forEach { it.finishAndReleaseAll() }
        extraChannels.clear()
        ch0.finishAndReleaseAll()
        ch1.finishAndReleaseAll()
    }

    private fun handshakeDatagram(payloadHex: String, sender: InetSocketAddress): DatagramPacket {
        val payload = payloadHex.split(" ").map { it.toInt(16).toByte() }.toByteArray()
        val bytes = ByteArray(2 + payload.size + 1)
        bytes[0] = (payload.size + 1).toByte() // Len：载荷 + CRC
        bytes[1] = 0 // opcode op0
        payload.copyInto(bytes, 2)
        bytes[bytes.size - 1] = 0xFF.toByte() // CRC（handler 不校验，取抓包原值）
        return DatagramPacket(Unpooled.wrappedBuffer(bytes), InetSocketAddress("127.0.0.1", 3839), sender)
    }

    @Test
    fun `3839 op0 handshake learns endpoint under the real userId`() {
        room.startGame()
        val udp = EmbeddedChannel(HandlerRouterUDP).also { extraChannels.add(it) }
        udp.writeInbound(handshakeDatagram(OP0_PAYLOAD_A, epA))
        udp.writeInbound(handshakeDatagram(OP0_PAYLOAD_B, epB))
        // 两真人端点都按各自 userId 学到（旧代码把两人记在同一垃圾 key 下，
        // 这里只会返回回落的单例端点一个）
        assertEquals(listOf(epA, epB), BattleUdpBridge.humanEndpointsForRoom(room))
    }

    @Test
    fun `new battle clears stale endpoints and relearns current ones`() {
        room.startGame()
        BattleUdpBridge.learnHumanEndpoint(epOld, "test", 10000)
        assertEquals(listOf(epOld), BattleUdpBridge.humanEndpointsForRoom(room))

        // 第二局开局：上一局的端点必须清掉，探测目标不能再是旧端点
        room.startGame()
        assertEquals(emptyList<InetSocketAddress>(), BattleUdpBridge.humanEndpointsForRoom(room))

        // 学到新端点后，探测目标刷新到新端点
        BattleUdpBridge.learnHumanEndpoint(epA, "test", 10000)
        BattleUdpBridge.learnHumanEndpoint(epB, "test", 10001)
        assertEquals(listOf(epA, epB), BattleUdpBridge.humanEndpointsForRoom(room))
    }

    @Test
    fun `cross probe pairs cover both directions with current endpoints`() {
        val battle = room.startGame()
        // 一端点未知时只发目标已知的那一对
        BattleUdpBridge.learnHumanEndpoint(epA, "test", 10000)
        assertEquals(
            listOf(Triple(1, 0, epA)),
            BattleUdpBridge.humanCrossProbePairs(battle),
        )
        BattleUdpBridge.learnHumanEndpoint(epB, "test", 10001)
        assertEquals(
            listOf(Triple(0, 1, epB), Triple(1, 0, epA)),
            BattleUdpBridge.humanCrossProbePairs(battle),
        )
        // 发出方槽的中继端口即 3840+槽
        assertEquals(3840, BattleUdpBridge.portForSlot(0))
        assertEquals(3841, BattleUdpBridge.portForSlot(1))
    }

    @Test
    fun `cross probes are sent even when a server bot is present`() {
        room.slots[2].assignServerBot(
            PlayerService.registerProfile(PlayerProfile(userId = 20000, username = "bot", charName = "bot"))
        )
        val battle = room.startGame()
        BattleUdpBridge.learnHumanEndpoint(epA, "test", 10000)
        BattleUdpBridge.learnHumanEndpoint(epB, "test", 10001)
        // 异地双人+Bot 实测 Bot 帧没激活异地端，交叉探测不能因有 Bot 跳过
        assertEquals(2, BattleUdpBridge.humanCrossProbePairs(battle).size)
    }

    @Test
    fun `cross probes are skipped for a single human`() {
        room.slots[1].assignClientAi()
        val battle = room.startGame()
        BattleUdpBridge.learnHumanEndpoint(epA, "test", 10000)
        assertTrue(BattleUdpBridge.humanCrossProbePairs(battle).isEmpty())
    }

    @Test
    fun `cross probes are sent to the peer endpoint with the sender slot inside`() {
        val battle = room.startGame()
        BattleUdpBridge.learnHumanEndpoint(epA, "test", 10000)
        BattleUdpBridge.learnHumanEndpoint(epB, "test", 10001)
        val bridge = EmbeddedChannel(BattleUdpBridge).also { extraChannels.add(it) }

        assertTrue(BattleUdpBridge.sendHumanCrossProbes(battle))

        val sent = generateSequence { bridge.readOutbound<DatagramPacket>() }.toList()
        assertEquals(2, sent.size)
        // 发给 A 的探测内层 slot=1（B 的槽），发给 B 的内层 slot=0（A 的槽）
        val byRecipient = sent.associate { packet ->
            val frames = BattleUdpCodec.decodeDatagram(ByteBufUtil.getBytes(packet.content()))
            packet.recipient() to frames
        }
        assertEquals(listOf(BattleUdpCodec.DecodedPeerFrame.Probe(1)), byRecipient[epA])
        assertEquals(listOf(BattleUdpCodec.DecodedPeerFrame.Probe(0)), byRecipient[epB])
        sent.forEach { it.release() }

        // 同一组合每局只发一次
        assertFalse(BattleUdpBridge.sendHumanCrossProbes(battle))
        assertNull(bridge.readOutbound<DatagramPacket>())
    }

    @Test
    fun `nat fallback is on until a human battle frame arrives`() {
        // 开局重置后从未收到真人局内帧：需要 3839 兜底补发 Bot 帧
        BattleUdpBridge.resetBattleLogFlags()
        assertTrue(BattleUdpBridge.needsNatFallback(nowMs = 100_000L))
        // 收到真人局内帧后关闭兜底，5 秒内不再补发
        BattleUdpBridge.noteHumanBattleFrame(nowMs = 100_000L)
        assertFalse(BattleUdpBridge.needsNatFallback(nowMs = 104_999L))
        // 局内帧断流超过 5 秒重新开启兜底
        assertTrue(BattleUdpBridge.needsNatFallback(nowMs = 105_001L))
    }

    @Test
    fun `battle datagram on handshake port is distinguished from login handshake`() {
        val probe = BattleUdpCodec.encodeProbeFrame(1)
        val move = BattleUdpCodec.encodeMoveFrame(0, 10000, 120, 159, 24, 1)
        assertTrue(BattleUdpBridge.isBattleDatagram(probe))
        assertTrue(BattleUdpBridge.isBattleDatagram(move))
        // 登录握手包（Len=31, opcode=0, userId 载荷）不能误判为局内帧
        val handshake = byteArrayOf(31, 0, 1, 0, 0, 0x27, 0x11) + ByteArray(25)
        assertFalse(BattleUdpBridge.isBattleDatagram(handshake))
        assertEquals(3839, BattleUdpBridge.handshakePort)
    }

    @Test
    fun `nat fallback is per user for remote two player`() {
        BattleUdpBridge.resetBattleLogFlags()
        // slot0 真人帧到达，只关自己的兜底；异地 slot1 仍需 3839 补发
        BattleUdpBridge.noteHumanBattleFrame(nowMs = 100_000L, userId = 10000)
        assertFalse(BattleUdpBridge.needsNatFallbackFor(10000, nowMs = 101_000L))
        assertTrue(BattleUdpBridge.needsNatFallbackFor(10002, nowMs = 101_000L))
        BattleUdpBridge.noteHumanBattleFrame(nowMs = 102_000L, userId = 10002)
        assertFalse(BattleUdpBridge.needsNatFallbackFor(10002, nowMs = 103_000L))
    }

    @Test
    fun `china udp channel must not overwrite handshake fallback channel`() {
        // HandlerRouterUDP 同时绑 3839/4849，4849 的 channelActive 后触发；
        // 兜底出口被覆盖成 4849 时异地客户端丢弃补发帧（2026-12-14 实测）。
        val group = io.netty.channel.MultiThreadIoEventLoopGroup(1, io.netty.channel.nio.NioIoHandler.newFactory())
        try {
            fun bind(port: Int) = io.netty.bootstrap.Bootstrap()
                .group(group)
                .channel(io.netty.channel.socket.nio.NioDatagramChannel::class.java)
                .handler(object : io.netty.channel.ChannelInboundHandlerAdapter() {})
                .bind(port).sync().channel()
            val handshake = bind(BattleUdpBridge.handshakePort)
            val china = bind(4849)
            try {
                assertTrue(BattleUdpBridge.registerHandshakeChannel(handshake))
                assertEquals(3839, BattleUdpBridge.handshakeChannelPort)
                assertFalse(BattleUdpBridge.registerHandshakeChannel(china))
                assertEquals(3839, BattleUdpBridge.handshakeChannelPort)
            } finally {
                handshake.close().sync()
                china.close().sync()
            }
        } finally {
            group.shutdownGracefully().sync()
        }
    }
}
