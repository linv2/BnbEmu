package bnbemu.server

import bnbemu.domain.PlayerProfile
import bnbemu.netty.ClientSocket
import bnbemu.netty.PKT
import bnbemu.packet.ClientStage
import bnbemu.packet.room.PracticeSetSlotAI
import bnbemu.packet.room.PracticeSlotReady
import bnbemu.packet.room.SelectColor
import bnbemu.packet.room.SetPlayer
import bnbemu.packet.room.SlotBomber
import bnbemu.service.protocolProfile

/**
 * 把真人玩家放进已有房间，并向双方下发协议同步包。
 *
 * 必须在 [room] 所属 EventLoop 内调用（[Room.joinHuman] 内部会再次断言）。
 * 调用者负责在失败时按自己的入口协议（op 83 / op 84）回错误码。
 *
 * @return 本次占用的槽号；房间已开局、满员或该连接已在房内时返回 null
 */
fun joinRoomAndSendEntryChain(
    c: ClientSocket,
    room: Room,
    player: PlayerProfile,
    playerCount: Int,
    requestedBombers: List<Int>,
    entryResult: PKT,
): List<Int>? {
    room.assertInEventLoop()
    val existingClients = room.uniqueClients.toList()
    val joinedSlots = room.joinHuman(player, c, playerCount, requestedBombers) ?: return null

    val syncPackets = mutableListOf<PKT>()
    joinedSlots.forEach { slotIdx ->
        val slot = room.slots[slotIdx]
        val profile = slot.protocolProfile ?: player
        syncPackets += PracticeSlotReady(slot = slotIdx, state = 2)
        if (room.mode == RoomMode.PRACTICE || room.mode == RoomMode.AI_BATTLE) {
            syncPackets += PracticeSetSlotAI(slot = slotIdx, isAI = false)
        }
        syncPackets += SetPlayer(slotId = slotIdx, slot = slot, player = profile)
        syncPackets += SelectColor(slot = slotIdx, color = slot.color.toInt(), extended = room.isNormalPvp)
        syncPackets += SlotBomber(slot = slotIdx, bomber = slot.bomber.toInt())
    }
    existingClients.filter { it !== c }.forEach { client -> client.send(*syncPackets.toTypedArray()) }

    sendRoomEntryChain(c, room, selfSlots = joinedSlots, entryResult = entryResult)
    c.stage = ClientStage.Room.value
    return joinedSlots
}
