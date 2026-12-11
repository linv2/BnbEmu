package bnbemu.handler.battle

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.PKTHandler
import io.netty.buffer.ByteBufUtil
import org.tinylog.kotlin.Logger

/**
 * C→S op 158–162 审计消费（REA 反编译确认，2026-12-11）。
 *
 * 名字是 opcode_recv.yaml 旧表（TW/CN）遗留，EN v18 实际语义不同，
 * 保留名字只为避免与上游表分叉；真实语义：
 * - op 158（旧名 CreateObjReq）：房间准备阶段空包请求（组包 0x51b9de，
 *   配置项 43 门控，发送后置等待锁=3 由 S→C op 111 清除，与点开始同级；
 *   具体按钮/配置含义未钉死）。S→C 158 是地图幽灵刷出，与它无关，
 *   绝不能回显。风险：真触发时审计消费会让房间 UI 等 op 111 卡住，
 *   但证据不足以猜着回 StartGame 链。
 * - op 159（旧名 DestroyObjReq）：对 S→C 278 的对象坐标应答
 *   E1(a) E1(b) E2(x) E2(y)（组包 0x54aa60，分发器 0x55a4d8 case 278）。
 *   服务端从不发 S278 就不会收到它。S→C 159 是 BomberDie，无关勿回显。
 * - op 160（旧名 EatBulaReq）：实为 Wriggle（怪物争霸）控制
 *   E2(cmd) + 按命令尾字段：cmd5 位置上报 E1(slot) E2(id) E2(x) E2(y)；
 *   cmd7 创建结果 E1(slot) E2(id) E1(success)；cmd11 字段未钉死。
 *   真实广播须变换经 S→C 284 且依赖整套 Wriggle 回合机器，
 *   单独转发无意义，待 Wriggle 模式立项移植（PopTag 有字段级蓝本）。
 * - op 161（旧名 TakeHouseReq）：实为 Wriggle 怪物个体动作
 *   E2(id) E2(action) + 按 action 尾字段（13 个组包点）。
 *   真实广播变换经 S→C 151（action 11 须变换为死亡 3，绝不原样回显），
 *   同 op 160 待整链立项。S→C 161 是 Bula 连击计数，无关勿回显。
 * - op 162（旧名 ShobuariReq）：AI 对战吃道具（S→C 143 处理 0x5973c4）
 *   后条件满足时回发 E1(slot) E2(gridX) E2(gridY)。S→C 162 是复活类包，
 *   格式与 C162 对不上、官方变换未知，勿猜广播。
 */
val CreateObjReq = PKTHandler { c ->
    Logger.info(
        "[op158] 房间阶段空包请求 payload=${readableBytes()}B stage=${c.stage} " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}" +
            "（审计消费；客户端在等 S111，语义未钉死未回应）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val DestroyObjReq = PKTHandler { c ->
    val a = if (readableBytes() >= 1) Decode1 else -1
    val b = if (readableBytes() >= 1) Decode1 else -1
    val x = if (readableBytes() >= 2) Decode2 else -1
    val y = if (readableBytes() >= 2) Decode2 else -1
    Logger.info(
        "[op159] 对象坐标应答 a=$a b=$b x=$x y=$y 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（审计消费）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val EatBulaReq = PKTHandler { c ->
    val cmd = if (readableBytes() >= 2) Decode2 else -1
    val detail = when (cmd) {
        5 -> {
            val slot = if (readableBytes() >= 1) Decode1 else -1
            val id = if (readableBytes() >= 2) Decode2 else -1
            val x = if (readableBytes() >= 2) Decode2 else -1
            val y = if (readableBytes() >= 2) Decode2 else -1
            "位置上报 slot=$slot id=$id x=$x y=$y"
        }
        7 -> {
            val slot = if (readableBytes() >= 1) Decode1 else -1
            val id = if (readableBytes() >= 2) Decode2 else -1
            val success = if (readableBytes() >= 1) Decode1 else -1
            "创建结果 slot=$slot id=$id success=$success"
        }
        else -> {
            val hex = if (readableBytes() > 0)
                ByteBufUtil.hexDump(this, readerIndex(), readableBytes())
                    .chunked(2).joinToString(" ")
            else ""
            "未钉死命令 尾字节=$hex"
        }
    }
    Logger.info(
        "[Wriggle] op160 控制 cmd=$cmd $detail 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（审计消费，Wriggle 未立项）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val TakeHouseReq = PKTHandler { c ->
    val id = if (readableBytes() >= 2) Decode2 else -1
    val action = if (readableBytes() >= 2) Decode2 else -1
    Logger.info(
        "[Wriggle] op161 怪物动作 id=$id action=$action 尾长=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（审计消费，Wriggle 未立项）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

val ShobuariReq = PKTHandler { c ->
    val slot = if (readableBytes() >= 1) Decode1 else -1
    val gridX = if (readableBytes() >= 2) Decode2 else -1
    val gridY = if (readableBytes() >= 2) Decode2 else -1
    Logger.info(
        "[op162] AI 对战吃道具上报 slot=$slot grid=($gridX,$gridY) 剩余=${readableBytes()}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（审计消费，变换未钉死）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}
