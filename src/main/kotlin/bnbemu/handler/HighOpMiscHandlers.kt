package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：杂项段 op 354-400，共 19 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 355 UnknownOp355Req：S→C op341触发后上报配置标志映射代码值（组包 0x4f8a54）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：代码值语义、0x6ce042发送变体未钉死。
val UnknownOp355Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp355", 355, "S→C op341触发后上报配置标志映射代码值") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 356 UnknownOp356Req：S→C op344触发后上报防篡改混淆整数（组包 0x4f9c59）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：整数代表什么未钉死,敏感只记有无。
val UnknownOp356Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp356", 356, "S→C op344触发后上报防篡改混淆整数") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0Present=${f0 >= 0} rest=${readableBytes()}"
    }
}

// op 360 UnknownOp360Req：S→C op346数据外部校验失败时回送校验数据（组包 0x502ae1）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：后随Buffer长度/内容、E4含义未钉死,敏感。
val UnknownOp360Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp360", 360, "S→C op346数据外部校验失败时回送校验数据") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 361 StringCommandReq：通用字符串命令(聊天未知命令/管理员命令等)（组包 0x4a3519/0x4ef300/0x5cf743）。
// payload 前缀 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：命令集全貌未钉死,含管理员命令敏感只记长度。
val StringCommandReq = PKTHandler { c ->
    auditLowOp(c, "StringCommand", 361, "通用字符串命令(聊天未知命令/管理员命令等)") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 362 UnknownOp362Req：S→C op78处理中配置开启时附带空包（组包 0x4f800e）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与S→C同号关系未钉死。
val UnknownOp362Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp362", 362, "S→C op78处理中配置开启时附带空包") {
        "rest=${readableBytes()}"
    }
}

// op 375 UseItemType39Req：使用'类(0x27)物品分支0发送（组包 0x654888）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E4恒0语义未钉死。
val UseItemType39Req = PKTHandler { c ->
    auditLowOp(c, "UseItemType39", 375, "使用'类(0x27)物品分支0发送") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 381 UseItemType39AltReq：使用'类物品分支2发送（组包 0x654888）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E4恒2语义未钉死。
val UseItemType39AltReq = PKTHandler { c ->
    auditLowOp(c, "UseItemType39Alt", 381, "使用'类物品分支2发送") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 382 UnknownOp382Req：上传三类ID列表(后随逗号拼接Str分块)（组包 0x448996/0x448b05/0x448c57）。
// payload 前缀 E1 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：三类列表是什么、E4参数未钉死,审计只解前缀。
val UnknownOp382Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp382", 382, "上传三类ID列表(后随逗号拼接Str分块)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 383 DualLoginPinReq：登录阶段弹窗提交3个两位数（组包 0x61df10）。
// payload 前缀 E1 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：是否校验码未钉死,敏感只记有无。
val DualLoginPinReq = PKTHandler { c ->
    auditLowOp(c, "DualLoginPin", 383, "登录阶段弹窗提交3个两位数") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "f0Present=${f0 >= 0} f1Present=${f1 >= 0} f2Present=${f2 >= 0} rest=${readableBytes()}"
    }
}

// op 384 DualLoginPin2Req：两组标志+3个两位数提交（组包 0x61e08d）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两组对应1P/2P仅推测,敏感,审计只解前缀。
val DualLoginPin2Req = PKTHandler { c ->
    auditLowOp(c, "DualLoginPin2", 384, "两组标志+3个两位数提交") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 385 DualLoginSubmitReq：两组标志+字符串提交(疑账号/密码)（组包 0x61f738）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：Str是ID还是密码未钉死,敏感,审计只解前缀。
val DualLoginSubmitReq = PKTHandler { c ->
    auditLowOp(c, "DualLoginSubmit", 385, "两组标志+字符串提交(疑账号/密码)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 391 UnknownOp391Req：列表UI选中条目首次发送（组包 0x4b1ced）。
// payload 前缀 S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：列表类型与E4含义未钉死。
val UnknownOp391Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp391", 391, "列表UI选中条目首次发送(有等待锁)") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 rest=${readableBytes()}"
    }
}

// op 392 UnknownOp392Req：UI切换时发送E2值（组包 0x48ca60/0x49c40f）。
// payload 前缀 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E2语义未钉死。
val UnknownOp392Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp392", 392, "UI切换时发送E2值") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 394 UnknownOp394Req：参数有效时发送空包（组包 0x4f8c47）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：语义未钉死。
val UnknownOp394Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp394", 394, "参数有效时发送空包") {
        "rest=${readableBytes()}"
    }
}

// op 395 UnknownOp395Req：UI命令8000-8066映射发送（组包 0x6cf2da）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：命令区功能(表情/动作?)未钉死。
val UnknownOp395Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp395", 395, "UI命令8000-8066映射发送") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 397 UnknownOp397Req：两处以0/1发送(stage相关)（组包 0x5019ca/0x6b02f5）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：0/1语义未钉死。
val UnknownOp397Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp397", 397, "两处以0/1发送(stage相关)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 398 UnknownOp398Req：UI初始化末尾发送（组包 0x676e73）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E4语义未钉死。
val UnknownOp398Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp398", 398, "UI初始化末尾发送") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 399 UseLevelUpTreasureReq：使用升级宝物类物品（组包 0x654888）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：参数来源未钉死。
val UseLevelUpTreasureReq = PKTHandler { c ->
    auditLowOp(c, "UseLevelUpTreasure", 399, "使用升级宝物类物品") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 400 TradeSubmitReq：交易UI命令6000提交两字符串（组包 0x5e19ad）。
// payload 前缀 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两Str内容未钉死,敏感只记长度。
val TradeSubmitReq = PKTHandler { c ->
    auditLowOp(c, "TradeSubmit", 400, "交易UI命令6000提交两字符串") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len rest=${readableBytes()}"
    }
}
