package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：广场段 op 364-390，共 20 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 364 SquareEnterReq：广场加载界面初始化后请求进入广场（组包 0x63f0b3）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：是否兼作数据请求未钉死。
val SquareEnterReq = PKTHandler { c ->
    auditLowOp(c, "SquareEnter", 364, "广场加载界面初始化后请求进入广场") {
        "rest=${readableBytes()}"
    }
}

// op 365 SquareEnterReadyReq：收到广场名单数据后回送就绪确认（组包 0x6423d8）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：就绪确认还是后续数据请求未钉死。
val SquareEnterReadyReq = PKTHandler { c ->
    auditLowOp(c, "SquareEnterReady", 365, "收到广场名单数据后回送就绪确认") {
        "rest=${readableBytes()}"
    }
}

// op 366 SquareLeaveReq：清理广场状态后通知离开广场（组包 0x63ae6d/0x68d84e）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：各触发分支是否同一语义未钉死。
val SquareLeaveReq = PKTHandler { c ->
    auditLowOp(c, "SquareLeave", 366, "清理广场状态后通知离开广场") {
        "rest=${readableBytes()}"
    }
}

// op 367 SquareObjectSyncReq：批量刷出广场对象队列条目（组包 0x6391fa）。
// payload 前缀 E2 E4 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：无。未钉死点：字段宽度/对象类型未钉死,审计只解前缀。
val SquareObjectSyncReq = PKTHandler { c ->
    auditLowOp(c, "SquareObjectSync", 367, "批量刷出广场对象队列条目") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 368 SquareObjectStateReq：刷出广场槽位未上报对象状态（组包 0x6392b8）。
// payload 前缀 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：无。未钉死点：字段宽度/含义未钉死,审计只解前缀。
val SquareObjectStateReq = PKTHandler { c ->
    auditLowOp(c, "SquareObjectState", 368, "刷出广场槽位未上报对象状态") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 369 SquareChatReq：广场内发送聊天文本（组包 0x6376a7）。
// payload 前缀 E1 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1是频道还是广场编号未钉死;聊天敏感只记长度。
val SquareChatReq = PKTHandler { c ->
    auditLowOp(c, "SquareChat", 369, "广场内发送聊天文本") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val s1Len = strLenOrNeg()
        "f0=$f0 s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 370 SquareObjectRemoveReq：上报广场对象槽位清除(8B原始打包)（组包 0x639168）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：无。未钉死点：四u16字段含义及变换未钉死,审计记原始字节数。
val SquareObjectRemoveReq = PKTHandler { c ->
    auditLowOp(c, "SquareObjectRemove", 370, "上报广场对象槽位清除(8B原始打包)") {
        "rest=${readableBytes()}"
    }
}

// op 371 SquarePlayerMoveReq：广场内角色移动/动作上报（组包 0x63a802/0x63a94b）。
// payload 前缀 E2 E1 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1方向/动作、两E2含义未钉死。
val SquarePlayerMoveReq = PKTHandler { c ->
    auditLowOp(c, "SquarePlayerMove", 371, "广场内角色移动/动作上报") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 372 SquarePositionReq：广场内超时1500ms补报位置/状态（组包 0x63a605）。
// payload 前缀 E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：无。未钉死点：字段含义未钉死。
val SquarePositionReq = PKTHandler { c ->
    auditLowOp(c, "SquarePosition", 372, "广场内超时1500ms补报位置/状态") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 373 SquareDominoIgniteReq：广场多米诺点火请求（组包 0x63d3ad）。
// payload 前缀 E2 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E2本人ID、E1×2格坐标为推断。
val SquareDominoIgniteReq = PKTHandler { c ->
    auditLowOp(c, "SquareDominoIgnite", 373, "广场多米诺点火请求") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 374 SquareDominoPlaceReq：广场多米诺放置上报（组包 0x637445）。
// payload 前缀 E2 E4 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E2/E4含义、E1×2是否坐标未钉死。
val SquareDominoPlaceReq = PKTHandler { c ->
    auditLowOp(c, "SquareDominoPlace", 374, "广场多米诺放置上报") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        val f3 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 f3=$f3 rest=${readableBytes()}"
    }
}

// op 376 UnknownOp376Req：广场UI命令(条件满足才发包)（组包 0x63f76c）。
// payload 前缀 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E2含义与本地分支语义未钉死。
val UnknownOp376Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp376", 376, "广场UI命令(条件满足才发包)") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 377 SquareRequestReq：广场请求(守卫拒绝并提示)（组包 0x63d297）。
// payload 前缀 E2 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：两E2含义未钉死。
val SquareRequestReq = PKTHandler { c ->
    auditLowOp(c, "SquareRequest", 377, "广场请求(守卫拒绝并提示)(有等待锁)") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 378 SquarePlayWithYouReplyReq：PlayWithYou邀请弹窗结果上报（组包 0x640715）。
// payload 前缀 E2 E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1结果码对应、第二E2含义未钉死。
val SquarePlayWithYouReplyReq = PKTHandler { c ->
    auditLowOp(c, "SquarePlayWithYouReply", 378, "PlayWithYou邀请弹窗结果上报") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 380 UnknownOp380Req：广场UI上报二元组列表（组包 0x63ca62）。
// payload 前缀 E1 E1 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：二元组语义及前导E1未钉死,审计只解前缀。
val UnknownOp380Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp380", 380, "广场UI上报二元组列表") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val f2 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 386 SquareEnterSubmitReq：广场进入请求(防重发标志)（组包 0x506cc0）。
// payload 前缀 空包（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：拦截条件语义未钉死。
val SquareEnterSubmitReq = PKTHandler { c ->
    auditLowOp(c, "SquareEnterSubmit", 386, "广场进入请求(防重发标志)(有等待锁)") {
        "rest=${readableBytes()}"
    }
}

// op 387 SquareLeaveReportReq：重置广场状态切回大厅后发送（组包 0x68e9e3）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E4含义未钉死。
val SquareLeaveReportReq = PKTHandler { c ->
    auditLowOp(c, "SquareLeaveReport", 387, "重置广场状态切回大厅后发送") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 388 SquareDialogRequestReq：广场弹窗链确认后发送（组包 0x63ed68）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：E1含义、独立通道未钉死。
val SquareDialogRequestReq = PKTHandler { c ->
    auditLowOp(c, "SquareDialogRequest", 388, "广场弹窗链确认后发送(有等待锁)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 389 SquareDialogCancelReq：广场弹窗链返回时改发此包（组包 0x63ad89）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：有。⚠ 有等待锁/防重发标志，不回应可能卡 UI，真机出现时优先补真实回应。未钉死点：是否取消语义、E1含义未钉死。
val SquareDialogCancelReq = PKTHandler { c ->
    auditLowOp(c, "SquareDialogCancel", 389, "广场弹窗链返回时改发此包(有等待锁)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 390 SquareTeamReportReq：广场倒计时结束按组上报（组包 0x64b267）。
// payload 前缀 E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1队伍/颜色、独立通道未钉死。
val SquareTeamReportReq = PKTHandler { c ->
    auditLowOp(c, "SquareTeamReport", 390, "广场倒计时结束按组上报") {
        val f0 = if (readableBytes() >= 2) Decode2 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}
