package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.handler.StageInitReq
import bnbemu.handler.lobby.CreateSessionReq
import bnbemu.handler.lobby.JoinFreeSessionReq
import bnbemu.packet.ClientStage
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.service.PlayerService
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 多房间共存生命周期回归：
 *   - 创建者仍在房内时，其他玩家新建房间不得销毁原房间；
 *   - 创建者回大厅且房内无其他真人时只解散自己那间房；
 *   - 创建者在对局中退出，结算回房阶段让所有玩家回大厅并解散房间。
 */
class MultiRoomLifecycleTest {

    @BeforeEach
    fun setUp() {
        Room.leave()
        LobbyRooms.clear()
    }

    @AfterEach
    fun tearDown() {
        Room.leave()
        LobbyRooms.clear()
    }

    private fun newClient(
        userId: Int,
        username: String,
        charName: String,
    ): Triple<EmbeddedChannel, ClientSocket, PlayerProfile> {
        val profile = PlayerService.registerProfile(PlayerProfile(userId, username, charName))
        val cs = ClientSocket().apply {
            playerId = profile.userId
            stage = ClientStage.Lobby.value
        }
        val ch = EmbeddedChannel(cs)
        return Triple(ch, cs, profile)
    }

    private fun createPayload(name: String): ByteArray {
        val buf = Unpooled.buffer()
        SendPacketBase(buf).apply {
            EncodeCipherStr(name)
            EncodeCipherStr("")
            Encode1(0)  // practice
            Encode1(1)
            Encode1(4)
            Encode1(15)
            Encode4(0)
        }
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    private fun joinFreePayload(): ByteArray {
        val buf = Unpooled.buffer()
        SendPacketBase(buf).apply {
            Encode1(1)
            Encode1(4)
            Encode2(100)
            Encode2(0)
        }
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    private fun readAll(ch: EmbeddedChannel): List<PKT> =
        generateSequence { ch.readOutbound<PKT>() }.toList()

    private fun op(pkt: PKT): Int = OpcodeManager.getSendOp(pkt::class.java)

    @Test
    fun `two rooms coexist and creator leaving dissolves only own room`() {
        val (aCh, a, _) = newClient(99501, "multi_a", "A")
        val (bCh, b, _) = newClient(99502, "multi_b", "B")
        try {
            // A 创建房间，B 快速加入
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPayload("RoomA")).handle(a) }
            val roomA = requireNotNull(Room.current)
            aCh.runPendingTasks(); bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(b) }
            bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)
            assertSame(b, roomA.slots[1].humanClient)

            // B 退回大厅：非房主离开，A 的房间保留
            with(StageInitReq) { Unpooled.buffer().handle(b) }
            bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)
            assertSame(roomA, Room.byId(roomA.sessionId))
            assertNull(roomA.slots[1].humanClient)

            // B 创建自己的房间：A 仍在原房，A 的房间不得被销毁
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPayload("RoomB")).handle(b) }
            val roomB = requireNotNull(Room.current)
            bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)
            assertNotSame(roomA, roomB)
            assertEquals(2, Room.allRooms().size)
            assertTrue(LobbyRooms.entries().any { it.roomId == roomA.sessionId })
            assertTrue(LobbyRooms.entries().any { it.roomId == roomB.sessionId })

            // B 是自己房间的创建者，回大厅后只解散 B 房，A 房仍在列表里
            with(StageInitReq) { Unpooled.buffer().handle(b) }
            bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)
            assertNull(Room.byId(roomB.sessionId), "创建者回大厅且房内无人，B 房必须解散")
            assertSame(roomA, Room.byId(roomA.sessionId), "A 仍在房内，A 房必须保留")
            assertEquals(listOf(roomA.sessionId), LobbyRooms.entries().map { it.roomId })
        } finally {
            aCh.finishAndReleaseAll()
            bCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `creator leaving during battle sends everyone to lobby after settlement`() {
        val (aCh, a, _) = newClient(99511, "battle_a", "A")
        val (bCh, b, _) = newClient(99512, "battle_b", "B")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPayload("BattleRoom")).handle(a) }
            val room = requireNotNull(Room.current)
            aCh.runPendingTasks(); bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(b) }
            bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)
            room.startGame()
            aCh.runPendingTasks(); bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)

            // 对局进行中房主退回大厅：房间先保留，等结算
            with(StageInitReq) { Unpooled.buffer().handle(a) }
            aCh.runPendingTasks(); bCh.runPendingTasks()
            readAll(aCh); readAll(bCh)
            assertTrue(room.dissolveAfterBattle)
            assertSame(room, Room.byId(room.sessionId))

            // 结算回房阶段：所有剩余玩家回大厅，房间解散
            bCh.outboundMessages().clear()
            assertTrue(room.backToRoom(force = true))
            bCh.runPendingTasks()
            val packets = readAll(bCh)
            assertTrue(packets.any { op(it) == 97 }, "必须下发 op 97 ChangeStage(11) 让客户端回大厅")
            assertEquals(ClientStage.Lobby.value, b.stage)
            assertNull(Room.byId(room.sessionId), "结算后房间必须解散")
            assertTrue(LobbyRooms.entries().isEmpty())
        } finally {
            aCh.finishAndReleaseAll()
            bCh.finishAndReleaseAll()
        }
    }
}
