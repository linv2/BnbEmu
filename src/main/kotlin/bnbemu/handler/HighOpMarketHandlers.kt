package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：用户市场段 op 319-330，共 12 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 319 UnknownOp319Req：用户市场对象状态0时发送,疑市场进入/刷新（组包 0x62f63a）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两E1及语义未钉死。
val UnknownOp319Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp319", 319, "用户市场对象状态0时发送,疑市场进入/刷新") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 320 UnknownOp320Req：S→C op348确认对话框后回发两字符串（组包 0x4eeb50）。
// payload 前缀 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：两Str来源/含义未钉死。
val UnknownOp320Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp320", 320, "S→C op348确认对话框后回发两字符串") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 321 UnknownOp321Req：全局对象字段非零时发送,常跟随op314（组包 0x676e25）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E4含义与功能区未钉死。
val UnknownOp321Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp321", 321, "全局对象字段非零时发送,常跟随op314") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 322 UnknownOp322Req：使用某类物品后延迟1s发送,疑开箱/宝物后续请求（组包 0x654888）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：物品类型对应物、字段含义未钉死。
val UnknownOp322Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp322", 322, "使用某类物品后延迟1s发送,疑开箱/宝物后续请求") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 323 TournamentShopReq：锦标赛商店相关路径发送,疑进入/使用（组包 0x4fc85f）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两E1含义未钉死。
val TournamentShopReq = PKTHandler { c ->
    auditLowOp(c, "TournamentShop", 323, "锦标赛商店相关路径发送,疑进入/使用") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 324 UnknownOp324Req：与op319同一市场对象标志非零时发送,疑离开/刷新（组包 0x62f4e1）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1含义与语义未钉死。
val UnknownOp324Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp324", 324, "与op319同一市场对象标志非零时发送,疑离开/刷新") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 325 UserMarketItemListReq：按条件请求用户市场物品列表（组包 0x62decc）。
// payload 前缀 E1 E1 E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：字段(分类/页/排序)对应未钉死。
val UserMarketItemListReq = PKTHandler { c ->
    auditLowOp(c, "UserMarketItemList", 325, "按条件请求用户市场物品列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 2) Decode2 else -1
        val f3 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 f3=$f3 rest=${readableBytes()}"
    }
}

// op 326 UserMarketRegisterItemReq：输入价格确认后登记物品到用户市场出售（组包 0x632e33）。
// payload 前缀 E4 E4 E1 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：后两字段条件追加,触发条件与Str含义未钉死。
val UserMarketRegisterItemReq = PKTHandler { c ->
    auditLowOp(c, "UserMarketRegisterItem", 326, "输入价格确认后登记物品到用户市场出售") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        val s3Len = strLenOrNeg()
        "f0=$f0 f1=$f1 f2=$f2 s3Len=$s3Len rest=${readableBytes()}"
    }
}

// op 327 UserMarketStopSellingReq：确认后停止出售指定市场物品（组包 0x62c0af）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：E4为上架ID系推断。
val UserMarketStopSellingReq = PKTHandler { c ->
    auditLowOp(c, "UserMarketStopSelling", 327, "确认后停止出售指定市场物品") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 328 UserMarketItemListByNameReq：按名称请求用户市场物品列表（组包 0x62c1e1）。
// payload 前缀 S E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：Str是物品名/卖家名、E2/E1含义未钉死。
val UserMarketItemListByNameReq = PKTHandler { c ->
    auditLowOp(c, "UserMarketItemListByName", 328, "按名称请求用户市场物品列表") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "s0Len=$s0Len f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 329 UserMarketBuyReq：输入数量确认后购买市场物品（组包 0x62fc30）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E1为物品索引系推断。
val UserMarketBuyReq = PKTHandler { c ->
    auditLowOp(c, "UserMarketBuy", 329, "输入数量确认后购买市场物品") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 330 UserMarketBuyConfirmReq：余额检查通过后疑购买/出价确认（组包 0x635a14）。
// payload 前缀 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与op329分工、两E4含义未钉死。
val UserMarketBuyConfirmReq = PKTHandler { c ->
    auditLowOp(c, "UserMarketBuyConfirm", 330, "余额检查通过后疑购买/出价确认") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}
