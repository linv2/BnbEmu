package bnbemu.handler.battle

import bnbemu.netty.Decode1
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler
import org.tinylog.kotlin.Logger

/**
 * C→S op 150 / op 148: 局内 P2P 对端连接求助包（一级 / 二级升级）
 *
 * REA 静态分析确认 (CA.exe EN v18, 结论 ~/workspace/rea/unknown-ops-findings.md):
 * - 对端状态机 `0x6E3491` 在局内 UDP 对端连接 6001ms 未建立时，
 *   客户端经 TCP 发 op 150 求助，payload 只有 `E1(槽位)`（组包 `0x64F894`）。
 * - 再等 6 秒仍未建立，发 op 148 二级升级，payload
 *   `E1(槽位) E4(毫秒时间戳) E1(10)`。op 148 旧名 DropObstacleReq 是误命名，
 *   与障碍物无关。
 * - 真机时序吻合：双人局开局后恒 +6.4s 发 op 150、+12s 发 op 148；
 *   1 真人 + Bot 局不发（Bot 对端由服务端探测应答，连接能建立）。
 *   2026-12-11 移动中继修复后未再观察到——它是对端 UDP 不通的现成探针。
 *
 * 处理：只记审计日志，不回包。官方服务器可能转发 S→C op 125 给对端
 * （分发器 case 0x7D 处理与发送后本地标记对称，高置信推测），
 * 待真机再现时确认后再决定是否实现转发。
 */
val PeerConnectHelpReq = PKTHandler { c ->
    val slot = if (readableBytes() >= 1) Decode1 else -1
    Logger.info(
        "[PeerHelp] op150 一级求助 slot=$slot from=${c.ch.remoteAddress()} " +
            "playerId=${c.playerId}（局内对端 UDP 6s 未建立）"
    )
}

val PeerConnectHelpReq2 = PKTHandler { c ->
    val slot = if (readableBytes() >= 1) Decode1 else -1
    val ts = if (readableBytes() >= 4) Decode4 else -1
    val tail = if (readableBytes() >= 1) Decode1 else -1
    Logger.info(
        "[PeerHelp] op148 二级求助 slot=$slot ts=$ts tail=$tail " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}" +
            "（局内对端 UDP 12s 未建立）"
    )
}
