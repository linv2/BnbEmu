package bnbemu.handler.lobby

import bnbemu.domain.MAX_SESSION_SLOTS
import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.DecodeCipherStr
import bnbemu.netty.PKTHandler
import bnbemu.packet.lobby.EnterSessionResult
import bnbemu.packet.lobby.SESSION_ENTER_CANT_JOIN
import bnbemu.packet.lobby.SESSION_ENTER_WRONG_PASSWORD
import bnbemu.packet.lobby.SESSION_TYPE_PRACTICE
import bnbemu.server.Room
import bnbemu.server.bomber
import bnbemu.server.joinRoomAndSendEntryChain
import bnbemu.service.PlayerService
import bnbemu.service.player
import org.tinylog.kotlin.Logger

// ============================================================================
// C→S op 76 — 加入已有房间 (JoinRoomReq)
// ============================================================================
// 触发: 大厅房间列表双击某一间房 (CA.exe 0x00508BD7 / 0x0050D3B1 发包点)。
//
// 真实载荷 (2026-12-10 两客户端实测，B 双击 A 的房间):
//   A5 22 96 CA 74 85 A5 69 5B 5E
//   A5 22           = E2(roomId=75)
//   96 CA 74 85     = E4(handle=10000)，与 op 87/86 条目的 handle 同源
//   A5 69           = EncodeCipherStr("")，房间密码
//   5B              = E1(localPlayerCount=1)
//   5E              = E1(bomber=4)，每个本地玩家一个角色 id
//
// 发包点字段顺序 (0x00508BD7):
//   E2(roomId) + E4(handle) + EncodeCipherStr(password) +
//   E1(localPlayerCount) + N×E1(bomber)
//
// 成功时走与 op 75 建房相同的 [sendRoomEntryChain]，但 selfSlots 指向新入座的槽位，
// 让客户端把自己放进正确的槽 (A 在 slot 0 时 B 进 slot 1)。房内其他玩家收到
// op 106/100/104/105(/103) 增量同步；失败时回 S→C op 83 EnterSessionResult 错误码。
// ============================================================================
val JoinRoomReq = PKTHandler { c ->
    val roomId = Decode2
    val handle = Decode4
    val password = DecodeCipherStr
    val playerCount = Decode1.coerceIn(0, MAX_SESSION_SLOTS)
    val bombers = List(playerCount) { Decode1 }

    val targetRoom = Room.byId(roomId)
    fun reject(result: Int, reason: String) {
        Logger.info("[JoinRoomReq] 拒绝加入 room=$roomId handle=$handle: $reason")
        c send EnterSessionResult(
            sessionId = roomId,
            sessionType = targetRoom?.sessionType ?: SESSION_TYPE_PRACTICE,
            result = result,
        )
    }

    if (targetRoom == null) {
        reject(SESSION_ENTER_CANT_JOIN, "房间不存在")
        return@PKTHandler
    }
    if (targetRoom.sessionId != roomId) {
        reject(SESSION_ENTER_CANT_JOIN, "房号不匹配 (当前 ${targetRoom.sessionId})")
        return@PKTHandler
    }
    val roomHandle = targetRoom.ownerUserId.takeIf { it != 0 }
        ?: targetRoom.slots.getOrNull(targetRoom.chiefSlotIndex())?.humanUserId
        ?: 0
    if (handle != 0 && roomHandle != 0 && handle != roomHandle) {
        reject(SESSION_ENTER_CANT_JOIN, "handle 不匹配 (当前 $roomHandle)")
        return@PKTHandler
    }
    if (targetRoom.password.isNotEmpty() && targetRoom.password != password) {
        reject(SESSION_ENTER_WRONG_PASSWORD, "密码错误")
        return@PKTHandler
    }
    if (playerCount <= 0) {
        reject(SESSION_ENTER_CANT_JOIN, "本地玩家数非法")
        return@PKTHandler
    }

    val player = c.player ?: PlayerService.activeProfile
    targetRoom.post {
        if (Room.byId(targetRoom.sessionId) !== targetRoom) {
            reject(SESSION_ENTER_CANT_JOIN, "房间已解散")
            return@post
        }
        val entryResult = EnterSessionResult(
            sessionId = targetRoom.sessionId,
            sessionType = targetRoom.sessionType,
        )
        val joinedSlots = joinRoomAndSendEntryChain(
            c = c,
            room = targetRoom,
            player = player,
            playerCount = playerCount,
            requestedBombers = bombers,
            entryResult = entryResult,
        )
        if (joinedSlots == null) {
            reject(SESSION_ENTER_CANT_JOIN, "房间已开局或没有可入座的空槽")
            return@post
        }

        Logger.info(
            "[JoinRoomReq] room=$roomId ${player.charName} (${player.userId}) 加入 -> slots=$joinedSlots " +
                "bombers=${joinedSlots.map { targetRoom.slots[it].bomber.toInt() }}"
        )
    }
}
