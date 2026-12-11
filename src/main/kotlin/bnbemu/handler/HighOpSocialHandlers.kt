package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：情侣/短信/MyPage段 op 287-305，共 12 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 287 FxItemListSyncReq：上传特效物品列表同步(后随数量×条目)（组包 0x5cf743）。
// payload 前缀 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：每项8×E4 E1 E1 Str Str字段含义未钉死;审计只解前缀。
val FxItemListSyncReq = PKTHandler { c ->
    auditLowOp(c, "FxItemListSync", 287, "上传特效物品列表同步(后随数量×条目)") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 289 CoupleInfoReq：MyPage页签按名字查情侣/伙伴信息（组包 0x5d71b6）。
// payload 前缀 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：页签身份未钉死。
val CoupleInfoReq = PKTHandler { c ->
    auditLowOp(c, "CoupleInfo", 289, "MyPage页签按名字查情侣/伙伴信息") {
        val s0Len = strLenOrNeg()
        "s0Len=$s0Len rest=${readableBytes()}"
    }
}

// op 291 ModifyInfoExtraReq：修改资料后补发某变更字段（组包 0x5e2d5b）。
// payload 前缀 E1 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：字段具体哪项未钉死;串敏感只记长度。
val ModifyInfoExtraReq = PKTHandler { c ->
    auditLowOp(c, "ModifyInfoExtra", 291, "修改资料后补发某变更字段") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val s1Len = strLenOrNeg()
        "f0=$f0 s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 292 CoupleInfoReq2：同op289批次追加的第二查询（组包 0x5d71b6）。
// payload 前缀 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与op289分工未钉死。
val CoupleInfoReq2 = PKTHandler { c ->
    auditLowOp(c, "CoupleInfoReq2", 292, "同op289批次追加的第二查询") {
        val s0Len = strLenOrNeg()
        "s0Len=$s0Len rest=${readableBytes()}"
    }
}

// op 295 UnknownOp295Req：进频道初始化条件发送(配置0x15且角色类型7-10)（组包 0x4e02ac）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：语义未钉死。
val UnknownOp295Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp295", 295, "进频道初始化条件发送(配置0x15且角色类型7-10)") {
        "rest=${readableBytes()}"
    }
}

// op 296 SendSmsReq：发送站内短信/留言（组包 0x4b18a5）。
// payload 前缀 S S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：无。未钉死点：第一串身份未钉死;正文敏感只记长度。
val SendSmsReq = PKTHandler { c ->
    auditLowOp(c, "SendSms", 296, "发送站内短信/留言") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len s2Len=$s2Len rest=${readableBytes()}"
    }
}

// op 298 DeleteSmsReq：删除选中的一条站内留言（组包 0x4b056a）。
// payload 前缀 S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：Str身份未钉死。
val DeleteSmsReq = PKTHandler { c ->
    auditLowOp(c, "DeleteSms", 298, "删除选中的一条站内留言") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 rest=${readableBytes()}"
    }
}

// op 299 DeleteAllSmsReq：删除全部站内留言（组包 0x4afd84）。
// payload 前缀 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：Str身份未钉死。
val DeleteAllSmsReq = PKTHandler { c ->
    auditLowOp(c, "DeleteAllSms", 299, "删除全部站内留言") {
        val s0Len = strLenOrNeg()
        "s0Len=$s0Len rest=${readableBytes()}"
    }
}

// op 300 UnknownOp300Req：进频道初始化条件发送(配置0x15且槽位类型7-10)（组包 0x51233e）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：语义未钉死。
val UnknownOp300Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp300", 300, "进频道初始化条件发送(配置0x15且槽位类型7-10)") {
        "rest=${readableBytes()}"
    }
}

// op 303 CoupleProposeReq：对话框提交疑情侣求婚/好友申请（组包 0x69a57b）。
// payload 前缀 E1 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：无。未钉死点：情侣还是好友、第三串含义未钉死。
val CoupleProposeReq = PKTHandler { c ->
    auditLowOp(c, "CouplePropose", 303, "对话框提交疑情侣求婚/好友申请") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        "f0=$f0 s1Len=$s1Len s2Len=$s2Len rest=${readableBytes()}"
    }
}

// op 304 CoupleInviteReplyReq：回应情侣/好友邀请（组包 0x69a298）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：邀请类型与标志取值未钉死。
val CoupleInviteReplyReq = PKTHandler { c ->
    auditLowOp(c, "CoupleInviteReply", 304, "回应情侣/好友邀请") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 305 LeaveCoupleReq：解除情侣关系（组包 0x69aba1）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：E1是玩家索引还是槽位未钉死。
val LeaveCoupleReq = PKTHandler { c ->
    auditLowOp(c, "LeaveCouple", 305, "解除情侣关系") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}
