package bnbemu.handler.room

import bnbemu.domain.CharacterRules
import bnbemu.netty.Decode1
import bnbemu.netty.PKTHandler
import bnbemu.packet.room.SlotBomber
import bnbemu.packet.user.UserDynamicInfo
import bnbemu.server.Room
import bnbemu.server.bomber
import bnbemu.service.PlayerService
import bnbemu.service.lucci
import bnbemu.service.player
import bnbemu.server.SlotOccupant
import org.tinylog.kotlin.Logger

// ============================================================================
// 房间内切换角色 (C→S op 87) — 点击房间槽位里的角色头像后发出
// ============================================================================
// 载荷 2B = E1(本地玩家序号 0/1) + E1(bomberIdx)，不是房间槽号（见下方映射）。
// 实测: 抓包明文 5A 5C → E1(0)=本地 1P, E1(6)=bomber 6。
//
// CA.exe 侧证据 (0x4F67E9, CPrepareStrategyAIBattle 的槽位角色设置):
//   发包后立即 `[esi + 0x2f64] = 5` —— 客户端把该槽位锁成"等待服务器确认"状态,
//   锁未清前 0x4F67F7 的 guard 会直接丢弃后续 op 87。
//   真实服务器的应答 = S→C op 105 (2B = E1(slot) + E1(bomber)), 由房间阶段分派器
//   0x4F480C 的 op 105 分支 (虚表 +0x1A0 → 0x4EFBF6) 处理: 只读两个 Encode1,
//   应用角色后于 0x4EFC96 把 `[+0x2f64] == 5` 清零。
//   ⚠️ 缺这个应答 → 槽位永久卡在等待锁, 后续点击角色无任何反应。
//
// 角色进阶卡系统 (Skin / Evolution):
//   当玩家在选角列表点击进阶角色时, 客户端通过 0x006B424B (GetBaseCharacterBySkin)
//   查表将进阶角色转换回基础角色后上报 (如蓝妹妹 10 转换为基础角色 4 蓝蓝 Marid)。
//   服务端在应答 op 105 时, 若玩家已装备进阶卡 (Item 2082 对应角色 4 进阶为 10),
//   必须将槽位 bomber 设为 10 并回发 10, 否则客户端无法触发 0x4ef7fd -> 0x4731c4
//   的高级角色精灵加载逻辑, 导致槽位与出战角色回退为普通基础角色。
//
val SelectBomberReq = PKTHandler { c ->
    val rawSlotIdx = Decode1
    val bomberIdx = Decode1

    val player = c.player
    val effectiveBomber = CharacterRules.resolveEffectiveBomber(bomberIdx, player)
    // ⚠️ 值没变就不写档案：这个包在实际流程里有两种来源——
    //    ① 玩家点房间里的角色头像（真正的换角，2B = 槽位 + 角色）；
    //    ② 客户端「刷新本机槽位」时自动重发（CA.exe 0x4EF96A 只在目标是本机槽时发，
    //       0x4F69E2 是无条件版本），取的是 0x006E50F0 读出的当前角色。
    //    ② 在**未打补丁**的客户端上取的是 `CUDI_bomber & 7`（25 → 1），
    //    无条件写就会把 char 命令/进阶卡设出来的角色洗回低位角色；打完
    //    tools/patch_char_mask.py 的掩码补丁后它报的是真实 id（0..31），这里只做幂等判断。
    val room = c.room
    // ⚠️ 载荷第一字节不是房间槽号，而是本地玩家序号：选角面板点击处理
    // 0x529325 里 uVar6 = (param_2 != 0) ? 1 : 0（本机 1P/2P），再经
    // 0x51c724 发 op87。客人坐在 slot1 点击自己角色时发的是 0，旧逻辑
    // 直接当房间 slot0，把房主角色改了、客人自己没变（2026-12-14 日志
    // 18:31:18 linv3 在 slot1 发 5A 5B=E1(0)+E1(1)，linv2 角色被改）。
    // 映射规则：目标是 Bot/AI 槽时保留原值（房主给电脑换角走真实槽号）；
    // 其余情况按本地序号映射到发送者自己的真人槽，绝不改其他真人。
    val ownSlots = room?.slots?.indices?.filter { room.slots[it].humanClient === c }.orEmpty()
    val rawTarget = room?.slots?.getOrNull(rawSlotIdx)
    val slotIdx = when {
        room == null -> rawSlotIdx
        rawTarget?.occupant is SlotOccupant.ServerBot ||
            rawTarget?.occupant is SlotOccupant.ClientAi -> rawSlotIdx
        ownSlots.isNotEmpty() -> ownSlots.getOrNull(rawSlotIdx) ?: ownSlots.first()
        else -> rawSlotIdx
    }
    Logger.info(
        "[SelectBomberReq] user=${player?.charName} rawSlot=$rawSlotIdx -> slot=$slotIdx bomber=$bomberIdx ownSlots=$ownSlots"
    )
    // 只保存「自己的真人槽」的选角：旧逻辑只认 slot 0，加入房间坐在
    // 非 0 槽时选的超级角色不落库，下次建房就变回旧角色。房主给 AI/Bot
    // 槽换角（occupant 非本人）不写自己档案；不在房间（大厅选角）照常保存。
    val targetSlot = room?.slots?.getOrNull(slotIdx)
    val isOwnSlot = room == null || (targetSlot != null &&
        targetSlot.humanClient === c &&
        (player == null || targetSlot.humanUserId == player.userId))
    if (player != null && isOwnSlot && effectiveBomber in 0..31 && player.bomber != effectiveBomber) {
        PlayerService.selectBomber(player.userId, effectiveBomber)
    }
    room?.slots?.getOrNull(slotIdx)?.bomber = effectiveBomber

    // 自己的角色在客户端有两份存储：房间槽位头像（op 105 广播，他人靠它看到
    // 换角）与本机 CUDI 当前角色（op 20 第 12 栏，自己画面/名片/op 73 上报
    // 都从它取）。只发 op 105 时他人看到新角色、自己画面仍是旧角色，且之后
    // op 73 还会把旧值报回来洗档案。选自己槽时先给自己补 op 20（整包快照，
    // 必须带真实 Lucci/等级/战绩，见 UserDynamicInfo 注释），再广播 op 105；
    // 与 !char 命令的下发顺序一致。给 AI/Bot 槽换角不发（不是自己的 CUDI）。
    if (player != null && isOwnSlot && effectiveBomber in 0..31) {
        c.send(
            UserDynamicInfo(
                bomber = effectiveBomber,
                level = player.level,
                lucci = c.lucci,
                win = player.win,
                lose = player.lose,
                draw = player.draw,
            ),
        )
    }

    val pkt = SlotBomber(slotIdx, effectiveBomber)
    if (room != null && room.uniqueClients.any()) {
        room.BC(pkt)
    } else {
        c.send(pkt)
    }
}
