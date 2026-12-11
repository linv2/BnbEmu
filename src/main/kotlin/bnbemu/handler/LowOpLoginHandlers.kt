package bnbemu.handler

import bnbemu.netty.ClientSocket
import bnbemu.netty.Decode1
import bnbemu.netty.Decode4
import bnbemu.netty.DecodeCipherStr
import bnbemu.netty.DecodeStr
import bnbemu.netty.PKTHandler
import io.netty.buffer.ByteBuf
import org.tinylog.kotlin.Logger

/**
 * a1 低段未覆盖 C→S opcode 补齐（REA 反编译定性，2026-12-11）。
 *
 * 背景：opcode 清单（~/workspace/rea/opcode-inventory.md）a1 类中 ≤130 的
 * 41 个包，opcode_recv.yaml 无名、服务端无 Handler。对照全部真机日志
 * （2026-12-11 白天登录/大厅/房间/局内）41 个全部从未出现，故本批全部
 * DEBUG 审计消费：将来真机触发时留下可读日志，而不是“找不到 Handler”。
 * 语义/回应格式未钉死的一律不猜回应（错格式会让客户端崩溃/不同步）；
 * 带客户端等待锁的（op 36/46/47/50/53/79）已在各注释标明，
 * 真机出现时优先补真实回应。密码/证件/E-Key 等敏感串只记长度不落明文。
 *
 * 本文件：登录/注册段 op 3/12/13/14/32/33/34/35/36/46/47/49。
 * 其余见 LowOpChatHandlers / LowOpItemLockHandlers / LowOpMiscHandlers。
 */

/** 审计消费统一骨架：容错解码出摘要串，DEBUG 落日志，跳过剩余字节。 */
internal fun ByteBuf.auditLowOp(
    c: ClientSocket,
    tag: String,
    op: Int,
    desc: String,
    decode: ByteBuf.() -> String
) {
    val total = readableBytes()
    val summary = runCatching { decode() }.getOrDefault("payload解析失败")
    Logger.debug(
        "[$tag] op$op $desc $summary total=${total}B " +
            "from=${c.ch.remoteAddress()} playerId=${c.playerId}（审计消费，未实现）"
    )
    if (readableBytes() > 0) skipBytes(readableBytes())
}

/** 容错读普通串长度（敏感串专用，不取明文）；字节不足返回 -1。 */
internal fun ByteBuf.strLenOrNeg(): Int = if (readableBytes() >= 2) DecodeStr.length else -1

// op 3 ConfirmIdReq：建角/注册对话框“确认 ID 是否可用”（组包 0x4cdda0/0x4cfa34）。
// 变体 A Str(ID) E1(0/1)，变体 B 只有 Str(ID)。E1 含义未钉死，S→C 回应包号未知；
// 真实逻辑须与建角流程（op 4/5/35/36）一并决策。置信度高。
val ConfirmIdReq = PKTHandler { c ->
    auditLowOp(c, "ConfirmId", 3, "确认ID可用") {
        val id = if (readableBytes() >= 2) DecodeStr else ""
        val flag = if (readableBytes() >= 1) Decode1 else -1
        "id='$id' flag=$flag"
    }
}

// op 12 DisconnectExistingReq：登录结果“已在别处登录”确认后请求断开既有连接
// （组包 0x61ef17/0x624962）。变体 A 逐角色发 Str(角色名)，变体 B 空包。置信度高。
val DisconnectExistingReq = PKTHandler { c ->
    auditLowOp(c, "DisconnectExisting", 12, "请求断开既有连接") {
        val name = if (readableBytes() >= 2) DecodeStr else ""
        "name='$name'"
    }
}

// op 13 SystemInfoReportReq：客户端系统信息上报（组包 0x509be2，已证实）。
// 成功 E1(1) Str(OS) Str(CPU) Str(内存KB) Str(DirectX) Str(显卡) E4(哈希) E4(耗时ms)；
// 采集失败只发 E1(0)。含机器指纹，只记标志与串长。
val SystemInfoReportReq = PKTHandler { c ->
    auditLowOp(c, "SystemInfo", 13, "系统信息上报") {
        val ok = if (readableBytes() >= 1) Decode1 else -1
        val lens = (1..5).map { strLenOrNeg() }
        val hash = if (readableBytes() >= 4) Decode4 else -1
        val ms = if (readableBytes() >= 4) Decode4 else -1
        "ok=$ok strLens=$lens hash=$hash costMs=$ms"
    }
}

// op 14 MoveToChannelReq：请求移动到频道（回频道选择），空包（组包 0x4eaaea 等三处）。
// 客户端发后不等回应先切频道舞台（stage 10），预期服务端推频道列表 op 11/13/12；
// 完整回应序列未钉死，真机出现时优先核对。置信度高。
val MoveToChannelReq = PKTHandler { c ->
    auditLowOp(c, "MoveToChannel", 14, "请求移动到频道") { "" }
}

// op 32 EKeyCodeSubmitReq：电子钥匙（E-Key/OTP）对话框提交（组包 0x61a07b）。
// 由 S→C op 40 挑战触发，服务端不下发则永不发送。
// payload E1(count) + count×(Str(E-Key码) E1 E4)。码为敏感串，只记长度。置信度高。
val EKeyCodeSubmitReq = PKTHandler { c ->
    auditLowOp(c, "EKey", 32, "E-Key码提交") {
        val count = if (readableBytes() >= 1) Decode1 else -1
        val items = mutableListOf<String>()
        var i = 0
        while (i < count && i < 16 && readableBytes() >= 2) {
            val codeLen = strLenOrNeg()
            val b = if (readableBytes() >= 1) Decode1 else -1
            val v = if (readableBytes() >= 4) Decode4 else -1
            items += "codeLen=$codeLen b=$b v=$v"
            i++
        }
        "count=$count items=$items"
    }
}

// op 33 EKeyCipherSubmitReq：E-Key 对话框 cipher 版提交（组包 0x61b997）。
// 由 S→C op 41 类型 0x400/0x401 触发。payload E1(count) E1(rand) +
// count×(CipherStr(角色名) CipherStr(疑账号ID) Str(E-Key码) E1)。
// 全部串只记长度，cipher 串不原样记录。置信度高。
val EKeyCipherSubmitReq = PKTHandler { c ->
    auditLowOp(c, "EKey", 33, "E-Key cipher提交") {
        val count = if (readableBytes() >= 1) Decode1 else -1
        val rand = if (readableBytes() >= 1) Decode1 else -1
        val items = mutableListOf<String>()
        var i = 0
        while (i < count && i < 16 && readableBytes() >= 2) {
            val nameLen = if (readableBytes() >= 2) DecodeCipherStr.length else -1
            val idLen = if (readableBytes() >= 2) DecodeCipherStr.length else -1
            val codeLen = strLenOrNeg()
            val b = if (readableBytes() >= 1) Decode1 else -1
            items += "nameLen=$nameLen idLen=$idLen codeLen=$codeLen b=$b"
            i++
        }
        "count=$count rand=$rand items=$items"
    }
}

// op 34 FindIdCheckReq：找回账号类对话框按 ID/PTID 查询（组包 0x4d4382/0x4d457e）。
// payload E1(0=ID/1=PTID) Str(ID)。语义推测，S→C 回应未知。
val FindIdCheckReq = PKTHandler { c ->
    auditLowOp(c, "FindId", 34, "按ID/PTID查询") {
        val type = if (readableBytes() >= 1) Decode1 else -1
        val id = if (readableBytes() >= 2) DecodeStr else ""
        "type=$type id='$id'"
    }
}

// op 35 NewUserRegisterFinalReq：注册最终提交（组包 0x4d46ac）。
// payload Str(ID) Str(密码) Str(PTID) Str Str E1(性别) Str Str，
// 由 S→C 回应 case 3 触发。密码/PTID 只记长度。置信度高。
val NewUserRegisterFinalReq = PKTHandler { c ->
    auditLowOp(c, "NewUserRegister", 35, "注册最终提交") {
        val id = if (readableBytes() >= 2) DecodeStr else ""
        val pwLen = strLenOrNeg()
        val ptidLen = strLenOrNeg()
        val s4Len = strLenOrNeg()
        val s5Len = strLenOrNeg()
        val gender = if (readableBytes() >= 1) Decode1 else -1
        val s6Len = strLenOrNeg()
        val s7Len = strLenOrNeg()
        "id='$id' pwLen=$pwLen ptidLen=$ptidLen s4Len=$s4Len s5Len=$s5Len " +
            "gender=$gender s6Len=$s6Len s7Len=$s7Len"
    }
}

// op 36 NewUserRegisterReq：注册第一步提交（组包 0x4d5234，按钮 0x1779）。
// payload Str(密码) Str(PTID) E1(性别)，ID 不在此包。
// ⚠ 有客户端等待锁（保护整数置 1 期待回应解锁），不回应对话框会卡住；
// 回应格式未钉死，真机出现时优先处理。密码/PTID 只记长度。置信度高。
val NewUserRegisterReq = PKTHandler { c ->
    auditLowOp(c, "NewUserRegister", 36, "注册第一步提交(有等待锁)") {
        val pwLen = strLenOrNeg()
        val ptidLen = strLenOrNeg()
        val gender = if (readableBytes() >= 1) Decode1 else -1
        "pwLen=$pwLen ptidLen=$ptidLen gender=$gender"
    }
}

// op 46 FindPasswordReq：找回密码提交（组包 0x4cca9b），payload Str Str Str，
// 中间串特定条件下先 cipher 变换再 EncodeStr（疑密码/证件号），三串只记长度。
// ⚠ 有等待锁（保护整数置 1），不回应对话框会卡住。置信度高。
val FindPasswordReq = PKTHandler { c ->
    auditLowOp(c, "FindPassword", 46, "找回密码提交(有等待锁)") {
        val lens = (1..3).map { strLenOrNeg() }
        "strLens=$lens"
    }
}

// op 47 CheckSsnReq：实名+证件号（SSN）校验请求（组包 0x4cb917，已证实）。
// payload Str(实名) Str(证件号)，只记长度。
// ⚠ 有节流锁+超时提示（ErrorCheckSSN/TimeOut），不回应会走超时分支。
val CheckSsnReq = PKTHandler { c ->
    auditLowOp(c, "CheckSsn", 47, "实名证件校验(有节流锁)") {
        val nameLen = strLenOrNeg()
        val serialLen = strLenOrNeg()
        "nameLen=$nameLen serialLen=$serialLen"
    }
}

// op 49 ContractAgreeReq：同意服务条款通知，空包（组包 0x61ed90）。
// 登录成功后条款对话框点同意才发，紧接着发 op 11 进频道。置信度高。
val ContractAgreeReq = PKTHandler { c ->
    auditLowOp(c, "ContractAgree", 49, "同意服务条款") { "" }
}
