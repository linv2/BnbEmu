package bnbemu.netty

import bnbemu.handler.AltUserListPageReq
import bnbemu.handler.BanVoteReq
import bnbemu.handler.BonusStageAckReq
import bnbemu.handler.ChangeItemLockPasswordReq
import bnbemu.handler.ChangeRoomNameReq
import bnbemu.handler.CheckSsnReq
import bnbemu.handler.ConfirmIdReq
import bnbemu.handler.ContractAgreeReq
import bnbemu.handler.DisconnectExistingReq
import bnbemu.handler.EKeyCipherSubmitReq
import bnbemu.handler.EKeyCodeSubmitReq
import bnbemu.handler.ExchangeActionReq
import bnbemu.handler.FindIdCheckReq
import bnbemu.handler.FindItemLockPasswordReq
import bnbemu.handler.FindPasswordReq
import bnbemu.handler.GuildChatReq
import bnbemu.handler.InviteUserReq
import bnbemu.handler.ItemLockPasswordReq
import bnbemu.handler.ItemLockSetReq
import bnbemu.handler.MoveToChannelReq
import bnbemu.handler.NewUserRegisterFinalReq
import bnbemu.handler.NewUserRegisterReq
import bnbemu.handler.PunishUserReq
import bnbemu.handler.QuestAcceptReq
import bnbemu.handler.RabbitCatchEventReq
import bnbemu.handler.SelectUserReq
import bnbemu.handler.ShopPresentPassCheckReq
import bnbemu.handler.SpeakerReq
import bnbemu.handler.SystemInfoReportReq
import bnbemu.handler.TileLapReportReq
import bnbemu.handler.UnknownOp113Req
import bnbemu.handler.UnknownOp122Req
import bnbemu.handler.UnknownOp123Req
import bnbemu.handler.UnknownOp128Req
import bnbemu.handler.UnknownOp24Req
import bnbemu.handler.UnknownOp45Req
import bnbemu.handler.UnknownOp54Req
import bnbemu.handler.UnknownOp94Req
import bnbemu.handler.UnknownOp96Req
import bnbemu.handler.UnknownOp98Req
import bnbemu.handler.WhisperByNameReq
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
 * a1 低段 41 个未覆盖 opcode 补齐测试（REA 语义见 LowOp*Handlers.kt 注释）：
 * - 全部绑定进 handlerArray（103 -> 144）；
 * - 审计 Handler 对合法形状 payload（含变体）不抛异常、不回包；
 * - 畸形/截断 payload 也不抛异常（容错解码）。
 */
class LowOpHandlerCompletionTest {

    companion object {
        @BeforeAll
        @JvmStatic
        fun initOpcodes() {
            OpcodeManager.init()
        }

        private val TARGET_OPS = listOf(
            3, 12, 13, 14, 22, 23, 24, 32, 33, 34, 35, 36, 43, 45, 46, 47, 48, 49,
            50, 51, 52, 53, 54, 71, 72, 79, 91, 93, 94, 96, 98, 99, 100, 104,
            113, 120, 122, 123, 128, 129, 130
        )
    }

    private lateinit var ch: EmbeddedChannel
    private lateinit var cs: ClientSocket

    @BeforeEach
    fun setUp() {
        cs = ClientSocket()
        ch = EmbeddedChannel(cs)
    }

    @AfterEach
    fun tearDown() {
        if (ch.isOpen) ch.finishAndReleaseAll()
    }

    private fun encodeReq(block: SendPacketBase.() -> Unit): ByteBuf =
        Unpooled.buffer().also { SendPacketBase(it).block() }

    private fun assertNoReply() {
        assertTrue(ch.readOutbound<PKT>() == null, "审计 Handler 不应回包")
    }

    @Test
    fun `41 个目标 opcode 全部绑定且 Handler 总数增至 269`() {
        assertEquals(41, TARGET_OPS.size)
        for (op in TARGET_OPS) {
            assertNotNull(handlerArray[op], "op $op 未绑定 Handler")
        }
        assertEquals(269, handlerArray.count { it != null })
    }

    @Test
    fun `审计 Handler 对合法形状 payload 不抛异常且不回包`() {
        // 登录/注册段
        with(ConfirmIdReq) {
            encodeReq { EncodeStr("NewChar1"); Encode1(1) }.handle(cs)
            encodeReq { EncodeStr("NewChar1") }.handle(cs)
        }
        with(DisconnectExistingReq) {
            encodeReq { EncodeStr("CharA") }.handle(cs)
            encodeReq { }.handle(cs)
        }
        with(SystemInfoReportReq) {
            encodeReq {
                Encode1(1)
                EncodeStr("Win10"); EncodeStr("CPU"); EncodeStr("16384")
                EncodeStr("12.0"); EncodeStr("GPU")
                Encode4(12345); Encode4(67)
            }.handle(cs)
            encodeReq { Encode1(0) }.handle(cs)
        }
        with(MoveToChannelReq) { encodeReq { }.handle(cs) }
        with(EKeyCodeSubmitReq) {
            encodeReq {
                Encode1(2)
                EncodeStr("123456"); Encode1(1); Encode4(100)
                EncodeStr("000000"); Encode1(2); Encode4(200)
            }.handle(cs)
        }
        with(EKeyCipherSubmitReq) {
            encodeReq {
                Encode1(1); Encode1(0x5A)
                EncodeCipherStr("CharA"); EncodeCipherStr("accA")
                EncodeStr("123456"); Encode1(1)
            }.handle(cs)
        }
        with(FindIdCheckReq) {
            encodeReq { Encode1(0); EncodeStr("someid") }.handle(cs)
            encodeReq { Encode1(1); EncodeStr("someptid") }.handle(cs)
        }
        with(NewUserRegisterFinalReq) {
            encodeReq {
                EncodeStr("newid"); EncodeStr("secret"); EncodeStr("ptid")
                EncodeStr("s4"); EncodeStr("s5"); Encode1(1)
                EncodeStr("s6"); EncodeStr("s7")
            }.handle(cs)
        }
        with(NewUserRegisterReq) {
            encodeReq { EncodeStr("secret"); EncodeStr("ptid"); Encode1(0) }.handle(cs)
        }
        with(FindPasswordReq) {
            encodeReq { EncodeStr("a"); EncodeStr("b"); EncodeStr("c") }.handle(cs)
        }
        with(CheckSsnReq) {
            encodeReq { EncodeStr("realname"); EncodeStr("serial") }.handle(cs)
        }
        with(ContractAgreeReq) { encodeReq { }.handle(cs) }

        // 聊天/房间命令段
        with(WhisperByNameReq) {
            encodeReq { EncodeStr("Target"); EncodeStr("hello") }.handle(cs)
        }
        with(InviteUserReq) {
            encodeReq { Encode2(75); Encode4(1); EncodeStr("Target"); Encode1(1) }.handle(cs)
            encodeReq { Encode2(75); Encode4(1); EncodeStr("Target") }.handle(cs)
        }
        with(UnknownOp24Req) {
            encodeReq { Encode1(1); EncodeStr("Someone") }.handle(cs)
        }
        with(GuildChatReq) {
            encodeReq { Encode4(42); Encode1(1); EncodeStr("guild hi") }.handle(cs)
        }
        with(SpeakerReq) {
            encodeReq {
                Encode1(0); Encode1(3); Encode1(2)
                EncodeStr("line1"); EncodeStr("line2"); Encode1(1)
            }.handle(cs)
        }
        with(ChangeRoomNameReq) {
            encodeReq { EncodeStr("NewRoomName") }.handle(cs)
        }
        with(UnknownOp96Req) {
            encodeReq { EncodeStr("channel hi") }.handle(cs)
        }

        // 物品锁段
        with(ItemLockSetReq) {
            encodeReq { Encode1(1); Encode2(3); EncodeStr("lockpw"); EncodeStr("answer") }
                .handle(cs)
        }
        with(ItemLockPasswordReq) {
            encodeReq { Encode1(0); Encode1(2); EncodeStr("lockpw") }.handle(cs)
            encodeReq { Encode1(2); Encode1(2); EncodeStr("lockpw") }.handle(cs)
        }
        with(ChangeItemLockPasswordReq) {
            encodeReq { Encode1(0); EncodeStr("newpw") }.handle(cs)
        }
        with(FindItemLockPasswordReq) {
            encodeReq { Encode1(0); Encode2(3); EncodeStr("answer") }.handle(cs)
        }

        // 杂项段
        with(QuestAcceptReq) {
            encodeReq { Encode1(1); Encode4(5); Encode4(3) }.handle(cs)
        }
        with(UnknownOp45Req) {
            encodeReq { Encode1(1); Encode4(5); Encode4(3) }.handle(cs)
        }
        with(UnknownOp54Req) {
            encodeReq {
                Encode1(0); Encode1(2)
                buf.writeByte(1); buf.writeShortLE(100)
                buf.writeByte(3); buf.writeShortLE(200)
            }.handle(cs)
        }
        with(SelectUserReq) { encodeReq { Encode1(1) }.handle(cs) }
        with(AltUserListPageReq) { encodeReq { Encode2(20) }.handle(cs) }
        with(BanVoteReq) {
            encodeReq { Encode4(91002); Encode1(1) }.handle(cs)
        }
        with(UnknownOp94Req) {
            encodeReq { Encode1(2); Encode1(1); Encode1(0); Encode2(7) }.handle(cs)
        }
        with(UnknownOp98Req) {
            encodeReq {
                Encode1(1); Encode2(2)
                Encode4(1); Encode4(2); Encode4(3)
                Encode4(4); Encode4(5); Encode4(6)
            }.handle(cs)
        }
        with(ExchangeActionReq) { encodeReq { Encode1(3) }.handle(cs) }
        with(ShopPresentPassCheckReq) {
            encodeReq { EncodeStr("nexonpw") }.handle(cs)
        }
        with(PunishUserReq) {
            encodeReq {
                EncodeStr("BadUser"); Encode2(0x400); Encode1(7)
                EncodeStr("reason"); EncodeStr("")
            }.handle(cs)
        }
        with(UnknownOp113Req) {
            encodeReq {
                Encode2(10); Encode2(20); Encode2(3)
                Encode1(1); Encode1(2); Encode1(3); Encode1(4); Encode1(5); Encode1(6)
            }.handle(cs)
        }
        with(RabbitCatchEventReq) {
            // 子类型 3: E2(3) E2 E4 E2 E2；子类型 2: E2(2) E2
            encodeReq { Encode2(3); Encode2(1); Encode4(99); Encode2(4); Encode2(5) }.handle(cs)
            encodeReq { Encode2(2); Encode2(99) }.handle(cs)
        }
        with(UnknownOp122Req) {
            encodeReq { Encode1(1); Encode1(2); Encode1(3); Encode1(4) }.handle(cs)
        }
        with(UnknownOp123Req) {
            encodeReq { Encode1(0); EncodeStr("text") }.handle(cs)
        }
        with(UnknownOp128Req) { encodeReq { Encode1(1) }.handle(cs) }
        with(TileLapReportReq) {
            encodeReq { Encode1(0); Encode1(1); Encode1(2) }.handle(cs)
        }
        with(BonusStageAckReq) { encodeReq { Encode1(1) }.handle(cs) }

        assertNoReply()
    }

    @Test
    fun `审计 Handler 对截断与畸形 payload 不抛异常`() {
        val handlers = listOf(
            ConfirmIdReq, DisconnectExistingReq, SystemInfoReportReq, MoveToChannelReq,
            WhisperByNameReq, InviteUserReq, UnknownOp24Req, EKeyCodeSubmitReq,
            EKeyCipherSubmitReq, FindIdCheckReq, NewUserRegisterFinalReq,
            NewUserRegisterReq, QuestAcceptReq, UnknownOp45Req, FindPasswordReq,
            CheckSsnReq, GuildChatReq, ContractAgreeReq, ItemLockSetReq,
            ItemLockPasswordReq, ChangeItemLockPasswordReq, FindItemLockPasswordReq,
            UnknownOp54Req, SelectUserReq, SpeakerReq, AltUserListPageReq, BanVoteReq,
            ChangeRoomNameReq, UnknownOp94Req, UnknownOp96Req, UnknownOp98Req,
            ExchangeActionReq, ShopPresentPassCheckReq, PunishUserReq, UnknownOp113Req,
            RabbitCatchEventReq, UnknownOp122Req, UnknownOp123Req, UnknownOp128Req,
            TileLapReportReq, BonusStageAckReq
        )
        assertEquals(41, handlers.size)
        for (handler in handlers) {
            // 空包
            with(handler) { Unpooled.buffer().handle(cs) }
            // 声明串长远超剩余字节的畸形包
            with(handler) {
                encodeReq { Encode2(30000); Encode1(0x41) }.handle(cs)
            }
            // count 声称很大但无后续数据
            with(handler) {
                encodeReq { Encode1(255); Encode2(65535) }.handle(cs)
            }
        }
        assertNoReply()
    }
}
