package bnbemu.netty

import bnbemu.handler.UnknownOp135Req
import bnbemu.handler.UnknownOp138Req
import bnbemu.handler.BombExplosionReportReq
import bnbemu.handler.BattleSceneReadyReq
import bnbemu.handler.UnknownOp143Req
import bnbemu.handler.PlayerSlotRemoveReportReq
import bnbemu.handler.BattlePlayerHitReportReq
import bnbemu.handler.UnknownOp146Req
import bnbemu.handler.UnknownOp163Req
import bnbemu.handler.UnknownOp164Req
import bnbemu.handler.BattleEventReportReq
import bnbemu.handler.SyncStateSnapshotReportReq
import bnbemu.handler.WelcomeTutorialTriggerReq
import bnbemu.handler.UnknownOp170Req
import bnbemu.handler.TileCoordListReportReq
import bnbemu.handler.EmptySectorTilePickReq
import bnbemu.handler.TileCoordReportReq
import bnbemu.handler.UnknownOp175Req
import bnbemu.handler.UnknownOp176Req
import bnbemu.handler.ToggleStateReq
import bnbemu.handler.UnknownOp268Req
import bnbemu.handler.DeleteItemReq
import bnbemu.handler.UnknownOp270Req
import bnbemu.handler.UnknownOp271Req
import bnbemu.handler.UnknownOp275Req
import bnbemu.handler.PresentItemReq
import bnbemu.handler.CouponRedeemReq
import bnbemu.handler.ExtendItemPeriodReq
import bnbemu.handler.NexonIdBindReq
import bnbemu.handler.StopRollingAniReq
import bnbemu.handler.UnknownOp285Req
import bnbemu.handler.FxItemListSyncReq
import bnbemu.handler.CoupleInfoReq
import bnbemu.handler.ModifyInfoExtraReq
import bnbemu.handler.CoupleInfoReq2
import bnbemu.handler.UnknownOp295Req
import bnbemu.handler.SendSmsReq
import bnbemu.handler.DeleteSmsReq
import bnbemu.handler.DeleteAllSmsReq
import bnbemu.handler.UnknownOp300Req
import bnbemu.handler.CoupleProposeReq
import bnbemu.handler.CoupleInviteReplyReq
import bnbemu.handler.LeaveCoupleReq
import bnbemu.handler.GachaponRollReq
import bnbemu.handler.BasketDlgCloseReq
import bnbemu.handler.BuyGuildItemReq
import bnbemu.handler.ShopApplyHashItemReq
import bnbemu.handler.BasketBreakEggReq
import bnbemu.handler.BasketInfoReq
import bnbemu.handler.BasketListReq
import bnbemu.handler.BasketEggFullReq
import bnbemu.handler.UnknownOp319Req
import bnbemu.handler.UnknownOp320Req
import bnbemu.handler.UnknownOp321Req
import bnbemu.handler.UnknownOp322Req
import bnbemu.handler.TournamentShopReq
import bnbemu.handler.UnknownOp324Req
import bnbemu.handler.UserMarketItemListReq
import bnbemu.handler.UserMarketRegisterItemReq
import bnbemu.handler.UserMarketStopSellingReq
import bnbemu.handler.UserMarketItemListByNameReq
import bnbemu.handler.UserMarketBuyReq
import bnbemu.handler.UserMarketBuyConfirmReq
import bnbemu.handler.GuildInfoByTypeReq
import bnbemu.handler.GuildMemberListReq
import bnbemu.handler.GuildBoardListReq
import bnbemu.handler.GuildBoardNoticeReq
import bnbemu.handler.GuildMemberManageReq
import bnbemu.handler.GuildJoinReq
import bnbemu.handler.GuildQuitReq
import bnbemu.handler.GuildCreateReq
import bnbemu.handler.GuildMemberSearchReq
import bnbemu.handler.GuildSearchReq
import bnbemu.handler.GuildMemberListPageReq
import bnbemu.handler.GuildControlMemberListReq
import bnbemu.handler.GuildJoinApplicantListReq
import bnbemu.handler.GuildInfoDetailReq
import bnbemu.handler.GuildNameCheckReq
import bnbemu.handler.GuildMemberInfoReq
import bnbemu.handler.GuildInfoChangeReq
import bnbemu.handler.GuildJoinWaitStatusReq
import bnbemu.handler.GuildInviteReq
import bnbemu.handler.GuildJoinWaitCancelReq
import bnbemu.handler.GuildJoinApplicantCountReq
import bnbemu.handler.GuildInviteReplyReq
import bnbemu.handler.UnknownOp355Req
import bnbemu.handler.UnknownOp356Req
import bnbemu.handler.UnknownOp360Req
import bnbemu.handler.StringCommandReq
import bnbemu.handler.UnknownOp362Req
import bnbemu.handler.SquareEnterReq
import bnbemu.handler.SquareEnterReadyReq
import bnbemu.handler.SquareLeaveReq
import bnbemu.handler.SquareObjectSyncReq
import bnbemu.handler.SquareObjectStateReq
import bnbemu.handler.SquareChatReq
import bnbemu.handler.SquareObjectRemoveReq
import bnbemu.handler.SquarePlayerMoveReq
import bnbemu.handler.SquarePositionReq
import bnbemu.handler.SquareDominoIgniteReq
import bnbemu.handler.SquareDominoPlaceReq
import bnbemu.handler.UseItemType39Req
import bnbemu.handler.UnknownOp376Req
import bnbemu.handler.SquareRequestReq
import bnbemu.handler.SquarePlayWithYouReplyReq
import bnbemu.handler.UnknownOp380Req
import bnbemu.handler.UseItemType39AltReq
import bnbemu.handler.UnknownOp382Req
import bnbemu.handler.DualLoginPinReq
import bnbemu.handler.DualLoginPin2Req
import bnbemu.handler.DualLoginSubmitReq
import bnbemu.handler.SquareEnterSubmitReq
import bnbemu.handler.SquareLeaveReportReq
import bnbemu.handler.SquareDialogRequestReq
import bnbemu.handler.SquareDialogCancelReq
import bnbemu.handler.SquareTeamReportReq
import bnbemu.handler.UnknownOp391Req
import bnbemu.handler.UnknownOp392Req
import bnbemu.handler.GuildInfoRefreshReq
import bnbemu.handler.UnknownOp394Req
import bnbemu.handler.UnknownOp395Req
import bnbemu.handler.UnknownOp397Req
import bnbemu.handler.UnknownOp398Req
import bnbemu.handler.UseLevelUpTreasureReq
import bnbemu.handler.TradeSubmitReq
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
 * a 类 >130 未覆盖 125 个 opcode 补齐测试（REA 语义见 HighOp*Handlers.kt 注释）：
 * - 全部绑定进 handlerArray（144 -> 269）；
 * - 审计 Handler 对通用形状/空包/畸形 payload 不抛异常、不回包。
 */
class HighOpHandlerCompletionTest {

    companion object {
        @BeforeAll
        @JvmStatic
        fun initOpcodes() {
            OpcodeManager.init()
        }

        private val TARGET_OPS = listOf(135, 138, 139, 140, 143, 144, 145, 146, 163, 164, 165, 166, 167, 170, 171, 173, 174, 175, 176, 266, 268, 269, 270, 271, 275, 279, 280, 282, 283, 284, 285, 287, 289, 291, 292, 295, 296, 298, 299, 300, 303, 304, 305, 306, 307, 308, 309, 311, 312, 313, 314, 319, 320, 321, 322, 323, 324, 325, 326, 327, 328, 329, 330, 332, 333, 334, 335, 336, 337, 338, 339, 340, 341, 342, 343, 344, 345, 346, 347, 349, 350, 351, 352, 353, 354, 355, 356, 360, 361, 362, 364, 365, 366, 367, 368, 369, 370, 371, 372, 373, 374, 375, 376, 377, 378, 380, 381, 382, 383, 384, 385, 386, 387, 388, 389, 390, 391, 392, 393, 394, 395, 397, 398, 399, 400)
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
    fun `125 个目标 opcode 全部绑定且 Handler 总数增至 269`() {
        assertEquals(125, TARGET_OPS.size)
        for (op in TARGET_OPS) {
            assertNotNull(handlerArray[op], "op $op 未绑定 Handler")
        }
        assertEquals(269, handlerArray.count { it != null })
    }

    @Test
    fun `审计 Handler 对通用形状与畸形 payload 不抛异常且不回包`() {
        val handlers = listOf(
            UnknownOp135Req,
            UnknownOp138Req,
            BombExplosionReportReq,
            BattleSceneReadyReq,
            UnknownOp143Req,
            PlayerSlotRemoveReportReq,
            BattlePlayerHitReportReq,
            UnknownOp146Req,
            UnknownOp163Req,
            UnknownOp164Req,
            BattleEventReportReq,
            SyncStateSnapshotReportReq,
            WelcomeTutorialTriggerReq,
            UnknownOp170Req,
            TileCoordListReportReq,
            EmptySectorTilePickReq,
            TileCoordReportReq,
            UnknownOp175Req,
            UnknownOp176Req,
            ToggleStateReq,
            UnknownOp268Req,
            DeleteItemReq,
            UnknownOp270Req,
            UnknownOp271Req,
            UnknownOp275Req,
            PresentItemReq,
            CouponRedeemReq,
            ExtendItemPeriodReq,
            NexonIdBindReq,
            StopRollingAniReq,
            UnknownOp285Req,
            FxItemListSyncReq,
            CoupleInfoReq,
            ModifyInfoExtraReq,
            CoupleInfoReq2,
            UnknownOp295Req,
            SendSmsReq,
            DeleteSmsReq,
            DeleteAllSmsReq,
            UnknownOp300Req,
            CoupleProposeReq,
            CoupleInviteReplyReq,
            LeaveCoupleReq,
            GachaponRollReq,
            BasketDlgCloseReq,
            BuyGuildItemReq,
            ShopApplyHashItemReq,
            BasketBreakEggReq,
            BasketInfoReq,
            BasketListReq,
            BasketEggFullReq,
            UnknownOp319Req,
            UnknownOp320Req,
            UnknownOp321Req,
            UnknownOp322Req,
            TournamentShopReq,
            UnknownOp324Req,
            UserMarketItemListReq,
            UserMarketRegisterItemReq,
            UserMarketStopSellingReq,
            UserMarketItemListByNameReq,
            UserMarketBuyReq,
            UserMarketBuyConfirmReq,
            GuildInfoByTypeReq,
            GuildMemberListReq,
            GuildBoardListReq,
            GuildBoardNoticeReq,
            GuildMemberManageReq,
            GuildJoinReq,
            GuildQuitReq,
            GuildCreateReq,
            GuildMemberSearchReq,
            GuildSearchReq,
            GuildMemberListPageReq,
            GuildControlMemberListReq,
            GuildJoinApplicantListReq,
            GuildInfoDetailReq,
            GuildNameCheckReq,
            GuildMemberInfoReq,
            GuildInfoChangeReq,
            GuildJoinWaitStatusReq,
            GuildInviteReq,
            GuildJoinWaitCancelReq,
            GuildJoinApplicantCountReq,
            GuildInviteReplyReq,
            UnknownOp355Req,
            UnknownOp356Req,
            UnknownOp360Req,
            StringCommandReq,
            UnknownOp362Req,
            SquareEnterReq,
            SquareEnterReadyReq,
            SquareLeaveReq,
            SquareObjectSyncReq,
            SquareObjectStateReq,
            SquareChatReq,
            SquareObjectRemoveReq,
            SquarePlayerMoveReq,
            SquarePositionReq,
            SquareDominoIgniteReq,
            SquareDominoPlaceReq,
            UseItemType39Req,
            UnknownOp376Req,
            SquareRequestReq,
            SquarePlayWithYouReplyReq,
            UnknownOp380Req,
            UseItemType39AltReq,
            UnknownOp382Req,
            DualLoginPinReq,
            DualLoginPin2Req,
            DualLoginSubmitReq,
            SquareEnterSubmitReq,
            SquareLeaveReportReq,
            SquareDialogRequestReq,
            SquareDialogCancelReq,
            SquareTeamReportReq,
            UnknownOp391Req,
            UnknownOp392Req,
            GuildInfoRefreshReq,
            UnknownOp394Req,
            UnknownOp395Req,
            UnknownOp397Req,
            UnknownOp398Req,
            UseLevelUpTreasureReq,
            TradeSubmitReq
        )
        assertEquals(125, handlers.size)
        for (handler in handlers) {
            // 空包
            with(handler) { Unpooled.buffer().handle(cs) }
            // 通用形状：数值与字符串混排，覆盖各前缀解码路径
            with(handler) {
                encodeReq {
                    Encode1(1); Encode2(2); Encode4(3); EncodeStr("text")
                    Encode1(4); Encode2(5); Encode4(6); EncodeStr("more")
                    Encode4(7); Encode4(8); Encode1(9)
                }.handle(cs)
            }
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
