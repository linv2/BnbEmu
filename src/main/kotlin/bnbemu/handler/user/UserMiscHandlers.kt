package bnbemu.handler.user

import bnbemu.netty.ClientSocket
import bnbemu.netty.Decode1
import bnbemu.netty.DecodeCipherStr
import bnbemu.netty.PKTHandler
import bnbemu.packet.EN_CHANNELS
import bnbemu.packet.user.PRESENCE_IN_CHANNEL
import bnbemu.packet.user.PRESENCE_NO_ROOM
import bnbemu.packet.user.PRESENCE_NOT_LOGGED_IN
import bnbemu.packet.user.UserLocationResult
import bnbemu.service.PlayerService
import org.tinylog.kotlin.Logger

/**
 * C→S op 65 / 68 / 70（REA 反编译确认，2026-12-11）。
 * 名字是 opcode_recv.yaml 旧表沿袭，与 EN v18 实际语义不符，保留名字
 * 只为避免与上游表分叉；真实语义：
 *
 * - op 65（旧名 MyInfoReq）：实为 MyPage 提交修改个人资料
 *   （组包 0x5e2e63，函数 0x5e2d5b）。payload：
 *   E1 Str Str E1 Str E1 Str Str E1（字段含生日/情侣宣言/名字/签名一类，
 *   与 UI 控件对应关系未钉死）。发完本地关窗，无等待锁、不期待回应。
 *   审计消费：只记 E1 值与串长，不把字符串写进档案（映射未证）。
 * - op 68（旧名 UserInfoDetailReq）：实为按名字查用户位置/状态
 *   （5 个组包点结构一致：Str(targetName)）。回应 S→C op 74 格式已钉死
 *   （见 UserLocationResult），且必须回应——不回则客户端等待标志永不清，
 *   之后每次点查只弹 WaitPlease。真实逻辑实现于下。
 * - op 70（旧名 GuildInfoReq）：实为向对方发起需确认的请求
 *   （疑交易邀请，AskExWaitPlease 文案；组包 0x4e8cf6 等 6 站点），
 *   payload E1(type 0/1/2) + Str(targetName)。回应处理函数 0x4ec7f8
 *   的 S→C opcode 号未钉死，服务端也无交易转发系统：审计消费，
 *   不编造回应（客户端会停在等待对话框，属已知风险）。
 */
val MyInfoReq = PKTHandler { c ->
    val e1s = mutableListOf<Int>()
    val strLens = mutableListOf<Int>()
    // E1 Str Str E1 Str E1 Str Str E1
    if (readableBytes() >= 1) e1s += Decode1
    repeat(2) { if (readableBytes() >= 2) strLens += DecodeCipherStr.length }
    if (readableBytes() >= 1) e1s += Decode1
    if (readableBytes() >= 2) strLens += DecodeCipherStr.length
    if (readableBytes() >= 1) e1s += Decode1
    repeat(2) { if (readableBytes() >= 2) strLens += DecodeCipherStr.length }
    if (readableBytes() >= 1) e1s += Decode1
    Logger.info(
        "[MyInfo] op65 提交修改个人资料 e1=$e1s 串长=$strLens 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（审计消费，字段映射未钉死，未落档案）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val UserInfoDetailReq = PKTHandler { c ->
    val targetName = if (readableBytes() >= 2) DecodeCipherStr else ""
    if (readableBytes() > 0) skipBytes(readableBytes())
    val profile = targetName.takeIf { it.isNotBlank() }
        ?.let { PlayerService.findByCharName(it) }
    if (profile == null) {
        Logger.debug("[UserLocation] op68 查无此人 name='$targetName' by playerId=${c.playerId}")
        c send UserLocationResult(found = false)
        return@PKTHandler
    }
    val targetSocket = ClientSocket.connectedClients()
        .firstOrNull { it.playerId == profile.userId }
    val room = targetSocket?.room
    Logger.debug(
        "[UserLocation] op68 name='${profile.charName}' online=${targetSocket != null} " +
            "room=${room?.sessionId} by playerId=${c.playerId}"
    )
    c send UserLocationResult(
        found = true,
        name = profile.charName,
        presenceState = if (targetSocket != null) PRESENCE_IN_CHANNEL else PRESENCE_NOT_LOGGED_IN,
        userId = profile.userId,
        channelName = EN_CHANNELS.first().name,
        roomIndex = room?.sessionId ?: PRESENCE_NO_ROOM,
        roomName = room?.name ?: "",
    )
}

val GuildInfoReq = PKTHandler { c ->
    val type = if (readableBytes() >= 1) Decode1 else -1
    val targetName = if (readableBytes() >= 2) DecodeCipherStr else ""
    Logger.info(
        "[AskExchange] op70 向对方发起请求 type=$type target='$targetName' " +
            "剩余=${readableBytes()}B from=${c.ch.remoteAddress()} playerId=${c.playerId}" +
            "（审计消费，回应 op 号未钉死，未转发）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}
