package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：局内段 op 135-176，共 19 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 135 UnknownOp135Req：局内按槽位刷出32字节排队记录（组包 0x539e63）。
// payload 前缀 E1 E2 E4 E4 E4 E4 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：rec各字段含义、门控、应答未钉死。
val UnknownOp135Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp135", 135, "局内按槽位刷出32字节排队记录") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        val f3 = if (readableBytes() >= 4) Decode4 else -1
        val f4 = if (readableBytes() >= 4) Decode4 else -1
        val f5 = if (readableBytes() >= 4) Decode4 else -1
        val f6 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 f2=$f2 f3=$f3 f4=$f4 f5=$f5 f6=$f6 rest=${readableBytes()}"
    }
}

// op 138 UnknownOp138Req：局内按槽位批量刷出字节对列表（组包 0x53c6f6）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：字节对语义、应答未钉死,审计只解前缀。
val UnknownOp138Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp138", 138, "局内按槽位批量刷出字节对列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 139 BombExplosionReportReq：水泡爆炸波及后上报被毁格子等列表（组包 0x56d55e）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：两组列表字段顺序/第二组含义未钉死,审计只解前缀。
val BombExplosionReportReq = PKTHandler { c ->
    auditLowOp(c, "BombExplosionReport", 139, "水泡爆炸波及后上报被毁格子等列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 140 BattleSceneReadyReq：局内场景初始化/就绪上报16位值（组包 0x56bf3d）。
// payload 前缀 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E2是地图编号还是阶段值、应答未钉死。
val BattleSceneReadyReq = PKTHandler { c ->
    auditLowOp(c, "BattleSceneReady", 140, "局内场景初始化/就绪上报16位值") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 143 UnknownOp143Req：上报编号构造字符串及两数值（组包 0x65fe0a）。
// payload 前缀 S E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：字符串来源/敏感程度、参数含义未钉死,只记长度。
val UnknownOp143Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp143", 143, "上报编号构造字符串及两数值") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "s0Len=$s0Len f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 144 PlayerSlotRemoveReportReq：局内清理/结束逐槽上报槽位移除或结算（组包 0x56be0f等8处）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：移除/离场/结算哪种、门控含义未钉死。
val PlayerSlotRemoveReportReq = PKTHandler { c ->
    auditLowOp(c, "PlayerSlotRemoveReport", 144, "局内清理/结束逐槽上报槽位移除或结算") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 145 BattlePlayerHitReportReq：本地玩家受击上报槽位与存活标志（组包 0x58c7fa）。
// payload 前缀 E1 E1 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：param含义、死亡时附带E4含义未钉死。
val BattlePlayerHitReportReq = PKTHandler { c ->
    auditLowOp(c, "BattlePlayerHitReport", 145, "本地玩家受击上报槽位与存活标志") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        val f3 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 f3=$f3 rest=${readableBytes()}"
    }
}

// op 146 UnknownOp146Req：单字节常量1上报（组包 0x54804c）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：调用场景、应答未钉死。
val UnknownOp146Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp146", 146, "单字节常量1上报") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 163 UnknownOp163Req：上报当前索引与一个值并置标志（组包 0x4bc1a5）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：所属系统、字段含义未钉死。
val UnknownOp163Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp163", 163, "上报当前索引与一个值并置标志") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 164 UnknownOp164Req：空包上报并清标志,疑op163系统关闭/重置（组包 0x4bbfa5）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：所属系统及配对关系未钉死。
val UnknownOp164Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp164", 164, "空包上报并清标志,疑op163系统关闭/重置") {
        "rest=${readableBytes()}"
    }
}

// op 165 BattleEventReportReq：局内多子类型事件上报（组包 0x5b3b55等5处）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：子类型0/1/3/4/5语义、子类型4 Buffer编码未钉死,审计只解前缀。
val BattleEventReportReq = PKTHandler { c ->
    auditLowOp(c, "BattleEventReport", 165, "局内多子类型事件上报") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 166 SyncStateSnapshotReportReq：同步对象登记后上报本地状态快照（组包 0x553874）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：id8/9对象类型、快照Buffer编码未钉死,审计只解前缀。
val SyncStateSnapshotReportReq = PKTHandler { c ->
    auditLowOp(c, "SyncStateSnapshotReport", 166, "同步对象登记后上报本地状态快照") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 167 WelcomeTutorialTriggerReq：欢迎/新手脚本条件满足上报分支编号（组包 0x5509e3）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：0/1分支含义、应答/奖励未钉死。
val WelcomeTutorialTriggerReq = PKTHandler { c ->
    auditLowOp(c, "WelcomeTutorialTrigger", 167, "欢迎/新手脚本条件满足上报分支编号") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 170 UnknownOp170Req：上报对象标识与参数(中间常量3)（组包 0x584c85）。
// payload 前缀 E2 E2 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：字段含义未钉死。
val UnknownOp170Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp170", 170, "上报对象标识与参数(中间常量3)") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        val f2 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 171 TileCoordListReportReq：上报矩形区域格子坐标列表（组包 0x54ec76）。
// payload 前缀 E1 E2 E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：首E1/两E2含义、坐标用途未钉死,审计只解前缀。
val TileCoordListReportReq = PKTHandler { c ->
    auditLowOp(c, "TileCoordListReport", 171, "上报矩形区域格子坐标列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        val f2 = if (readableBytes() >= 2) Decode2 else -1
        val f3 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 f3=$f3 rest=${readableBytes()}"
    }
}

// op 173 EmptySectorTilePickReq：随机挑无玩家扇区上报首个格子坐标（组包 0x5b7b45）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：坐标用途未钉死。
val EmptySectorTilePickReq = PKTHandler { c ->
    auditLowOp(c, "EmptySectorTilePick", 173, "随机挑无玩家扇区上报首个格子坐标") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 174 TileCoordReportReq：上报单个/批量打包格子坐标（组包 0x56229e/0x5b8b85）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两型变体、E2字段与坐标用途未钉死,审计只解前缀。
val TileCoordReportReq = PKTHandler { c ->
    auditLowOp(c, "TileCoordReport", 174, "上报单个/批量打包格子坐标") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 175 UnknownOp175Req：对分类下槽位执行动作0-3（组包 0x541f8b/0x54281e）。
// payload 前缀 E1 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：分类/槽位/action语义未钉死;发送后置防重发标志疑待回应。
val UnknownOp175Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp175", 175, "对分类下槽位执行动作0-3(有等待锁)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 176 UnknownOp176Req：对话框结果非2时发送单字节请求（组包 0x558ee1）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E1取值与对话框语义未钉死。
val UnknownOp176Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp176", 176, "对话框结果非2时发送单字节请求") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}
