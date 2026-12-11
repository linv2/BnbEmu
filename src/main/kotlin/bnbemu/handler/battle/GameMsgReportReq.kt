package bnbemu.handler.battle

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.PKTHandler
import org.tinylog.kotlin.Logger

/**
 * C→S op 142: 局内事件队列上报 (CGameMsgCache 按槽队列 flush)
 *
 * REA 静态分析确认组包/flush 路径 (CA.exe EN v18,
 * 结论 ~/workspace/rea/unknown-ops-findings.md):
 * - payload `E1(槽) E2(short) E1(int) E1(int)`。
 * - 真机样本一例：拾取道具后 216ms 发出，还原值 (0, 51, 1, 4)。
 * - 队列生产者与字段语义静态未钉死；不要按 S→C MovableBoxMove 结构解析。
 *
 * 处理：只记审计日志攒样本，不回包。样本够了再定语义与是否需要广播。
 */
val GameMsgReportReq = PKTHandler { c ->
    val slot = if (readableBytes() >= 1) Decode1 else -1
    val a = if (readableBytes() >= 2) Decode2 else -1
    val b = if (readableBytes() >= 1) Decode1 else -1
    val d = if (readableBytes() >= 1) Decode1 else -1
    Logger.info(
        "[GameMsg] op142 局内事件上报 slot=$slot a=$a b=$b d=$d " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}"
    )
}
