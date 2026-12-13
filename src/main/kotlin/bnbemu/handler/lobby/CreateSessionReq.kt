package bnbemu.handler.lobby

import bnbemu.netty.Decode1
import bnbemu.netty.Decode4
import bnbemu.netty.DecodeCipherStr
import bnbemu.netty.NettyServer
import bnbemu.netty.PKTHandler
import bnbemu.packet.ClientStage
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.server.RoomMode
import bnbemu.server.sendRoomEntryChain
import bnbemu.server.toRoomEntry
import bnbemu.service.player
import org.tinylog.kotlin.Logger

val CreateSessionReq = PKTHandler { c ->
    val roomName = DecodeCipherStr
    val password = DecodeCipherStr
    val mode = Decode1                          // a4: 0 练习 / AI 房, 1 普通房
    val playerCount = Decode1.coerceIn(0, 8)
    val bombers = List(playerCount) { Decode1 } // 每个本地玩家一个, 不能固定读 1 个
    val sessionType = Decode1                   // a5: 15 练习房, 0 普通房, 14 怪物, 16 激战
    val ruleId = Decode4

    val roomLoop = runCatching { c.ch.eventLoop() }.getOrElse { NettyServer.workerGroup.next() }
    val ownerUserId = c.player?.userId ?: 0
    val room = Room(executor = roomLoop).apply {
        sessionId = LobbyRooms.allocateSessionId()
        this.ownerUserId = ownerUserId
        sessionMode = mode
        this.sessionType = sessionType
        this.ruleId = ruleId
        name = roomName
        this.password = password
        localBombers = bombers
        // 默认图用 Room 的图名派生值（Patrit14），不再写死 mapId=253：
        // 扩充表里 253 是客户端本地没有的 Desert03（2026-12-13 地图错排查）。
    }
    // 必须先分配 sessionId 再注册，否则房间索引键与 room.sessionId 不一致。
    Room.enter(room, c)

    Logger.info(
        "[CreateSession] mode=$mode (${room.mode}) type=$sessionType rule=$ruleId " +
            "name='$roomName' pw=${password.isNotEmpty()} players=$playerCount bombers=$bombers"
    )

    val player = c.player
    when (room.mode) {
        RoomMode.MONSTER -> {
            Room.defaultMonsterMap()?.let { defaultMap ->
                room.mapId = defaultMap.mapId
                room.activeMapId = defaultMap.mapId
                room.themeId = defaultMap.themeId
            }
            room.setupMonsterSlots(player, c, bombers)
        }
        RoomMode.AI_BATTLE -> room.setupAiBattleSlots(player, c, bombers)
        RoomMode.NORMAL_PVP -> room.setupNormalPvpSlots(player, c, bombers)
        RoomMode.PRACTICE -> room.setupPracticeSlots(player, c, bombers)
    }

    sendRoomEntryChain(c, room)
    c.stage = ClientStage.Room.value
    // 建房者已经切入房间舞台；把新房广播给仍在大厅的其他玩家（op 86 add）。
    LobbyRooms.publish(room, room.toRoomEntry(ownerUserId), creator = c)
}
