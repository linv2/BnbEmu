package bnbemu.handler.room

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler
import org.tinylog.kotlin.Logger

/**
 * C→S op 102 / 103 / 105 审计消费（REA 反编译确认，2026-12-11）。
 *
 * 名字是 opcode_recv.yaml 旧表沿袭，语义未经 EN v18 证实，保留名字
 * 只为避免与上游表分叉；S→C 同号包（102 准备结果 / 103 练习槽 AI /
 * 105 槽位角色）与这三包无关，无任何已证实的回应/广播格式。
 * - op 102（旧名 SetGameTypeNormalReq）：payload E1(a) E1(b)
 *   （组包 0x5de2d0，函数 0x5de182，虚表方法）。同函数还做头像上传并
 *   紧跟发 op 273，像舞台退出/角色流程收尾，无房主判断、无房间上下文，
 *   不像房间设置。a/b 语义未钉死，不改 Room 模式字段。
 * - op 103（旧名 SetGameTypeModReq）：payload E2(x) E4(y) E1(idx 0..3)
 *   （组包 0x503aae，4 选 1 UI 控件点击 0x503c8d）。形状与选图请求
 *   op 85 的 E2(theme) E4(map) 形似但未证；无房主检查证据。
 * - op 105（旧名 RespondToBanPlayerReq）：空体，且组包函数 0x4d7811
 *   在 EN v18 无任何调用者/虚表引用，是死代码（本 build 无投票踢人
 *   流程；现有踢人是 op 90 房主直踢）。若真机出现即推翻死代码结论，
 *   故记 WARN 抓住它。
 */
val SetGameTypeNormalReq = PKTHandler { c ->
    val a = if (readableBytes() >= 1) Decode1 else -1
    val b = if (readableBytes() >= 1) Decode1 else -1
    Logger.info(
        "[op102] 审计 a=$a b=$b stage=${c.stage} 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（语义未钉死，未改房间状态）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val SetGameTypeModReq = PKTHandler { c ->
    val x = if (readableBytes() >= 2) Decode2 else -1
    val y = if (readableBytes() >= 4) Decode4 else -1
    val idx = if (readableBytes() >= 1) Decode1 else -1
    Logger.info(
        "[op103] 审计 x=$x y=$y idx=$idx stage=${c.stage} 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（语义未钉死，未改房间状态）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val RespondToBanPlayerReq = PKTHandler { c ->
    Logger.warn(
        "[op105] 收到空体包 payload=${readableBytes()}B stage=${c.stage} " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}" +
            "（EN v18 静态分析为死代码，此日志即新证据）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}
