package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.handler.CrashInfo
import bnbemu.handler.NewUser
import bnbemu.handler.NewUserConfirmId
import bnbemu.handler.SystemMsg
import bnbemu.handler.battle.CreateObjReq
import bnbemu.handler.battle.DestroyObjReq
import bnbemu.handler.battle.EatBulaReq
import bnbemu.handler.battle.ShobuariReq
import bnbemu.handler.battle.TakeHouseReq
import bnbemu.handler.lobby.AJoinSessionReq
import bnbemu.handler.room.RespondToBanPlayerReq
import bnbemu.handler.room.SetGameTypeModReq
import bnbemu.handler.room.SetGameTypeNormalReq
import bnbemu.handler.user.GuildInfoReq
import bnbemu.handler.user.MyInfoReq
import bnbemu.handler.user.UserInfoDetailReq
import bnbemu.repository.InMemoryPlayerRepository
import bnbemu.server.Room
import bnbemu.service.PlayerService
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 16 个“有名无 Handler”opcode 补齐测试（REA 语义见各 Handler 注释）：
 * - 全部绑定进 handlerArray（87 -> 103）；
 * - op 68 查用户位置回 S→C op 74（查到/查无两路）；
 * - op 82 创建广场会话回 S→C op 82 失败码 3；
 * - 其余审计 Handler 对合法形状 payload 不抛异常、不回包。
 */
class NamedHandlerCompletionTest {

    companion object {
        @BeforeAll
        @JvmStatic
        fun initOpcodes() {
            OpcodeManager.init()
        }

        private val TARGET_OPS = listOf(4, 5, 8, 30, 65, 68, 70, 82, 102, 103, 105, 158, 159, 160, 161, 162)
    }

    private lateinit var ch: EmbeddedChannel
    private lateinit var cs: ClientSocket

    @BeforeEach
    fun setUp() {
        PlayerService.repository = InMemoryPlayerRepository()
        Room.leave()
        cs = ClientSocket()
        ch = EmbeddedChannel(cs)
        val me = PlayerService.registerProfile(
            PlayerProfile(userId = 91001, username = "me", charName = "MeChar", bomber = 0, level = 5)
        )
        cs.playerId = me.userId
    }

    @AfterEach
    fun tearDown() {
        Room.leave()
        PlayerService.repository = InMemoryPlayerRepository()
        if (ch.isOpen) ch.finishAndReleaseAll()
    }

    private fun encodeReq(block: SendPacketBase.() -> Unit): ByteBuf =
        Unpooled.buffer().also { SendPacketBase(it).block() }

    private fun drainPackets(): List<Pair<Int, ByteBuf>> {
        val out = mutableListOf<Pair<Int, ByteBuf>>()
        while (true) {
            val pkt = ch.readOutbound<PKT>() ?: break
            val op = OpcodeManager.getSendOp(pkt::class.java)
            val buf = Unpooled.buffer()
            pkt.encode(SendPacketBase(buf))
            out += op to buf
        }
        return out
    }

    @Test
    fun `16 个目标 opcode 全部绑定且 Handler 总数增至 269`() {
        for (op in TARGET_OPS) {
            assertNotNull(handlerArray[op], "op $op 未绑定 Handler")
        }
        // 103（本批 16 个补齐后）+ 41（a1 低段补齐，见 LowOpHandlerCompletionTest）
        assertEquals(269, handlerArray.count { it != null })
    }

    @Test
    fun `op68 查到在线玩家回 op74 found 字段齐全`() {
        PlayerService.registerProfile(
            PlayerProfile(userId = 91002, username = "target", charName = "TargetChar", bomber = 0, level = 5)
        )
        // 目标不在线（无连接）：found=1、presence=0、roomIndex=0xFFFF
        val req = encodeReq { EncodeCipherStr("TargetChar") }
        with(UserInfoDetailReq) { req.handle(cs) }

        val packets = drainPackets()
        assertEquals(1, packets.size)
        val (op, buf) = packets.single()
        assertEquals(74, op)
        assertEquals(1, buf.Decode1) // found
        assertEquals("TargetChar", buf.DecodeStr) // name 普通串
        assertEquals(0, buf.Decode1) // presence 未登录
        assertEquals(91002, buf.Decode4) // userId
        assertTrue(buf.DecodeCipherStr.isNotEmpty()) // 频道名 token 串
        assertEquals(0xFFFF, buf.Decode2) // roomIndex 等待室
        assertEquals("", buf.DecodeCipherStr) // 房名
        assertEquals(0, buf.Decode1) // 尾 E1
        assertEquals(0, buf.readableBytes())
    }

    @Test
    fun `op68 查无此人回 op74 found=0 且包结束`() {
        val req = encodeReq { EncodeCipherStr("NoSuchChar") }
        with(UserInfoDetailReq) { req.handle(cs) }

        val packets = drainPackets()
        assertEquals(1, packets.size)
        val (op, buf) = packets.single()
        assertEquals(74, op)
        assertEquals(0, buf.Decode1)
        assertEquals(0, buf.readableBytes())
    }

    @Test
    fun `op82 创建广场会话回 op82 失败码 3`() {
        val req = encodeReq {
            EncodeCipherStr("SquareRoom")
            EncodeCipherStr("pw")
            Encode1(1)
            Encode1(2)
        }
        with(AJoinSessionReq) { req.handle(cs) }

        val packets = drainPackets()
        assertEquals(1, packets.size)
        val (op, buf) = packets.single()
        assertEquals(82, op)
        assertEquals(3, buf.Decode1) // CantCreateRoom
        assertEquals(0, buf.readableBytes())
    }

    @Test
    fun `审计 Handler 对合法形状 payload 不抛异常且不回包`() {
        // op4 形状 A / 形状 B
        with(NewUserConfirmId) {
            encodeReq {
                EncodeCipherStr("NewChar1"); Encode1(0)
                EncodeCipherStr(""); Encode1(0)
            }.handle(cs)
            encodeReq {
                EncodeCipherStr("newid"); EncodeCipherStr("secret")
                EncodeCipherStr("a@b.c"); EncodeCipherStr("name")
                EncodeCipherStr(""); Encode1(1)
            }.handle(cs)
        }
        // op5 模式 2 双人
        with(NewUser) {
            encodeReq {
                Encode1(2)
                EncodeCipherStr("CharA"); EncodeCipherStr("accA"); Encode1(0)
                EncodeCipherStr("CharB"); EncodeCipherStr("accB"); Encode1(4)
            }.handle(cs)
        }
        // op8 崩溃日志（内容不落日志）
        with(CrashInfo) {
            encodeReq { EncodeCipherStr("crash dump text") }.handle(cs)
        }
        // op30 NexonClub ID/密码
        with(SystemMsg) {
            encodeReq { EncodeCipherStr("clubid"); EncodeCipherStr("clubpw") }.handle(cs)
        }
        // op65 修改个人资料 E1 Str Str E1 Str E1 Str Str E1
        with(MyInfoReq) {
            encodeReq {
                Encode1(1)
                EncodeCipherStr("s1"); EncodeCipherStr("s2")
                Encode1(0)
                EncodeCipherStr("s3")
                Encode1(2)
                EncodeCipherStr("s4"); EncodeCipherStr("s5")
                Encode1(3)
            }.handle(cs)
        }
        // op70 向对方发起请求
        with(GuildInfoReq) {
            encodeReq { Encode1(0); EncodeCipherStr("TargetChar") }.handle(cs)
        }
        // op102 / 103 / 105
        with(SetGameTypeNormalReq) {
            encodeReq { Encode1(1); Encode1(0) }.handle(cs)
        }
        with(SetGameTypeModReq) {
            encodeReq { Encode2(7); Encode4(12345); Encode1(2) }.handle(cs)
        }
        with(RespondToBanPlayerReq) {
            encodeReq { }.handle(cs)
        }
        // op158 空包 / 159 坐标应答 / 160 cmd5 cmd7 cmd11 / 161 动作 / 162 上报
        with(CreateObjReq) {
            encodeReq { }.handle(cs)
        }
        with(DestroyObjReq) {
            encodeReq { Encode1(1); Encode1(42); Encode2(320); Encode2(240) }.handle(cs)
        }
        with(EatBulaReq) {
            encodeReq {
                Encode2(5); Encode1(0); Encode2(99); Encode2(100); Encode2(200)
            }.handle(cs)
            encodeReq {
                Encode2(7); Encode1(1); Encode2(99); Encode1(1)
            }.handle(cs)
            encodeReq {
                Encode2(11); Encode1(0); Encode1(1); Encode2(10); Encode2(20); Encode1(0); Encode1(0)
            }.handle(cs)
        }
        with(TakeHouseReq) {
            encodeReq { Encode2(99); Encode2(11); Encode2(1); Encode2(2); Encode2(30); Encode2(40) }
                .handle(cs)
        }
        with(ShobuariReq) {
            encodeReq { Encode1(0); Encode2(3); Encode2(4) }.handle(cs)
        }

        assertTrue(drainPackets().isEmpty(), "审计 Handler 不应回包")
    }
}
