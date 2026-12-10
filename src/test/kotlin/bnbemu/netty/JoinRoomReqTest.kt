package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.handler.lobby.CreateSessionReq
import bnbemu.handler.lobby.JoinRoomReq
import bnbemu.packet.ClientStage
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.server.SlotOccupant
import bnbemu.service.PlayerService
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * C→S op 76 (JoinRoomReq) 回归：大厅双击别人房间后真正入座。
 */
class JoinRoomReqTest {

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
        stage: ClientStage = ClientStage.Lobby,
    ): Triple<EmbeddedChannel, ClientSocket, PlayerProfile> {
        val profile = PlayerService.registerProfile(PlayerProfile(userId, username, charName))
        val cs = ClientSocket().apply {
            playerId = profile.userId
            this.stage = stage.value
        }
        val ch = EmbeddedChannel(cs)
        return Triple(ch, cs, profile)
    }

    private fun createPayload(name: String, password: String = ""): ByteArray {
        val buf = Unpooled.buffer()
        SendPacketBase(buf).apply {
            EncodeCipherStr(name)
            EncodeCipherStr(password)
            Encode1(0)       // practice / AI room
            Encode1(1)       // one local player
            Encode1(0)       // bomber
            Encode1(15)      // practice session type
            Encode4(66)      // rule id
        }
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    private fun joinPayload(
        roomId: Int,
        handle: Int,
        password: String = "",
        bombers: List<Int> = listOf(4),
    ): ByteArray {
        val buf = Unpooled.buffer()
        SendPacketBase(buf).apply {
            Encode2(roomId)
            Encode4(handle)
            EncodeCipherStr(password)
            Encode1(bombers.size)
            bombers.forEach { Encode1(it) }
        }
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    private fun readAll(ch: EmbeddedChannel): List<PKT> =
        generateSequence { ch.readOutbound<PKT>() }.toList()

    private fun op(pkt: PKT): Int = OpcodeManager.getSendOp(pkt::class.java)

    private fun body(pkt: PKT): io.netty.buffer.ByteBuf =
        Unpooled.buffer().also { pkt.encode(SendPacketBase(it)) }

    private fun enterResult(pkt: PKT): Int {
        val buf = body(pkt)
        return buf.Decode1
    }

    private fun setPlayerEntries(pkt: PKT): Pair<Int, Int> {
        val buf = body(pkt)
        return buf.Decode1 to buf.Decode4
    }

    @Test
    fun `real op 76 payload layout matches captured bytes`() {
        val payload = joinPayload(roomId = 75, handle = 10000, bombers = listOf(4))
        assertEquals("A52296CA7485A5695B5E", ByteBufUtil.hexDump(payload).uppercase())
    }

    @Test
    fun `joining player is seated and both clients receive room state`() {
        val (creatorCh, creator, creatorProfile) = newClient(99101, "join_host", "Host")
        val (joinerCh, joiner, joinerProfile) = newClient(99102, "join_guest", "Guest")
        val (observerCh, observer, _) = newClient(99103, "join_observer", "Observer")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPayload("JoinRoom")).handle(creator) }
            val room = requireNotNull(Room.current)
            assertEquals(creatorProfile.userId, room.ownerUserId)
            creatorCh.runPendingTasks()
            joinerCh.runPendingTasks()
            observerCh.runPendingTasks()
            readAll(creatorCh)
            readAll(joinerCh)
            readAll(observerCh)

            with(JoinRoomReq) { Unpooled.wrappedBuffer(joinPayload(room.sessionId, creatorProfile.userId)).handle(joiner) }
            creatorCh.runPendingTasks()
            joinerCh.runPendingTasks()
            observerCh.runPendingTasks()

            val joinerPackets = readAll(joinerCh)
            val result = joinerPackets.firstOrNull { op(it) == 83 }
            assertNotNull(result, "加入成功必须回 S→C op 83")
            assertEquals(0, enterResult(result!!), "op 83 result 必须为成功")

            val selfSetPlayers = joinerPackets.filter { op(it) == 100 }.map(::setPlayerEntries)
            assertTrue(selfSetPlayers.any { it.first == 1 && it.second == joinerProfile.userId }) {
                "加入者必须收到自己的 op 100，槽位应为 1，实际=$selfSetPlayers"
            }
            assertTrue(selfSetPlayers.any { it.first == 0 && it.second == creatorProfile.userId }) {
                "加入者必须收到房主的 op 100，实际=$selfSetPlayers"
            }
            assertEquals(ClientStage.Room.value, joiner.stage)

            val slot = room.slots[1]
            assertTrue(slot.occupant is SlotOccupant.Human)
            assertSame(joiner, slot.humanClient)
            assertEquals(joinerProfile.userId, slot.humanUserId)

            val hostPackets = readAll(creatorCh)
            assertTrue(hostPackets.any { op(it) == 100 }) {
                "房内玩家必须收到新玩家的 op 100，实际 ops=${hostPackets.map(::op)}"
            }
            val hostSetPlayers = hostPackets.filter { op(it) == 100 }.map(::setPlayerEntries)
            assertTrue(hostSetPlayers.any { it.first == 1 && it.second == joinerProfile.userId })

            val lobbyUpdates = readAll(observerCh).filter { op(it) == 86 }
            assertNotNull(lobbyUpdates.firstOrNull(), "大厅玩家必须收到人数更新 op 86")
            assertEquals(2, LobbyRooms.entries().single().curPlusClosed)
        } finally {
            creatorCh.finishAndReleaseAll()
            joinerCh.finishAndReleaseAll()
            observerCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `wrong password is rejected without changing room state`() {
        val (creatorCh, creator, creatorProfile) = newClient(99201, "pw_host", "Host")
        val (joinerCh, joiner, _) = newClient(99202, "pw_guest", "Guest")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPayload("Locked", "secret")).handle(creator) }
            val room = requireNotNull(Room.current)
            readAll(creatorCh)
            readAll(joinerCh)

            with(JoinRoomReq) {
                Unpooled.wrappedBuffer(joinPayload(room.sessionId, creatorProfile.userId, password = "bad")).handle(joiner)
            }
            val result = readAll(joinerCh).firstOrNull { op(it) == 83 }
            assertNotNull(result)
            assertEquals(1, enterResult(result!!), "密码错误必须回 SESSION_ENTER_WRONG_PASSWORD")
            assertEquals(ClientStage.Lobby.value, joiner.stage)
            assertTrue(room.slots[1].occupant is SlotOccupant.ClientAi)
        } finally {
            creatorCh.finishAndReleaseAll()
            joinerCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `unknown room id is rejected`() {
        val (joinerCh, joiner, _) = newClient(99301, "no_room_guest", "Guest")
        try {
            with(JoinRoomReq) { Unpooled.wrappedBuffer(joinPayload(75, 10000)).handle(joiner) }
            val result = readAll(joinerCh).firstOrNull { op(it) == 83 }
            assertNotNull(result)
            assertEquals(2, enterResult(result!!), "无房间必须回 SESSION_ENTER_CANT_JOIN")
            assertFalse(joiner.stage == ClientStage.Room.value)
        } finally {
            joinerCh.finishAndReleaseAll()
        }
    }
}
