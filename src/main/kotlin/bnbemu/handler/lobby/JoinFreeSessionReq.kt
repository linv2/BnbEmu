package bnbemu.handler.lobby

import bnbemu.domain.MAX_SESSION_SLOTS
import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.PKTHandler
import bnbemu.packet.lobby.JOIN_FREE_NO_ROOM
import bnbemu.packet.lobby.JoinFreeSessionResult
import bnbemu.server.Room
import bnbemu.server.joinRoomAndSendEntryChain
import bnbemu.service.PlayerService
import bnbemu.service.player
import org.tinylog.kotlin.Logger

// ============================================================================
// C→S op 77 — 快速加入空闲房间 (JoinFreeSessionReq)
// ============================================================================
// 大厅「快速加入 / 自动配对」按钮。请求结构见 CA.exe 0x0050D4DC：
//   E1(localPlayerCount) + N×E1(bomber) + E2(filter1) + E2(filter2)
//
// 2026-12-10 实测请求：5B 5E A5 0D A5 69
//   5B    = E1(1)    本地玩家 1 人
//   5E    = E1(4)    角色 4
//   A5 0D = E2(100)  filter1
//   A5 69 = E2(0)    filter2
//
// 客户端语义（2026-12-10 用户实测确认）：
//   - 大厅**有**空闲房间 -> 加入它，回 S→C op 84 成功包（E1(0)+E2(房号)+E4(handle)+
//     E1(房型)+E1(状态)），随后走与 op 75/76 相同的进房链；
//   - 大厅**没有**房间 -> 回 S→C op 84 结果码 JOIN_FREE_NO_ROOM(2)，客户端弹「房间为空」。
//     服务端**不**自动建房。
// ============================================================================
val JoinFreeSessionReq = PKTHandler { c ->
    val playerCount = Decode1.coerceIn(0, MAX_SESSION_SLOTS)
    val localBombers = List(playerCount) { Decode1 }
    val filter1 = Decode2
    val filter2 = Decode2

    fun reject(reason: String) {
        Logger.info(
            "[JoinFreeSessionReq] players=$playerCount bombers=$localBombers " +
                "filter=($filter1,$filter2) -> CantFindEmptyRoom ($reason)"
        )
        c send JoinFreeSessionResult(JOIN_FREE_NO_ROOM)
    }

    if (playerCount <= 0) {
        reject("本地玩家数为 0")
        return@PKTHandler
    }

    // 快速加入只挑当前真实存在的房间；没有房间时明确失败，绝不自动建房。
    // 多房间共存：按房号排序保证选择确定；房间是否仍在由 post 内的 byId 校验。
    // 进行中（battle != null）的房间不参加匹配——此前按房号取第一个无密码
    // 房间，哪怕它正在对局，joinHuman 返回 null 后直接拒绝，不尝试下一个。
    val candidates = Room.allRooms()
        .sortedBy { it.sessionId }
        .filter { room -> room.password.isEmpty() && room.battle == null }
    if (candidates.isEmpty()) {
        reject("当前没有可加入的房间（或都在对局中）")
        return@PKTHandler
    }

    val player = c.player ?: PlayerService.activeProfile
    fun tryJoin(index: Int) {
        if (index >= candidates.size) {
            reject("房间已开局或没有空槽")
            return
        }
        val candidate = candidates[index]
        candidate.post {
            if (Room.byId(candidate.sessionId) !== candidate) {
                tryJoin(index + 1)
                return@post
            }
            val entryResult = JoinFreeSessionResult(
                result = 0,
                session = candidate.sessionId,
                seq = candidate.ownerUserId,
                sessionType = candidate.sessionType,
                state = 0,
            )
            val joinedSlots = joinRoomAndSendEntryChain(
                c = c,
                room = candidate,
                player = player,
                playerCount = playerCount,
                requestedBombers = localBombers,
                entryResult = entryResult,
            )
            if (joinedSlots == null) {
                // 该房间在 post 间隙开局或满员：试下一个候选房间，不直接拒绝。
                tryJoin(index + 1)
                return@post
            }
            Logger.info(
                "[JoinFreeSessionReq] 匹配房间 room=${candidate.sessionId} " +
                    "${player.charName} (${player.userId}) -> slots=$joinedSlots"
            )
        }
    }
    tryJoin(0)
}
