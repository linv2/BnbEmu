package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.PKTHandler

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：公会段 op 332-393，共 23 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 332 GuildInfoByTypeReq：公会界面打开/页签切换按类型与公会ID请求信息（组包 0x6001f2/0x60b7bc）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1类型枚举未钉死。
val GuildInfoByTypeReq = PKTHandler { c ->
    auditLowOp(c, "GuildInfoByType", 332, "公会界面打开/页签切换按类型与公会ID请求信息") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 333 GuildMemberListReq：按公会名与偏移分页请求成员列表（组包 0x5f9028/0x5f971c）。
// payload 前缀 S E4 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：两E1含义未钉死(末E1恒0)。
val GuildMemberListReq = PKTHandler { c ->
    auditLowOp(c, "GuildMemberList", 333, "按公会名与偏移分页请求成员列表") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 1) Decode1 else -1
        val f3 = if (readableBytes() >= 1) Decode1 else -1
        "s0Len=$s0Len f1=$f1 f2=$f2 f3=$f3 rest=${readableBytes()}"
    }
}

// op 334 GuildBoardListReq：公会留言板分页请求留言列表（组包 0x604a05）。
// payload 前缀 E4 E2（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E2为页/偏移系推断。
val GuildBoardListReq = PKTHandler { c ->
    auditLowOp(c, "GuildBoardList", 334, "公会留言板分页请求留言列表") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 2) Decode2 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 335 GuildBoardNoticeReq：公会留言板/公告多路复用(写/删留言、写/删/改公告)（组包 0x6051ab/0x6053ad/0x607aa1/0x607c9f）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：动作后变长字段(Str/E4组合),审计只解前缀;动作对应未完全钉死。
val GuildBoardNoticeReq = PKTHandler { c ->
    auditLowOp(c, "GuildBoardNotice", 335, "公会留言板/公告多路复用(写/删留言、写/删/改公告)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 336 GuildMemberManageReq：公会成员管理多路复用(申请名单/踢人/转让/权限)（组包 0x601356/0x601437/0x60318f）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：动作后变长字段,审计只解前缀;动作对应未钉死。
val GuildMemberManageReq = PKTHandler { c ->
    auditLowOp(c, "GuildMemberManage", 336, "公会成员管理多路复用(申请名单/踢人/转让/权限)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 337 GuildJoinReq：确认后申请加入公会(公会名+ID)（组包 0x6076ff/0x610d76）。
// payload 前缀 S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：无。
val GuildJoinReq = PKTHandler { c ->
    auditLowOp(c, "GuildJoin", 337, "确认后申请加入公会(公会名+ID)") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 rest=${readableBytes()}"
    }
}

// op 338 GuildQuitReq：确认后退出公会(公会名+ID)（组包 0x608e46）。
// payload 前缀 S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：无。
val GuildQuitReq = PKTHandler { c ->
    auditLowOp(c, "GuildQuit", 338, "确认后退出公会(公会名+ID)") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 rest=${readableBytes()}"
    }
}

// op 339 GuildCreateReq：校验后确认创建新公会（组包 0x5fca0e）。
// payload 前缀 S S S S S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：五Str顺序(含公会密码,敏感只记长度)与E4含义未钉死。
val GuildCreateReq = PKTHandler { c ->
    auditLowOp(c, "GuildCreate", 339, "校验后确认创建新公会") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        val s3Len = strLenOrNeg()
        val s4Len = strLenOrNeg()
        val f5 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len s1Len=$s1Len s2Len=$s2Len s3Len=$s3Len s4Len=$s4Len f5=$f5 rest=${readableBytes()}"
    }
}

// op 340 GuildMemberSearchReq：按关键词搜索公会成员（组包 0x5f9028/0x5f91bb）。
// payload 前缀 S S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：两Str顺序系推断。
val GuildMemberSearchReq = PKTHandler { c ->
    auditLowOp(c, "GuildMemberSearch", 340, "按关键词搜索公会成员") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len s1Len=$s1Len f2=$f2 rest=${readableBytes()}"
    }
}

// op 341 GuildSearchReq：按关键词搜索公会（组包 0x608d34）。
// payload 前缀 E4 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E4含义未钉死。
val GuildSearchReq = PKTHandler { c ->
    auditLowOp(c, "GuildSearch", 341, "按关键词搜索公会") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val s1Len = strLenOrNeg()
        "f0=$f0 s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 342 GuildMemberListPageReq：我的信息公会成员列表分页(每页10)（组包 0x6001f2/0x608b3c/0x6090e7）。
// payload 前缀 E4 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：与op333/343分工系界面推断。
val GuildMemberListPageReq = PKTHandler { c ->
    auditLowOp(c, "GuildMemberListPage", 342, "我的信息公会成员列表分页(每页10)") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 343 GuildControlMemberListReq：公会管理成员列表分页(每页12)（组包 0x5fe5a0/0x6001f2/0x60151b）。
// payload 前缀 E4 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：与op333/342分工系界面推断。
val GuildControlMemberListReq = PKTHandler { c ->
    auditLowOp(c, "GuildControlMemberList", 343, "公会管理成员列表分页(每页12)") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 344 GuildJoinApplicantListReq：公会管理加入审核页按偏移请求申请者列表（组包 0x5ffd12/0x6001f2/0x600e50）。
// payload 前缀 S E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：Str/E4字段为推断,偏移单位未钉死。
val GuildJoinApplicantListReq = PKTHandler { c ->
    auditLowOp(c, "GuildJoinApplicantList", 344, "公会管理加入审核页按偏移请求申请者列表") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 f2=$f2 rest=${readableBytes()}"
    }
}

// op 345 GuildInfoDetailReq：打开/刷新我的公会信息页请求详情（组包 0x60b2ff/0x60b547）。
// payload 前缀 S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：Str/E4确切字段未钉死。
val GuildInfoDetailReq = PKTHandler { c ->
    auditLowOp(c, "GuildInfoDetail", 345, "打开/刷新我的公会信息页请求详情") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 rest=${readableBytes()}"
    }
}

// op 346 GuildNameCheckReq：创建公会对话框校验公会名（组包 0x5fbc4c）。
// payload 前缀 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：首Str来源未钉死。
val GuildNameCheckReq = PKTHandler { c ->
    auditLowOp(c, "GuildNameCheck", 346, "创建公会对话框校验公会名") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 347 GuildMemberInfoReq：公会信息页/创建成功后请求成员/详情数据（组包 0x60650b/0x6103c6/0x6110e1）。
// payload 前缀 S E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与op345分工未钉死。
val GuildMemberInfoReq = PKTHandler { c ->
    auditLowOp(c, "GuildMemberInfo", 347, "公会信息页/创建成功后请求成员/详情数据") {
        val s0Len = strLenOrNeg()
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len f1=$f1 rest=${readableBytes()}"
    }
}

// op 349 GuildInfoChangeReq：提交公会信息修改表单（组包 0x5ff846）。
// payload 前缀 E4 E1 S E4 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E1公开标志、Str顺序(密码敏感/介绍)未完全钉死。
val GuildInfoChangeReq = PKTHandler { c ->
    auditLowOp(c, "GuildInfoChange", 349, "提交公会信息修改表单") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        val s2Len = strLenOrNeg()
        val f3 = if (readableBytes() >= 4) Decode4 else -1
        val s4Len = strLenOrNeg()
        "f0=$f0 f1=$f1 s2Len=$s2Len f3=$f3 s4Len=$s4Len rest=${readableBytes()}"
    }
}

// op 350 GuildJoinWaitStatusReq：入会等待页查询加入申请等待状态（组包 0x6103c6）。
// payload 前缀 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：次Str疑本人名未钉死。
val GuildJoinWaitStatusReq = PKTHandler { c ->
    auditLowOp(c, "GuildJoinWaitStatus", 350, "入会等待页查询加入申请等待状态") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 351 GuildInviteReq：确认后邀请指定用户加入公会（组包 0x6100d6）。
// payload 前缀 S S E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：两E4确切含义未钉死。
val GuildInviteReq = PKTHandler { c ->
    auditLowOp(c, "GuildInvite", 351, "确认后邀请指定用户加入公会") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        val f2 = if (readableBytes() >= 4) Decode4 else -1
        val f3 = if (readableBytes() >= 4) Decode4 else -1
        "s0Len=$s0Len s1Len=$s1Len f2=$f2 f3=$f3 rest=${readableBytes()}"
    }
}

// op 352 GuildJoinWaitCancelReq：确认后取消公会加入等待申请（组包 0x60e8bf）。
// payload 前缀 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：Str=公会名为推断。
val GuildJoinWaitCancelReq = PKTHandler { c ->
    auditLowOp(c, "GuildJoinWaitCancel", 352, "确认后取消公会加入等待申请") {
        val s0Len = strLenOrNeg()
        "s0Len=$s0Len rest=${readableBytes()}"
    }
}

// op 353 GuildJoinApplicantCountReq：加入审核页打开先请求申请者计数/概况（组包 0x6001f2/0x600e50）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：响应内容未查,E4=公会ID为推断。
val GuildJoinApplicantCountReq = PKTHandler { c ->
    auditLowOp(c, "GuildJoinApplicantCount", 353, "加入审核页打开先请求申请者计数/概况") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 354 GuildInviteReplyReq：回复公会邀请(E1=1接受/0拒绝)（组包 0x4fee7f）。
// payload 前缀 E1 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：两Str顺序未钉死。
val GuildInviteReplyReq = PKTHandler { c ->
    auditLowOp(c, "GuildInviteReply", 354, "回复公会邀请(E1=1接受/0拒绝)") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val s1Len = strLenOrNeg()
        val s2Len = strLenOrNeg()
        "f0=$f0 s1Len=$s1Len s2Len=$s2Len rest=${readableBytes()}"
    }
}

// op 393 GuildInfoRefreshReq：公会状态变更后刷新上报（组包 0x4fddb8等7处）。
// payload 前缀 E4 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E4是否公会ID、E1状态码全集、独立通道未钉死。
val GuildInfoRefreshReq = PKTHandler { c ->
    auditLowOp(c, "GuildInfoRefresh", 393, "公会状态变更后刷新上报") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}
