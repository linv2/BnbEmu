package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.PKTHandler

/**
 * a1 低段补齐：物品锁段 op 50/51/52/53。
 * 背景与分档见 LowOpLoginHandlers.kt 文件头。
 * 锁密码/密保答案全部只记长度，严禁落明文。
 */

// op 50 ItemLockSetReq：设置物品锁密码+密保问答（组包 0x4a1ef7，语义已证实）。
// payload E1(疑锁类型) E2(密保问题索引) Str(锁密码) Str(密保答案)，两串顺序推测。
// S→C 回应读结果字节（0=成功 ItemLockSetOK）。
// ⚠ 有等待锁（this+0x568 置 1），不回应对话框会卡住；回应完整格式未钉死。
val ItemLockSetReq = PKTHandler { c ->
    auditLowOp(c, "ItemLockSet", 50, "设置物品锁(有等待锁)") {
        val type = if (readableBytes() >= 1) Decode1 else -1
        val question = if (readableBytes() >= 2) Decode2 else -1
        val pwLen = strLenOrNeg()
        val answerLen = strLenOrNeg()
        "type=$type question=$question pwLen=$pwLen answerLen=$answerLen"
    }
}

// op 51 ItemLockPasswordReq：物品锁密码验证类操作（组包 0x653f6a/0x65432a）。
// payload E1(action：0=删除物品锁，2=疑临时解锁) E1(疑物品分类) Str(密码)。
// 置信度高。
val ItemLockPasswordReq = PKTHandler { c ->
    auditLowOp(c, "ItemLockPassword", 51, "物品锁密码验证") {
        val action = if (readableBytes() >= 1) Decode1 else -1
        val category = if (readableBytes() >= 1) Decode1 else -1
        val pwLen = strLenOrNeg()
        "action=$action category=$category pwLen=$pwLen"
    }
}

// op 52 ChangeItemLockPasswordReq：修改物品锁密码（组包 0x6540b0 等两处）。
// payload E1(疑锁槽位) Str(新密码)。置信度高。
val ChangeItemLockPasswordReq = PKTHandler { c ->
    auditLowOp(c, "ChangeItemLockPassword", 52, "修改物品锁密码") {
        val slot = if (readableBytes() >= 1) Decode1 else -1
        val pwLen = strLenOrNeg()
        "slot=$slot pwLen=$pwLen"
    }
}

// op 53 FindItemLockPasswordReq：物品锁找回密码，提交密保答案
// （组包 0x48649a，语义与回应已证实）。
// payload E1 E2(疑密保问题id) Str(答案)；S→C op 53 回 E1 结果码
// （0=成功、8=答案错、9=异常失败）。
// ⚠ 有防重复提交锁，不回应对话框不关；真机出现时可按结果码格式补真实回应。
val FindItemLockPasswordReq = PKTHandler { c ->
    auditLowOp(c, "FindItemLockPassword", 53, "物品锁找回密码(有提交锁)") {
        val b = if (readableBytes() >= 1) Decode1 else -1
        val question = if (readableBytes() >= 2) Decode2 else -1
        val answerLen = strLenOrNeg()
        "b=$b question=$question answerLen=$answerLen"
    }
}
