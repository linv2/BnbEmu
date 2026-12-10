package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.handler.lobby.CreateSessionReq
import bnbemu.handler.lobby.JoinFreeSessionReq
import bnbemu.packet.ClientStage
import bnbemu.packet.lobby.JOIN_FREE_NO_ROOM
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.server.SlotOccupant
import bnbemu.service.PlayerService
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * C→S op 77 (JoinFreeSessionReq) 回归：大厅“快速加入空闲房间”。
 */
class JoinFreeSessionReqTest {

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

    private fun createPayload(
        name: String,
        password: String = "",
        mode: Int = 1,
        sessionType: Int = 0,
    ): ByteArray {
        val buf = Unpooled.buffer()
        SendPacketBase(buf).apply {
            EncodeCipherStr(name)
            EncodeCipherStr(password)
            Encode1(mode)
            Encode1(1)
            Encode1(4)
            Encode1(sessionType)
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

    private fun decodeJoinFree(pkt: PKT): JoinFreePayload {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        val result = buf.Decode1
        if (result != 0) return JoinFreePayload(result, 0, 0, 0, 0)
        return JoinFreePayload(
            result = result,
            session = buf.Decode2,
            seq = buf.Decode4,
            sessionType = buf.Decode1,
            state = buf.Decode1,
        )
    }

    private fun setPlayerEntries(pkt: PKT): Pair<Int, Int> {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        return buf.Decode1 to buf.Decode4
    }

    private data class JoinFreePayload(
        val result: Int,
        val session: Int,
        val seq: Int,
        val sessionType: Int,
        val state: Int,
    )

    @Test
    fun `real op 77 payload layout matches captured bytes`() {
        assertEquals("5B5EA50DA569", ByteBufUtil.hexDump(joinFreePayload()).uppercase())
    }

    @Test
    fun `quick join without any room returns CantFindEmptyRoom and does not create a room`() {
        val (clientCh, client, _) = newClient(99401, "quick_solo", "Solo")
        try {
            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(client) }
            clientCh.runPendingTasks()

            val result = readAll(clientCh).firstOrNull { op(it) == 84 }
            assertNotNull(result, "没有房间时必须下发 S→C op 84")
            assertEquals(JOIN_FREE_NO_ROOM, decodeJoinFree(result!!).result)
            assertEquals(ClientStage.Lobby.value, client.stage)
            assertNull(Room.current, "服务端不得自动建房")
            assertEquals(0, LobbyRooms.entries().size)
        } finally {
            clientCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `quick join reuses an existing room and synchronizes both players`() {
        val (hostCh, host, hostProfile) = newClient(99411, "quick_host", "Host")
        val (guestCh, guest, guestProfile) = newClient(99412, "quick_guest", "Guest")
        try {
            with(CreateSessionReq) {
                Unpooled.wrappedBuffer(createPayload("QuickRoom")).handle(host)
            }
            val room = requireNotNull(Room.current)
            hostCh.runPendingTasks()
            guestCh.runPendingTasks()
            readAll(hostCh)
            readAll(guestCh)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(guest) }
            hostCh.runPendingTasks()
            guestCh.runPendingTasks()

            val guestPackets = readAll(guestCh)
            val result = guestPackets.firstOrNull { op(it) == 84 }
            assertNotNull(result, "已有房间时必须回 S→C op 84")
            val decoded = decodeJoinFree(result!!)
            assertEquals(0, decoded.result)
            assertEquals(room.sessionId, decoded.session)
            assertEquals(room.sessionType, decoded.sessionType)
            assertEquals(ClientStage.Room.value, guest.stage)

            val guestSetPlayers = guestPackets.filter { op(it) == 100 }.map(::setPlayerEntries)
            assertTrue(guestSetPlayers.any { it.first == 1 && it.second == guestProfile.userId }) {
                "加入者必须在 slot 1，实际=$guestSetPlayers"
            }
            assertTrue(guestSetPlayers.any { it.first == 0 && it.second == hostProfile.userId }) {
                "加入者必须看到房主 slot 0，实际=$guestSetPlayers"
            }
            assertSame(guest, room.slots[1].humanClient)
            assertEquals(guestProfile.userId, room.slots[1].humanUserId)

            val hostSetPlayers = readAll(hostCh).filter { op(it) == 100 }.map(::setPlayerEntries)
            assertTrue(hostSetPlayers.any { it.first == 1 && it.second == guestProfile.userId }) {
                "房主必须收到新玩家 op 100，实际=$hostSetPlayers"
            }
            assertEquals(4, LobbyRooms.entries().single().curPlusClosed)
        } finally {
            hostCh.finishAndReleaseAll()
            guestCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `quick join rejoins the same room after a member returns to lobby`() {
        val (hostCh, host, _) = newClient(99431, "rejoin_host", "Host")
        val (guestCh, guest, guestProfile) = newClient(99432, "rejoin_guest", "Guest")
        try {
            with(CreateSessionReq) {
                Unpooled.wrappedBuffer(createPayload("RejoinRoom")).handle(host)
            }
            val room = requireNotNull(Room.current)
            hostCh.runPendingTasks()
            guestCh.runPendingTasks()
            readAll(hostCh)
            readAll(guestCh)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(guest) }
            guestCh.runPendingTasks()
            readAll(guestCh)
            readAll(hostCh)
            assertSame(guest, room.slots[1].humanClient)

            with(bnbemu.handler.StageInitReq) { Unpooled.buffer().handle(guest) }
            guestCh.runPendingTasks()
            readAll(guestCh)
            readAll(hostCh)
            assertSame(room, Room.current, "非房主退回大厅后房间必须保留")
            assertSame(host, room.slots[0].humanClient, "房主必须仍在房内")
            assertNull(room.slots[1].humanClient)
            assertEquals(room.sessionId, LobbyRooms.entries().single().roomId)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(guest) }
            guestCh.runPendingTasks()
            val packets = readAll(guestCh)
            assertNotNull(packets.firstOrNull { op(it) == 84 })
            val guestSetPlayers = packets.filter { op(it) == 100 }.map(::setPlayerEntries)
            assertTrue(guestSetPlayers.any { it.first == 1 && it.second == guestProfile.userId }) {
                "重新快速加入应回到原房间 slot 1，实际=$guestSetPlayers"
            }
            assertSame(guest, room.slots[1].humanClient)
        } finally {
            hostCh.finishAndReleaseAll()
            guestCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `quick join sees no room after owner dissolves it by returning to lobby`() {
        val (hostCh, host, _) = newClient(99441, "dissolve_host", "Host")
        val (guestCh, guest, _) = newClient(99442, "dissolve_guest", "Guest")
        try {
            with(CreateSessionReq) {
                Unpooled.wrappedBuffer(createPayload("DissolveRoom")).handle(host)
            }
            requireNotNull(Room.current)
            hostCh.runPendingTasks()
            guestCh.runPendingTasks()
            readAll(hostCh)
            readAll(guestCh)

            with(bnbemu.handler.StageInitReq) { Unpooled.buffer().handle(host) }
            hostCh.runPendingTasks()
            assertNull(Room.current, "房主回大厅后房间必须解散")
            assertEquals(0, LobbyRooms.entries().size)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(guest) }
            guestCh.runPendingTasks()
            val result = readAll(guestCh).firstOrNull { op(it) == 84 }
            assertNotNull(result)
            assertEquals(JOIN_FREE_NO_ROOM, decodeJoinFree(result!!).result)
            assertEquals(ClientStage.Lobby.value, guest.stage)
        } finally {
            hostCh.finishAndReleaseAll()
            guestCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `quick join rejects a password protected room`() {
        val (hostCh, host, _) = newClient(99421, "quick_pw_host", "Host")
        val (guestCh, guest, _) = newClient(99422, "quick_pw_guest", "Guest")
        try {
            with(CreateSessionReq) {
                Unpooled.wrappedBuffer(createPayload("Locked", password = "secret")).handle(host)
            }
            val room = requireNotNull(Room.current)
            hostCh.runPendingTasks()
            guestCh.runPendingTasks()
            readAll(hostCh)
            readAll(guestCh)

            with(JoinFreeSessionReq) { Unpooled.wrappedBuffer(joinFreePayload()).handle(guest) }
            guestCh.runPendingTasks()

            val result = readAll(guestCh).firstOrNull { op(it) == 84 }
            assertNotNull(result)
            assertEquals(JOIN_FREE_NO_ROOM, decodeJoinFree(result!!).result)
            assertEquals(ClientStage.Lobby.value, guest.stage)
            assertTrue(room.slots[1].occupant is SlotOccupant.ServerBot)
        } finally {
            hostCh.finishAndReleaseAll()
            guestCh.finishAndReleaseAll()
        }
    }
}
