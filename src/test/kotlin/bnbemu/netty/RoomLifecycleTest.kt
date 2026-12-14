package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.handler.StageInitReq
import bnbemu.handler.StageStateSyncReq
import bnbemu.handler.ChatMsgReq
import bnbemu.handler.lobby.CreateSessionReq
import bnbemu.handler.lobby.RoomDetailInfoReq
import bnbemu.handler.room.SelectBomberReq
import bnbemu.handler.room.ShopToRoomReq
import bnbemu.handler.shop.EnterShopReq
import bnbemu.handler.user.ChangeEquipReq
import bnbemu.handler.user.UserInfoReq
import bnbemu.packet.ClientStage
import bnbemu.server.FLAG_CHIEF
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.server.bomber
import bnbemu.server.state
import bnbemu.service.PlayerService
import bnbemu.service.player
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Room 实例生命周期回归测试：
 *   - 进房（CreateSessionReq / Room.enter）自动创建新实例并销毁旧实例
 *   - 退回大厅（StageInitReq op 78）：房主离开且不在对局中则解散；对局中离开等结算后解散
 *   - 客户端断线（ClientSocket.channelInactive）：对局中房主断线同样等结算后解散，无关短连接断开不误伤
 *   - 房间内进出商城（EnterShopReq -> StageStateSyncReq -> ShopToRoomReq）保留房间实例与状态
 *   - 大厅期 Room.current == null 时相关处理器安全兜底
 */
class RoomLifecycleTest {

    @BeforeEach
    fun setUp() {
        Room.leave()
    }

    @AfterEach
    fun tearDown() {
        Room.leave()
    }

    private fun newClient(userId: Int = 9701, charName: String = "room_tester", bomber: Int = 0): Pair<EmbeddedChannel, ClientSocket> {
        val cs = ClientSocket()
        val ch = EmbeddedChannel(cs)
        val user = PlayerService.registerProfile(PlayerProfile(userId = userId, username = "u$userId", charName = charName, bomber = bomber))
        cs.playerId = user.userId
        return ch to cs
    }

    private fun createSessionPayload(name: String = "TestRoom", bomber: Int = 0): ByteArray {
        val buf = Unpooled.buffer()
        val pkt = SendPacketBase(buf)
        pkt.EncodeCipherStr(name)
        pkt.EncodeCipherStr("")
        pkt.Encode1(0) // practice
        pkt.Encode1(1) // 1 local player
        pkt.Encode1(bomber)
        pkt.Encode1(15) // practice type
        pkt.Encode4(66) // ruleId
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    @Test
    fun `CreateSessionReq creates Room and replaces previous Room and BattleSession`() {
        val (ch, cs) = newClient(9701)
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("FirstRoom")).handle(cs) }
            val firstRoom = Room.current
            assertNotNull(firstRoom, "进房后 Room.current 必须被创建")
            firstRoom!!
            assertEquals("FirstRoom", firstRoom.name)
            assertSame(cs, firstRoom.slots[0].humanClient)

            val firstBattle = firstRoom.startGame()
            assertFalse(firstBattle.isDestroyed)

            // 再次建房：自动销毁旧房间及其活跃 BattleSession，切换为全新 Room 实例
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("SecondRoom")).handle(cs) }
            val secondRoom = Room.current
            assertNotNull(secondRoom)
            assertNotSame(firstRoom, secondRoom)
            assertTrue(firstBattle.isDestroyed, "切新房间时旧房间的 BattleSession 必须被销毁")
            assertNull(firstRoom.battle)
            assertNull(firstRoom.slots[0].humanClient, "旧房间槽位客户端引用必须被清空")
            assertEquals("SecondRoom", secondRoom!!.name)
        } finally {
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `StageInitReq destroys room immediately when last human leaves during battle`() {
        val (ch, cs) = newClient(9702)
        val (otherCh, otherCs) = newClient(9703, "other")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("LobbyBackRoom")).handle(cs) }
            val room = Room.current!!
            val battle = room.startGame()

            // 无关客户端在大厅发 op 78 不得误伤正在房间的玩家
            with(StageInitReq) { Unpooled.buffer().handle(otherCs) }
            assertSame(room, Room.current, "其他连接发 op 78 不得销毁当前房间")
            assertFalse(battle.isDestroyed)

            // 唯一真人在对局中退回大厅：只剩客户端 AI，直接销毁房间与对局，
            // 不等永远不会来的结算（空房挂大厅列表，2026-12-13）。
            with(StageInitReq) { Unpooled.buffer().handle(cs) }
            assertNull(Room.byId(room.sessionId), "无真实玩家时房间必须直接销毁")
            assertNull(Room.current, "无真实玩家时 Room.current 必须置空")
            assertTrue(battle.isDestroyed, "无真实玩家时 BattleSession 必须被销毁")
            assertNull(room.slots[0].humanClient)
            assertEquals(ClientStage.Lobby.value, cs.stage)
            assertNull(
                LobbyRooms.entries().firstOrNull { it.roomId == room.sessionId },
                "房间不得留在列表里成为只剩 AI 的空房"
            )
        } finally {
            otherCh.finishAndReleaseAll()
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `StageInitReq keeps Room when a non-owner member returns to lobby`() {
        val (ch, cs) = newClient(9712, "owner")
        val (guestCh, guestCs) = newClient(9713, "guest")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("MemberLeaveRoom")).handle(cs) }
            val room = Room.current!!
            val guestProfile = requireNotNull(guestCs.player)
            room.post { room.joinHuman(guestProfile, guestCs, 1, listOf(0)) }
            assertSame(guestCs, room.slots[1].humanClient)

            with(StageInitReq) { Unpooled.buffer().handle(guestCs) }
            assertSame(room, Room.current, "非房主退回大厅后房间必须保留")
            assertSame(cs, room.slots[0].humanClient, "房主必须仍在房内")
            assertNull(room.slots[1].humanClient)
            assertNotNull(
                LobbyRooms.entries().firstOrNull { it.roomId == room.sessionId },
                "非房主退回大厅后房间仍应在大厅列表里"
            )
        } finally {
            guestCh.finishAndReleaseAll()
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `StageInitReq dissolves Room when the last member returns to lobby after chief handover`() {
        val (ch, cs) = newClient(9714, "owner")
        val (guestCh, guestCs) = newClient(9715, "guest")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("LastLeaveRoom")).handle(cs) }
            val room = Room.current!!
            val guestProfile = requireNotNull(guestCs.player)
            room.post { room.joinHuman(guestProfile, guestCs, 1, listOf(0)) }
            ch.runPendingTasks(); guestCh.runPendingTasks()
            assertSame(guestCs, room.slots[1].humanClient)

            // 房主先退回大厅：房主位转交给客人，房间保留
            with(StageInitReq) { Unpooled.buffer().handle(cs) }
            ch.runPendingTasks(); guestCh.runPendingTasks()
            assertSame(room, Room.current, "房主离开但仍有真人时房间必须保留")
            assertNull(room.slots[0].humanClient)
            assertSame(guestCs, room.slots[1].humanClient)
            assertTrue((room.slots[1].state.toInt() and FLAG_CHIEF) != 0, "房主位应转交给留下的客人")

            // 最后一人（已是房主位、但不是 ownerUserId）退回大厅：0 连接空房必须解散
            // 回归：旧逻辑只在“房主离开”时解散，房主位转交后 ownerUserId 不变，最后一人
            // 离开会走 leaveMember 保留分支，空房永久留在大厅列表里（room=77 现场）。
            with(StageInitReq) { Unpooled.buffer().handle(guestCs) }
            ch.runPendingTasks(); guestCh.runPendingTasks()
            assertNull(Room.byId(room.sessionId), "最后一人离开后房间必须解散")
            assertNull(Room.current, "最后一人离开后 Room.current 必须置空")
            assertNull(
                LobbyRooms.entries().firstOrNull { it.roomId == room.sessionId },
                "最后一人离开后房间不得留在大厅列表里"
            )
        } finally {
            guestCh.finishAndReleaseAll()
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `channelInactive dissolves Room when the last member disconnects after chief handover`() {
        val (ch, cs) = newClient(9716, "owner")
        val (guestCh, guestCs) = newClient(9717, "guest")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("LastDisconnectRoom")).handle(cs) }
            val room = Room.current!!
            val guestProfile = requireNotNull(guestCs.player)
            room.post { room.joinHuman(guestProfile, guestCs, 1, listOf(0)) }
            ch.runPendingTasks(); guestCh.runPendingTasks()
            assertSame(guestCs, room.slots[1].humanClient)

            // 房主先断线：房间保留，房主位转交
            ch.finishAndReleaseAll()
            ch.runPendingTasks(); guestCh.runPendingTasks()
            assertSame(room, Room.current, "房主断线但仍有真人时房间必须保留")
            assertNull(room.slots[0].humanClient)
            assertSame(guestCs, room.slots[1].humanClient)

            // 最后一人断线：0 连接空房必须解散（所有人退出客户端后重登不应再看到旧房间）
            guestCh.finishAndReleaseAll()
            ch.runPendingTasks(); guestCh.runPendingTasks()
            assertNull(Room.byId(room.sessionId), "最后一人断线后房间必须解散")
            assertNull(Room.current, "最后一人断线后 Room.current 必须置空")
            assertNull(
                LobbyRooms.entries().firstOrNull { it.roomId == room.sessionId },
                "最后一人断线后房间不得留在大厅列表里"
            )
        } finally {
            if (guestCh.isOpen) guestCh.finishAndReleaseAll()
            if (ch.isOpen) ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `channelInactive destroys Room only when member socket disconnects`() {
        val (ch, cs) = newClient(9704)
        val (loginCh, _) = newClient(9704, "login_conn")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("DisconnectRoom")).handle(cs) }
            val room = Room.current!!
            val battle = room.startGame()

            // 同账号的另一条短连线（如登录连线）断开不得误伤活跃房间
            loginCh.finishAndReleaseAll()
            assertSame(room, Room.current, "非房间成员连接断开不得销毁 Room")
            assertFalse(battle.isDestroyed)

            // 唯一真人连线断开：只剩客户端 AI，直接销毁房间与战斗
            ch.finishAndReleaseAll()
            assertNull(Room.byId(room.sessionId), "无真实玩家时房间必须直接销毁")
            assertNull(Room.current, "无真实玩家时 Room.current 必须置空")
            assertTrue(battle.isDestroyed, "无真实玩家时 BattleSession 必须被销毁")
            assertNull(room.slots[0].humanClient)
        } finally {
            if (loginCh.isOpen) loginCh.finishAndReleaseAll()
            if (ch.isOpen) ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `entering and exiting shop from room preserves Room instance and settings`() {
        val (ch, cs) = newClient(9705)
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("ShopRoom")).handle(cs) }
            val room = Room.current!!
            room.slots[2].assignClientAi(4)
            room.mapId = 176
            ch.outboundMessages().clear()

            // 房间内点击商城
            with(EnterShopReq) { Unpooled.wrappedBuffer(byteArrayOf(0x5A)).handle(cs) }
            assertSame(room, Room.current, "进商城不得销毁房间")
            assertEquals(ClientStage.Shop.value, cs.stage)
            assertEquals(ClientStage.Room.value, cs.shopReturnStage)

            // 从商城点返回 -> ChangeStage(12) -> ShopToRoomReq (op 80)
            with(StageStateSyncReq) { Unpooled.wrappedBuffer(byteArrayOf(0x5A)).handle(cs) }
            val shopReturnBuf = Unpooled.buffer().apply {
                SendPacketBase(this).apply {
                    Encode2(room.sessionId)
                    Encode4(room.sessionId)
                }
            }
            with(ShopToRoomReq) { shopReturnBuf.handle(cs) }

            assertSame(room, Room.current, "退出商城回房必须复用原 Room 实例")
            assertEquals(4, room.slots[2].clientAiOccupant?.level, "房间槽位设置必须保留")
            assertEquals(176, room.mapId, "房间选图必须保留")
            assertEquals(ClientStage.Room.value, cs.stage)
        } finally {
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `lobby handlers work safely when Room current is null`() {
        assertNull(Room.current)
        val (ch, cs) = newClient(9706, "lobby_player")
        try {
            // 1. RoomDetailInfoReq (op 67): E2(roomId) + E4(serial)
            val detailBuf = Unpooled.buffer().apply {
                SendPacketBase(this).apply {
                    Encode2(61)
                    Encode4(119)
                }
            }
            with(RoomDetailInfoReq) { detailBuf.handle(cs) }
            assertEquals(0, detailBuf.readableBytes())
            val detailReply = ch.readOutbound<PKT>()
            assertNotNull(detailReply, "大厅期查看房间详情仍需回包")
            assertEquals(85, OpcodeManager.getSendOp(detailReply!!::class.java))

            // 2. UserInfoReq (op 73): E1(1) + E1(3)
            val userInfoBuf = Unpooled.wrappedBuffer(byteArrayOf((1 xor 0x5A).toByte(), (3 xor 0x5A).toByte()))
            with(UserInfoReq) { userInfoBuf.handle(cs) }
            assertEquals(0, userInfoBuf.readableBytes())
            assertEquals(3, cs.playerId?.let { PlayerService.findByUserId(it)?.bomber })

            // 3. ChangeEquipReq (op 273): action=5 count=0
            val equipBuf = Unpooled.buffer().apply {
                SendPacketBase(this).apply {
                    Encode1(5)
                    Encode1(0)
                    Encode2(0)
                }
            }
            with(ChangeEquipReq) { equipBuf.handle(cs) }
            assertEquals(0, equipBuf.readableBytes())

            // 4. ChatMsgReq (op 18): "!notice hi" (E1(0) + E1(1) + EncodeCipherStr("!notice hi"))
            val chatBuf = Unpooled.buffer().apply {
                SendPacketBase(this).apply {
                    Encode1(0)
                    Encode1(1)
                    EncodeCipherStr("!notice hi")
                }
            }
            with(ChatMsgReq) { chatBuf.handle(cs) }
            assertEquals(0, chatBuf.readableBytes())
        } finally {
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `create room keeps saved super bomber and non chief slot select saves`() {
        // 档案已保存超级宝宝 31，建房包上报本地默认值 5：槽位与档案都必须保持 31
        val (ch, cs) = newClient(9718, "super_owner", bomber = 31)
        val (guestCh, guestCs) = newClient(9719, "guest")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("SuperRoom", bomber = 5)).handle(cs) }
            val room = Room.current!!
            assertEquals(31, room.slots[0].bomber.toInt(), "建房不得把超级宝宝洗成上报的默认值")
            assertEquals(31, PlayerService.findByUserId(9718)?.bomber)

            // 客人坐在非 0 槽选超级蓝妹妹 24：必须落库（旧逻辑只保存 slot 0）
            val guestProfile = requireNotNull(guestCs.player)
            room.post { room.joinHuman(guestProfile, guestCs, 1, listOf(5)) }
            assertSame(guestCs, room.slots[1].humanClient)
            val payload = byteArrayOf((1 xor 0x5A).toByte(), (24 xor 0x5A).toByte())
            with(SelectBomberReq) { Unpooled.wrappedBuffer(payload).handle(guestCs) }
            assertEquals(24, room.slots[1].bomber.toInt())
            assertEquals(24, PlayerService.findByUserId(9719)?.bomber, "非 0 槽选角必须保存")
        } finally {
            guestCh.finishAndReleaseAll()
            ch.finishAndReleaseAll()
        }
    }

    @Test
    fun `select bomber sends op20 to self and op105 to everyone`() {
        // 自己画面角色由本机 CUDI（op 20 第 12 栏）决定，他人靠 op 105 槽位
        // 广播：只发 op 105 时他人看到换角、自己没换。选自己槽必须先给自己
        // 补 op 20，再向全房广播 op 105；房主不应收到 op 20。
        val (ch, cs) = newClient(9720, "select_owner")
        val (guestCh, guestCs) = newClient(9721, "select_guest")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createSessionPayload("SelectRoom")).handle(cs) }
            val room = Room.current!!
            room.post { room.joinHuman(requireNotNull(guestCs.player), guestCs, 1, listOf(5)) }
            fun drainOps(channel: EmbeddedChannel): List<Int> {
                val ops = mutableListOf<Int>()
                while (true) {
                    val pkt = channel.readOutbound<PKT>() ?: break
                    ops += OpcodeManager.getSendOp(pkt::class.java)
                }
                return ops
            }
            drainOps(ch); drainOps(guestCh)

            // 真实客户端载荷第一字节是本地玩家序号：客人坐在 slot1 点击自己
            // 角色时发 E1(0)，不是 E1(1)。旧逻辑当房间槽号改了房主 slot0。
            val hostBomberBefore = room.slots[0].bomber.toInt()
            val payload = byteArrayOf((0 xor 0x5A).toByte(), (6 xor 0x5A).toByte())
            with(SelectBomberReq) { Unpooled.wrappedBuffer(payload).handle(guestCs) }

            assertEquals(listOf(20, 105), drainOps(guestCh), "自己必须先收到 op20 更新 CUDI，再收到 op105")
            assertEquals(listOf(105), drainOps(ch), "他人只收到 op105 槽位广播")
            assertEquals(6, room.slots[1].bomber.toInt(), "客人自己的 slot1 必须换角")
            assertEquals(hostBomberBefore, room.slots[0].bomber.toInt(), "房主 slot0 不得被客人改掉")
            assertEquals(6, PlayerService.findByUserId(9721)?.bomber)
        } finally {
            guestCh.finishAndReleaseAll()
            ch.finishAndReleaseAll()
        }
    }
}

