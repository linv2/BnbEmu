package bnbemu.netty

import bnbemu.codec.buildSsdBlock
import bnbemu.codec.ssdEncode
import bnbemu.codec.unpackSsdBlock
import bnbemu.domain.PlayerProfile
import bnbemu.handler.JoinSessionReq
import bnbemu.handler.lobby.CreateSessionReq
import bnbemu.packet.ClientStage
import bnbemu.packet.lobby.RoomEntry
import bnbemu.packet.lobby.RoomList
import bnbemu.packet.lobby.RoomListRemove
import bnbemu.packet.lobby.RoomListUpdate
import bnbemu.packet.lobby.RoomListUpdateEntry
import bnbemu.packet.lobby.addRemoveStream
import bnbemu.packet.lobby.updateStream
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.server.syncLobby
import bnbemu.service.PlayerService
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 大厅房间实时同步（S→C op 86）回归测试。
 *
 * 覆盖：
 *  - op 86 的 add / remove / update 三种线格式；
 *  - 大厅玩家 A 建房后，仍在频道大厅的玩家 B 会收到新增房间通知；
 *  - 房间改名后，B 收到增量更新；房间销毁后，B 收到删除通知；
 *  - 新进入大厅的玩家拿到的 op 87 全量列表包含当前房间。
 */
class LobbyRoomSyncTest {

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

    private fun createPracticePayload(name: String): ByteArray {
        val buf = Unpooled.buffer()
        SendPacketBase(buf).apply {
            EncodeCipherStr(name)
            EncodeCipherStr("")
            Encode1(0)       // practice / AI room
            Encode1(1)       // one local player
            Encode1(0)       // bomber
            Encode1(15)      // practice session type
            Encode4(66)      // rule id
        }
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    private fun readAll(ch: EmbeddedChannel): List<PKT> =
        generateSequence { ch.readOutbound<PKT>() }.toList()

    private fun op(pkt: PKT): Int = OpcodeManager.getSendOp(pkt::class.java)

    @Test
    fun `op 86 add remove and update match the documented wire format`() {
        val entry = RoomEntry(
            roomId = 75,
            handle = 7215,
            name = "Come quick~",
            hasPassword = true,
            curPlusClosed = 2,
            closedSlots = 0,
            maxPlusClosed = 8,
            sessionType = 0,
            mapId = 176,
        )
        assertEquals(86, OpcodeManager.getSendOp(RoomListUpdate()::class.java))

        // add
        val add = decodeUpdate(RoomListUpdate(adds = listOf(entry)))
        assertEquals(0, add.updates.size)
        assertEquals(1, add.adds.size)
        assertEquals(entry, add.adds.single())
        assertTrue(add.removes.isEmpty())

        // remove
        val remove = decodeUpdate(
            RoomListUpdate(removes = listOf(RoomListRemove(roomId = 75, handle = 7215)))
        )
        assertTrue(remove.updates.isEmpty())
        assertTrue(remove.adds.isEmpty())
        assertEquals(listOf(RoomListRemove(75, 7215)), remove.removes)

        // update: name/password/type 使用 0x100 合并块
        val update = decodeUpdate(
            RoomListUpdate(
                updates = listOf(
                    RoomListUpdateEntry(
                        roomId = 75,
                        handle = 7215,
                        name = "Renamed",
                        hasPassword = false,
                        sessionType = 15,
                        unk54 = 0,
                    )
                )
            )
        )
        assertEquals(1, update.updates.size)
        val u = update.updates.single()
        assertEquals(0x100, u.mask)
        assertEquals("Renamed", u.name)
        assertEquals(false, u.hasPassword)
        assertEquals(15, u.sessionType)
    }

    @Test
    fun `room creation is broadcast to other lobby players and removal follows destroy`() {
        val (creatorCh, creator, creatorProfile) = newClient(9801, "sync_u1", "Creator")
        val (lobbyCh, _, _) = newClient(9802, "sync_u2", "Observer")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPracticePayload("SyncRoom")).handle(creator) }
            val room = requireNotNull(Room.current)

            val addPacket = readAll(lobbyCh).singleOrNull { op(it) == 86 }
            assertNotNull(addPacket, "大厅玩家必须收到 S→C op 86 建房通知")
            val add = decodeUpdate(addPacket!!)
            assertEquals(1, add.adds.size)
            assertEquals(room.sessionId, add.adds.single().roomId)
            assertEquals(creatorProfile.userId, add.adds.single().handle)
            assertEquals("SyncRoom", add.adds.single().name)
            assertEquals(15, add.adds.single().sessionType)
            assertEquals(1, add.adds.single().curPlusClosed)
            assertEquals(8, add.adds.single().maxPlusClosed)

            // 建房者已经切到房间舞台，不应再收到自己的大厅 op 86。
            assertFalse(readAll(creatorCh).any { op(it) == 86 })

            // 房间改名 -> 另一大厅玩家收到增量 update。
            room.post {
                room.name = "SyncRoom-2"
                room.syncLobby()
            }
            val updatePacket = readAll(lobbyCh).singleOrNull { op(it) == 86 }
            assertNotNull(updatePacket, "房间改名后必须收到 op 86 更新")
            val update = decodeUpdate(updatePacket!!)
            assertEquals(1, update.updates.size)
            assertEquals("SyncRoom-2", update.updates.single().name)
            assertEquals(room.sessionId, update.updates.single().roomId)

            // 销毁房间 -> 删除通知。
            Room.leave()
            val removePacket = readAll(lobbyCh).singleOrNull { op(it) == 86 }
            assertNotNull(removePacket, "房间销毁后必须收到 op 86 删除通知")
            val remove = decodeUpdate(removePacket!!)
            assertEquals(listOf(RoomListRemove(room.sessionId, creatorProfile.userId)), remove.removes)
        } finally {
            creatorCh.finishAndReleaseAll()
            lobbyCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `new lobby player receives full room list containing the live room`() {
        val (creatorCh, creator, creatorProfile) = newClient(9811, "sync_u3", "Owner")
        val (newcomerCh, newcomer, _) = newClient(9812, "sync_u4", "Newcomer")
        try {
            with(CreateSessionReq) { Unpooled.wrappedBuffer(createPracticePayload("VisibleRoom")).handle(creator) }
            val room = requireNotNull(Room.current)
            newLobbyRead(newcomerCh) // 丢弃此前可能存在的非 lobby 包

            with(JoinSessionReq) { Unpooled.buffer().handle(newcomer) }
            val roomListPacket = readAll(newcomerCh).singleOrNull { op(it) == 87 }
            assertNotNull(roomListPacket, "新进大厅的玩家必须收到 op 87 全量房间列表")
            val entries = decodeRoomList(roomListPacket!!)
            assertEquals(1, entries.size)
            assertEquals(room.sessionId, entries.single().roomId)
            assertEquals(creatorProfile.userId, entries.single().handle)
            assertEquals("VisibleRoom", entries.single().name)
        } finally {
            creatorCh.finishAndReleaseAll()
            newcomerCh.finishAndReleaseAll()
        }
    }

    private fun newLobbyRead(ch: EmbeddedChannel) {
        while (ch.readOutbound<PKT>() != null) Unit
    }

    // ---- op 86 独立解码器（镜像文档中的 sub_510078 / sub_504974 / sub_504FE4）----

    private data class DecodedUpdate(
        val updates: List<DecodedUpdateEntry>,
        val adds: List<RoomEntry>,
        val removes: List<RoomListRemove>,
    )

    private data class DecodedUpdateEntry(
        val roomId: Int,
        val handle: Int,
        val mask: Int,
        val isPlaying: Boolean?,
        val name: String?,
        val hasPassword: Boolean?,
        val sessionType: Int?,
    )

    private fun decodeUpdate(pkt: PKT): DecodedUpdate {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        val updateCount = buf.Decode2
        val addRemoveCount = buf.Decode2

        val updates = if (updateCount > 0) {
            val len = buf.Decode4
            val plain = unSsdAndUnpack(ByteArray(len).also { buf.readBytes(it) })
            decodeUpdates(plain, updateCount)
        } else emptyList()
        val (adds, removes) = if (addRemoveCount > 0) {
            val len = buf.Decode4
            val plain = unSsdAndUnpack(ByteArray(len).also { buf.readBytes(it) })
            decodeAddRemove(plain, addRemoveCount)
        } else emptyList<RoomEntry>() to emptyList()
        assertEquals(0, buf.readableBytes(), "op 86 编码必须被完整消费")
        return DecodedUpdate(updates, adds, removes)
    }

    private fun decodeUpdates(plain: ByteArray, count: Int): List<DecodedUpdateEntry> {
        var p = 0
        return (0 until count).map {
            val roomId = le16(plain, p); p += 2
            val handle = le32(plain, p); p += 4
            val mask = le16(plain, p); p += 2
            var isPlaying: Boolean? = null
            var name: String? = null
            var hasPassword: Boolean? = null
            var sessionType: Int? = null
            if (mask and 0x001 != 0) isPlaying = plain[p++].toInt() != 0
            if (mask and 0x002 != 0) p += 6
            if (mask and 0x004 != 0) p += 1
            if (mask and 0x008 != 0) p += 1
            if (mask and 0x010 != 0) p += 1
            if (mask and 0x020 != 0) {
                name = readSs(plain, p).also { p += 4 + it.length }
            }
            if (mask and 0x040 != 0) hasPassword = plain[p++].toInt() != 0
            if (mask and 0x080 != 0) p += 1
            if (mask and 0x100 != 0) {
                name = readSs(plain, p); p += 4 + name.length
                hasPassword = plain[p++].toInt() != 0
                sessionType = plain[p++].toInt() and 0xFF
                p += 1
            }
            if (mask and 0x200 != 0) p += 1
            DecodedUpdateEntry(roomId, handle, mask, isPlaying, name, hasPassword, sessionType)
        }
    }

    private fun decodeAddRemove(plain: ByteArray, count: Int): Pair<List<RoomEntry>, List<RoomListRemove>> {
        var p = 0
        val adds = mutableListOf<RoomEntry>()
        val removes = mutableListOf<RoomListRemove>()
        repeat(count) {
            val isAdd = (plain[p++].toInt() and 0xFF) != 0
            val roomId = le16(plain, p); p += 2
            val handle = le32(plain, p); p += 4
            if (!isAdd) {
                removes += RoomListRemove(roomId, handle)
            } else {
                val name = readSs(plain, p); p += 4 + name.length
                val hasPassword = plain[p++].toInt() != 0
                val unk54 = plain[p++].toInt() and 0xFF
                val cur = plain[p++].toInt() and 0xFF
                val closed = plain[p++].toInt() and 0xFF
                val max = plain[p++].toInt() and 0xFF
                val sessionType = plain[p++].toInt() and 0xFF
                val mapId = le32(plain, p); p += 4
                val unkA8 = plain[p++].toInt() and 0xFF
                val feature67 = plain[p++].toInt() and 0xFF
                adds += RoomEntry(
                    roomId = roomId, handle = handle, name = name, hasPassword = hasPassword,
                    unk54 = unk54, curPlusClosed = cur, closedSlots = closed, maxPlusClosed = max,
                    sessionType = sessionType, mapId = mapId, unkA8 = unkA8, feature67 = feature67,
                )
            }
        }
        assertEquals(plain.size, p, "add/remove 流必须被完全消费")
        return adds to removes
    }

    private fun decodeRoomList(pkt: PKT): List<RoomEntry> {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        val count = buf.Decode2
        if (count == 0) return emptyList()
        val len = buf.Decode4
        val plain = unSsdAndUnpack(ByteArray(len).also { buf.readBytes(it) })
        var p = 0
        return (0 until count).map {
            val roomId = le16(plain, p); p += 2
            val handle = le32(plain, p); p += 4
            val name = readSs(plain, p); p += 4 + name.length
            val hasPassword = plain[p++].toInt() != 0
            val unk54 = plain[p++].toInt() and 0xFF
            val isPlaying = plain[p++].toInt() != 0
            val unk78 = le16(plain, p); p += 2
            val cur = plain[p++].toInt() and 0xFF
            val closed = plain[p++].toInt() and 0xFF
            val max = plain[p++].toInt() and 0xFF
            val sessionType = plain[p++].toInt() and 0xFF
            val mapId = le32(plain, p); p += 4
            val unkA8 = plain[p++].toInt() and 0xFF
            val feature67 = plain[p++].toInt() and 0xFF
            RoomEntry(
                roomId = roomId, handle = handle, name = name, hasPassword = hasPassword,
                unk54 = unk54, isPlaying = isPlaying, unk78 = unk78, curPlusClosed = cur,
                closedSlots = closed, maxPlusClosed = max, sessionType = sessionType,
                mapId = mapId, unkA8 = unkA8, feature67 = feature67,
            )
        }
    }

    private fun unSsdAndUnpack(raw: ByteArray): ByteArray {
        val plain = ByteArray(raw.size)
        var i = 0
        while (i + 4 <= raw.size) {
            val v = intBe(raw, i) xor 0x96CA5395.toInt()
            plain[i] = (v and 0xFF).toByte()
            plain[i + 1] = ((v ushr 8) and 0xFF).toByte()
            plain[i + 2] = ((v ushr 16) and 0xFF).toByte()
            plain[i + 3] = ((v ushr 24) and 0xFF).toByte()
            i += 4
        }
        if (i + 2 <= raw.size) {
            val v = (((raw[i].toInt() and 0xFF) shl 8) or (raw[i + 1].toInt() and 0xFF)) xor 0xA569
            plain[i] = (v and 0xFF).toByte()
            plain[i + 1] = ((v ushr 8) and 0xFF).toByte()
            i += 2
        }
        if (i < raw.size) plain[i] = ((raw[i].toInt() and 0xFF) xor 0x5A).toByte()
        return unpackSsdBlock(plain)
    }

    private fun readSs(b: ByteArray, off: Int): String {
        val len = le32(b, off)
        return String(b, off + 4, len, Charsets.ISO_8859_1)
    }

    private fun intBe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, off: Int): Int =
        le16(b, off) or (le16(b, off + 2) shl 16)
}
