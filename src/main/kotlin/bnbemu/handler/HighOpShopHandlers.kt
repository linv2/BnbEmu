package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：商城/物品/篮子段 op 266-314，共 20 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 266 ToggleStateReq：开关类请求(0/1)（组包 0x50567c/0x5cdc06/0x6634c7）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：开关对象未钉死,疑物品相关;68d9fa发送疑带等待未证实。
val ToggleStateReq = PKTHandler { c ->
    auditLowOp(c, "ToggleState", 266, "开关类请求(0/1)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 268 UnknownOp268Req：两道校验后上报单个四字节值（组包 0x663403）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E4语义疑物品唯一ID未钉死;68d9fa疑带等待未证实。
val UnknownOp268Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp268", 268, "两道校验后上报单个四字节值") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 269 DeleteItemReq：确认删除物品请求（组包 0x6543ac）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：后随条件敏感串(疑物品锁/二级密码)及尾E4,审计只解前缀;68d9fa疑带等待未证实。
val DeleteItemReq = PKTHandler { c ->
    auditLowOp(c, "DeleteItem", 269, "确认删除物品请求") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 270 UnknownOp270Req：对指定物品执行某操作疑使用/装备（组包 0x653cc2）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：操作语义未钉死;68d9fa疑带等待未证实。
val UnknownOp270Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp270", 270, "对指定物品执行某操作疑使用/装备") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 271 UnknownOp271Req：分两组上报四字节值对列表（组包 0x6765c8）。
// payload 前缀 E1 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：值对语义与分组含义未钉死,审计只解前缀。
val UnknownOp271Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp271", 271, "分两组上报四字节值对列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 275 UnknownOp275Req：上报24槽数组有效条目(id,字符串)列表（组包 0x4c1893）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：首E1、条目类型与字符串含义未钉死,审计只解前缀。
val UnknownOp275Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp275", 275, "上报24槽数组有效条目(id,字符串)列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 279 PresentItemReq：赠送商品给他人（组包 0x5c2312/0x66b4ed/0x6a85a4）。
// payload 前缀 E4 S S S E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：第三串疑物品锁密码(敏感,条件追加)、尾E1及68d9fa尾部未钉死。
val PresentItemReq = PKTHandler { c ->
    auditLowOp(c, "PresentItem", 279, "赠送商品给他人(有等待锁)") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        val s3Len = strLenOrNeg()
        val f4 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 s1Len=$s1Len s2Len=$s2Len s3Len=$s3Len f4=$f4 rest=${readableBytes()}"
    }
}

// op 280 CouponRedeemReq：兑换/赠送优惠券（组包 0x4c470e/0x4c8037）。
// payload 前缀 S S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：券码(敏感)拼接格式、68d9fa尾部未钉死。
val CouponRedeemReq = PKTHandler { c ->
    auditLowOp(c, "CouponRedeem", 280, "兑换/赠送优惠券(有等待锁)") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len s2Len=$s2Len rest=${readableBytes()}"
    }
}

// op 282 ExtendItemPeriodReq：限时物品续期/修理（组包 0x6676e5）。
// payload 前缀 E4 E4 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：第二E4含义、续期还是修理、条件密码串(敏感)未钉死。
val ExtendItemPeriodReq = PKTHandler { c ->
    auditLowOp(c, "ExtendItemPeriod", 282, "限时物品续期/修理") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val s2Len = strLenOrNeg()
        "f0=$f0 f1=$f1 s2Len=$s2Len rest=${readableBytes()}"
    }
}

// op 283 NexonIdBindReq：NexonClub对话框提交ID/密码绑定（组包 0x4fe671）。
// payload 前缀 E1 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E1枚举、与op30分工未钉死;密码串敏感(cipher变体疑)。
val NexonIdBindReq = PKTHandler { c ->
    auditLowOp(c, "NexonIdBind", 283, "NexonClub对话框提交ID/密码绑定") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        "f0=$f0 s1Len=$s1Len s2Len=$s2Len rest=${readableBytes()}"
    }
}

// op 284 StopRollingAniReq：点击停止动画按钮请求停转（组包 0x697823）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：所属玩法(扭蛋/篮子)、68d9fa尾部未钉死。
val StopRollingAniReq = PKTHandler { c ->
    auditLowOp(c, "StopRollingAni", 284, "点击停止动画按钮请求停转") {
        "rest=${readableBytes()}"
    }
}

// op 285 UnknownOp285Req：点击4槽列表物品确认后发送,疑领取槽位物品（组包 0x696575）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：语义、68d9fa尾部未钉死。
val UnknownOp285Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp285", 285, "点击4槽列表物品确认后发送,疑领取槽位物品") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 306 GachaponRollReq：使用扭蛋券抽卡（组包 0x6a563b）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：E4是券id还是机器id、68d9fa尾部未钉死。
val GachaponRollReq = PKTHandler { c ->
    auditLowOp(c, "GachaponRoll", 306, "使用扭蛋券抽卡(有等待锁)") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 307 BasketDlgCloseReq：关闭敲蛋篮子对话框通知（组包 0x6a02c5/0x6a47a4）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：无。未钉死点：68d9fa尾部未钉死。
val BasketDlgCloseReq = PKTHandler { c ->
    auditLowOp(c, "BasketDlgClose", 307, "关闭敲蛋篮子对话框通知") {
        "rest=${readableBytes()}"
    }
}

// op 308 BuyGuildItemReq：购买#类商品(疑建公会道具)（组包 0x669d26）。
// payload 前缀 S E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：Str疑公会名(+0x34变体,cipher未钉死)、68d9fa尾部未钉死。
val BuyGuildItemReq = PKTHandler { c ->
    auditLowOp(c, "BuyGuildItem", 308, "购买#类商品(疑建公会道具)(有等待锁)") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 309 ShopApplyHashItemReq：商城应用#类物品效果后上报（组包 0x66a017）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：#类物品类别未钉死。
val ShopApplyHashItemReq = PKTHandler { c ->
    auditLowOp(c, "ShopApplyHashItem", 309, "商城应用#类物品效果后上报") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 311 BasketBreakEggReq：篮子敲蛋（组包 0x6a3722）。
// payload 前缀 E1 E4 E4 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：中间3个E4含义、68d9fa尾部未钉死。
val BasketBreakEggReq = PKTHandler { c ->
    auditLowOp(c, "BasketBreakEgg", 311, "篮子敲蛋(有等待锁)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        val f3 = if (readableBytes() >= 4) Decode4 else -1
        val f4 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 f2=$f2 f3=$f3 f4=$f4 rest=${readableBytes()}"
    }
}

// op 312 BasketInfoReq：打开篮子对话框请求篮子信息（组包 0x6a2653）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与op313分工、68d9fa尾部未钉死。
val BasketInfoReq = PKTHandler { c ->
    auditLowOp(c, "BasketInfo", 312, "打开篮子对话框请求篮子信息") {
        "rest=${readableBytes()}"
    }
}

// op 313 BasketListReq：打开篮子对话框请求篮子物品列表（组包 0x6a2653）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与op312分工、68d9fa尾部未钉死。
val BasketListReq = PKTHandler { c ->
    auditLowOp(c, "BasketList", 313, "打开篮子对话框请求篮子物品列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 314 BasketEggFullReq：篮子蛋数合计5时疑篮子满/蛋处理请求（组包 0x6a0266）。
// payload 前缀 E4 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：字段含义、确切动作未钉死;可能连带op321。
val BasketEggFullReq = PKTHandler { c ->
    auditLowOp(c, "BasketEggFull", 314, "篮子蛋数合计5时疑篮子满/蛋处理请求") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}
