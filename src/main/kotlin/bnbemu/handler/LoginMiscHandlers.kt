package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.DecodeCipherStr
import bnbemu.netty.PKTHandler
import org.tinylog.kotlin.Logger

/**
 * C→S op 4 / 5 / 8 / 30 审计消费（REA 反编译确认，2026-12-11）。
 *
 * 名字是 opcode_recv.yaml 旧表沿袭，与 EN v18 实际语义不符，保留名字只为
 * 避免与上游表分叉；真实语义：
 * - op 4（旧名 NewUserConfirmId）：新建角色/账号提交。真正的“确认 ID 可用”
 *   是 C→S op 3（不在本批）。两种 payload 形状：
 *   A 建角对话框（0x4cdde8，组包 0x4ce178）：Str(ID1) E1(sel1) Str(ID2) E1(sel2)；
 *   B 注册对话框（0x4cfb14，组包 0x4cfdf0）：Str(ID) Str(密码) Str Str Str E1。
 *   当前登录流程恒回成功、自动建号，建角对话框打不开，真机从未出现。
 *   真实逻辑须与“结果码 4 触发建角 + op 3 ConfirmId”一并决策，本批只审计，
 *   密码绝不落日志。
 * - op 5（旧名 NewUser）：同上建角提交的特性变体（掩码 bit 0x04 开才发，
 *   EN 默认走 op 4）：E1(模式 0/1/2) + 1~2 组 (Str(ID) Str(账号标识) E1(sel))。
 * - op 8 CrashInfo：单个 Str(崩溃文件全文，可达 25KB)，登录后/进频道时
 *   客户端读 %WINDIR% 下崩溃日志上报后删文件（组包 0x6899b8 / 0x6c4a05）。
 *   不期待回应；只记字节数，内容不落日志。
 * - op 30（旧名 SystemMsg）：NexonClub 对话框 ID/密码提交
 *   Str(ID) Str(密码)（组包 0x492e7d）。S→C op 30 活动列表与它无关，
 *   不要拿来当回应；密码不落日志。
 */
val NewUserConfirmId = PKTHandler { c ->
    val total = readableBytes()
    markReaderIndex()
    val id1 = if (readableBytes() >= 2) DecodeCipherStr else ""
    val sel1 = if (readableBytes() >= 1) Decode1 else -1
    val id2 = if (readableBytes() >= 2) DecodeCipherStr else ""
    val sel2 = if (readableBytes() >= 1) Decode1 else -1
    if (readableBytes() == 0 && total > 0) {
        Logger.info(
            "[NewUser] op4 建角提交(形状A) id1='$id1' sel1=$sel1 id2='$id2' sel2=$sel2 " +
                "from=${c.ch.remoteAddress()}（审计消费，未实现建角）"
        )
    } else {
        resetReaderIndex()
        val id = if (readableBytes() >= 2) DecodeCipherStr else ""
        // 形状 B 第二串是密码：只跳过不记录。其余串只记长度。
        val restLens = mutableListOf<Int>()
        repeat(4) {
            if (readableBytes() >= 2) restLens += DecodeCipherStr.length
        }
        val tail = if (readableBytes() >= 1) Decode1 else -1
        Logger.info(
            "[NewUser] op4 注册提交(形状B) id='$id' 其余串长=$restLens tail=$tail " +
                "剩余=${readableBytes()}B from=${c.ch.remoteAddress()}（审计消费，未实现注册）"
        )
    }
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val NewUser = PKTHandler { c ->
    val mode = if (readableBytes() >= 1) Decode1 else -1
    val groups = if (mode == 2) 2 else 1
    val parts = mutableListOf<String>()
    repeat(groups) {
        val id = if (readableBytes() >= 2) DecodeCipherStr else ""
        val account = if (readableBytes() >= 2) DecodeCipherStr else ""
        val sel = if (readableBytes() >= 1) Decode1 else -1
        parts += "id='$id' account='$account' sel=$sel"
    }
    Logger.info(
        "[NewUser] op5 建角提交(特性变体) mode=$mode ${parts.joinToString(" | ")} " +
            "剩余=${readableBytes()}B from=${c.ch.remoteAddress()}（审计消费，未实现建角）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val CrashInfo = PKTHandler { c ->
    Logger.info(
        "[CrashInfo] op8 客户端崩溃日志上报 payload=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（内容不落日志）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val SystemMsg = PKTHandler { c ->
    val id = if (readableBytes() >= 2) DecodeCipherStr else ""
    Logger.info(
        "[NexonClub] op30 ID/密码提交 id='$id' 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()}（审计消费，密码不落日志，不回包）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}
