package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.PKTHandler
import org.tinylog.kotlin.Logger

/**
 * C→S op 363: 交易/交换 UI 命令包
 *
 * REA 静态分析确认组包点 (CA.exe EN v18, UI 分发 `0x5EA3FD`,
 * 结论 ~/workspace/rea/unknown-ops-findings.md):
 * - payload `E1(标志 0/1) + EncodeStr(字符串)`，同函数有 "SureToAskExchange"。
 * - 真机样本一例：回房后用户操作时发出，字符串为空。
 * - 具体业务含义（发起交换/确认/取消）未钉死。
 *
 * 处理：静默消费只记 debug 日志。等实现交易市场时再补业务逻辑。
 */
val ExchangeCmdReq = PKTHandler { c ->
    val flag = if (readableBytes() >= 1) Decode1 else -1
    // 字符串编码（普通 DecodeStr 还是 cipher 变体）未核实，只记字节数不解码，
    // 免得审计日志出现乱码误导判断；真机样本为空串（E1(0)+E2(0)）。
    Logger.debug(
        "[ExchangeCmd] op363 交易 UI 命令 flag=$flag strBytes=${readableBytes()} " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}"
    )
}
