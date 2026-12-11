package bnbemu.handler.lobby

import bnbemu.netty.Decode1
import bnbemu.netty.DecodeCipherStr
import bnbemu.netty.PKTHandler
import bnbemu.packet.lobby.AutoJoinSessionResult
import org.tinylog.kotlin.Logger

/**
 * C→S op 82（旧名 AJoinSessionReq）：实为创建广场（Square）会话请求。
 *
 * REA 反编译确认（CA.exe EN v18，组包 0x5208fb / 0x5209da）：
 * payload Str(roomName) + Str(password) [+ E1(bool) + E1(type)]，
 * 广场建房对话框确认时发。回应 S→C op 82 格式已钉死
 * （见 AutoJoinSessionResult）。
 *
 * 本模拟器无广场会话系统：审计记录后回失败码 3（CantCreateRoom），
 * 清客户端等待锁、弹「无法创建房间」，不硬回成功进不存在的进场链。
 * 密码不落日志。
 */
val AJoinSessionReq = PKTHandler { c ->
    val roomName = if (readableBytes() >= 2) DecodeCipherStr else ""
    val passwordLen = if (readableBytes() >= 2) DecodeCipherStr.length else -1
    val flag = if (readableBytes() >= 1) Decode1 else -1
    val type = if (readableBytes() >= 1) Decode1 else -1
    Logger.info(
        "[Square] op82 创建广场会话 roomName='$roomName' 密码长=$passwordLen " +
            "flag=$flag type=$type 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（广场未实现，回 CantCreateRoom）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
    c send AutoJoinSessionResult(result = 3)
}
