package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.DecodeStr
import bnbemu.netty.PKTHandler

/**
 * a1 低段补齐：杂项段 op 43/45/54/71/79/91/94/98/99/100/104/113/120/122/123/128/129/130。
 * 背景与分档见 LowOpLoginHandlers.kt 文件头。敏感串只记长度。
 */

// op 43 QuestAcceptReq：点击任务条目按钮，疑接受/开始任务（组包 0x5f1dbe）。
// payload E1(任务分类) E4(条目计数) E4(按钮索引 0-19)。
// 任务相关已证实，“接受”动作是推测。
val QuestAcceptReq = PKTHandler { c ->
    auditLowOp(c, "QuestAccept", 43, "任务条目按钮") {
        val category = if (readableBytes() >= 1) Decode1 else -1
        val count = if (readableBytes() >= 4) Decode4 else -1
        val index = if (readableBytes() >= 4) Decode4 else -1
        "category=$category count=$count index=$index"
    }
}

// op 45 UnknownOp45Req：payload E1 E4 E4（组包 0x5ea79f，与 op 43 同形），
// 无任何调用者，疑似死代码，语义未知。
val UnknownOp45Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp45", 45, "疑死代码(语义未知)") {
        val b = if (readableBytes() >= 1) Decode1 else -1
        val v1 = if (readableBytes() >= 4) Decode4 else -1
        val v2 = if (readableBytes() >= 4) Decode4 else -1
        "b=$b v1=$v1 v2=$v2"
    }
}

// op 54 UnknownOp54Req：疑 8 槽数值状态增量上报（组包 0x403869，库代码区）。
// payload E1(0) E1(count) + count×(u8 索引 + u16 LE 原始值，原始字节块)。
// Buffer 是否带长度前缀未钉死，只记原始字节数。语义未知。
val UnknownOp54Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp54", 54, "数值状态增量(语义未知)") {
        val zero = if (readableBytes() >= 1) Decode1 else -1
        val count = if (readableBytes() >= 1) Decode1 else -1
        "zero=$zero count=$count rawBytes=${readableBytes()}"
    }
}

// op 71 SelectUserReq：同频道内切换当前角色/用户（组包 0x626c49）。
// payload E1(选中索引)。双角色账号才弹选择框。置信度高。
val SelectUserReq = PKTHandler { c ->
    auditLowOp(c, "SelectUser", 71, "切换当前角色") {
        val index = if (readableBytes() >= 1) Decode1 else -1
        "index=$index"
    }
}

// op 79 AltUserListPageReq：请求另一页用户简要信息列表（组包 0x4e0273，
// 与 op 64 同构的第二列表，广场/大厅页签切换）。
// payload E2(偏移)；回应 S→C op 69：E2(偏移) E1(count) + count×UserSimpleInfo。
// ⚠ 有等待锁（this+0x22d4=1，S69 到达清零），不回应卡住翻页；
// 两列表确切区分（全体/好友/公会）未钉死，真机出现时优先补回应。置信度高。
val AltUserListPageReq = PKTHandler { c ->
    auditLowOp(c, "AltUserListPage", 79, "用户列表翻页(有等待锁)") {
        val offset = if (readableBytes() >= 2) Decode2 else -1
        "offset=$offset"
    }
}

// op 91 BanVoteReq：踢人投票表态（组包 0x4f25f2/0x52752b，已证实）。
// payload E4(疑被踢者userId，S→C op 91 首字段原样回填) E1(agree 0/1)。
val BanVoteReq = PKTHandler { c ->
    auditLowOp(c, "BanVote", 91, "踢人投票表态") {
        val userId = if (readableBytes() >= 4) Decode4 else -1
        val agree = if (readableBytes() >= 1) Decode1 else -1
        "userId=$userId agree=$agree"
    }
}

// op 94 UnknownOp94Req：疑角色外观/装备状态同步（组包 0x4efaf9 等六处）。
// payload E1(slot) E1 E1 E2，后三字段来自防篡改混淆值，静态不可读。
// 本地先行应用，疑服务端转发给他人，转发包号未知。语义推测。
val UnknownOp94Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp94", 94, "疑装备状态同步") {
        val slot = if (readableBytes() >= 1) Decode1 else -1
        val a = if (readableBytes() >= 1) Decode1 else -1
        val b = if (readableBytes() >= 1) Decode1 else -1
        val v = if (readableBytes() >= 2) Decode2 else -1
        "slot=$slot a=$a b=$b v=$v"
    }
}

// op 98 UnknownOp98Req：房间舞台包（组包 0x4f0634），语义未知。
// payload E1(index) E2(count) + count×(E4 E4 E4)，三元组内容无证据。
val UnknownOp98Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp98", 98, "房间舞台包(语义未知)") {
        val index = if (readableBytes() >= 1) Decode1 else -1
        val count = if (readableBytes() >= 2) Decode2 else -1
        val triples = mutableListOf<String>()
        var i = 0
        while (i < count && i < 16 && readableBytes() >= 12) {
            triples += "(${Decode4},${Decode4},${Decode4})"
            i++
        }
        "index=$index count=$count triples=$triples"
    }
}

// op 99 ExchangeActionReq：个人交易确认/取消类动作（组包 0x61201c）。
// payload E1(action，实测 2/3/5)，各值确切含义推测，回应包未知。置信度高。
val ExchangeActionReq = PKTHandler { c ->
    auditLowOp(c, "ExchangeAction", 99, "交易确认/取消动作") {
        val action = if (readableBytes() >= 1) Decode1 else -1
        "action=$action"
    }
}

// op 100 ShopPresentPassCheckReq：商城赠送的 Nexon 密码校验提交
// （组包 0x612a75，已证实）。payload Str(密码)，只记长度。
val ShopPresentPassCheckReq = PKTHandler { c ->
    auditLowOp(c, "ShopPresentPassCheck", 100, "商城赠送密码校验") {
        "pwLen=${strLenOrNeg()}"
    }
}

// op 104 PunishUserReq：GM 处罚/封号提交（组包 0x4a37db）。
// payload Str(目标名) E2(permission 0x3FD-0x401) E1(天数 1/3/7/30/365)
// Str(理由) Str(疑GM凭据，配置开启时才非空)。
// 第五串只记长度；理由只记长度。置信度高。
val PunishUserReq = PKTHandler { c ->
    auditLowOp(c, "PunishUser", 104, "GM处罚提交") {
        val target = if (readableBytes() >= 2) DecodeStr else ""
        val permission = if (readableBytes() >= 2) Decode2 else -1
        val days = if (readableBytes() >= 1) Decode1 else -1
        val reasonLen = strLenOrNeg()
        val secretLen = strLenOrNeg()
        "target='$target' permission=$permission days=$days " +
            "reasonLen=$reasonLen secretLen=$secretLen"
    }
}

// op 113 UnknownOp113Req：疑地图脚本坐标/格子列表上报（组包 0x57b39c），
// 由 S→C op 152 触发。payload E2 E2 E2(count) + count×(E1 E1)。
// 字段含义与 S152 语义未钉死。语义推测。
val UnknownOp113Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp113", 113, "疑地图脚本格子列表") {
        val a = if (readableBytes() >= 2) Decode2 else -1
        val b = if (readableBytes() >= 2) Decode2 else -1
        val count = if (readableBytes() >= 2) Decode2 else -1
        val pairs = mutableListOf<String>()
        var i = 0
        while (i < count && i < 32 && readableBytes() >= 2) {
            pairs += "(${Decode1},${Decode1})"
            i++
        }
        "a=$a b=$b count=$count pairs=$pairs"
    }
}

// op 120 RabbitCatchEventReq：抓兔子玩法对象事件上报（组包 0x591b39 等五处）。
// 首字段 E2 子类型 0-4，五变体（id 多为 E4、子类型 2 为 E2，坐标为格坐标）。
// 各子类型含义未知。玩法归属置信度高。
val RabbitCatchEventReq = PKTHandler { c ->
    auditLowOp(c, "RabbitCatchEvent", 120, "抓兔子对象事件") {
        val subtype = if (readableBytes() >= 2) Decode2 else -1
        val rest = mutableListOf<Int>()
        while (readableBytes() >= 2 && rest.size < 8) {
            // 变体字段宽不一（E2/E4 混排），审计只按 E2 切分记录原始值序列
            rest += Decode2
        }
        "subtype=$subtype restE2=$rest"
    }
}

// op 122 UnknownOp122Req：局内舞台包（组包 0x54a9dc，与 S→C 122 无证据相关）。
// payload E1 E1 E1 E1，p1 低 4 位参与本地广播。语义未知。
val UnknownOp122Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp122", 122, "局内舞台包(语义未知)") {
        val fields = (1..4).map { if (readableBytes() >= 1) Decode1 else -1 }
        "fields=$fields"
    }
}

// op 123 UnknownOp123Req：局内角色对象区域包（组包 0x465e65）。
// payload E1(疑自身槽位) Str(用途未知)。串性质未定性，只记长度。语义未知。
val UnknownOp123Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp123", 123, "局内对象包(语义未知)") {
        val slot = if (readableBytes() >= 1) Decode1 else -1
        val strLen = strLenOrNeg()
        "slot=$slot strLen=$strLen"
    }
}

// op 128 UnknownOp128Req：局内舞台包（组包 0x548323），payload E1(混淆值)。语义未知。
val UnknownOp128Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp128", 128, "局内舞台包(语义未知)") {
        val value = if (readableBytes() >= 1) Decode1 else -1
        "value=$value"
    }
}

// op 129 TileLapReportReq：角色踩到 Lap 圈数检查点格子的上报
// （组包 0x4635ae 等三处）。payload E1 E1 E1，疑含自身槽位与新圈数。
// Lap 关联已证实，字段对应为推测。置信度高。
val TileLapReportReq = PKTHandler { c ->
    auditLowOp(c, "TileLapReport", 129, "Lap检查点上报") {
        val fields = (1..3).map { if (readableBytes() >= 1) Decode1 else -1 }
        "fields=$fields"
    }
}

// op 130 BonusStageAckReq：对 S→C op 169 类型 1（BonusStage 转场）的确认回应
// （组包 0x55849f）。payload E1(1) 恒定，类型回显还是固定确认码未钉死。置信度高。
val BonusStageAckReq = PKTHandler { c ->
    auditLowOp(c, "BonusStageAck", 130, "BonusStage确认") {
        val value = if (readableBytes() >= 1) Decode1 else -1
        "value=$value"
    }
}
