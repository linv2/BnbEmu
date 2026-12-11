package bnbemu.handler

import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.DecodeStr
import bnbemu.netty.PKTHandler

/**
 * a1 低段补齐：聊天/房间命令段 op 22/23/24/48/72/93/96。
 * 背景与分档见 LowOpLoginHandlers.kt 文件头。聊天文本只记长度。
 */

// op 22 WhisperByNameReq：按名字私聊（组包 0x4ebab9，聊天发送总入口 0x4eb22d）。
// payload Str(目标名) Str(文本)。与现有 Whisper:28 的分工未核实
// （疑 op 28 按 ID、op 22 按名字）。置信度高。
val WhisperByNameReq = PKTHandler { c ->
    auditLowOp(c, "WhisperByName", 22, "按名字私聊") {
        val target = if (readableBytes() >= 2) DecodeStr else ""
        val textLen = strLenOrNeg()
        "target='$target' textLen=$textLen"
    }
}

// op 23 InviteUserReq：邀请用户进房（斜杠命令，组包 0x4f3abb 等四处）。
// payload E2(疑房间号) E4(疑房间/频道ID) Str(被邀请者) [E1(0/1) 可选尾随]。
// E2/E4/尾随 E1 含义未钉死。置信度高。
val InviteUserReq = PKTHandler { c ->
    auditLowOp(c, "InviteUser", 23, "邀请用户进房") {
        val room = if (readableBytes() >= 2) Decode2 else -1
        val id = if (readableBytes() >= 4) Decode4 else -1
        val target = if (readableBytes() >= 2) DecodeStr else ""
        val tail = if (readableBytes() >= 1) Decode1 else -1
        "room=$room id=$id target='$target' tail=$tail"
    }
}

// op 24 UnknownOp24Req：上报玩家名+类别（组包 0x479327/0x4793dc）。
// payload E1(0/1) Str(玩家名)。调用点分布房间/对局/市场，常伴随其他动作包，
// 疑好友/屏蔽/举报类登记，无字符串证据，语义未知。
val UnknownOp24Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp24", 24, "上报玩家名(语义未知)") {
        val type = if (readableBytes() >= 1) Decode1 else -1
        val name = if (readableBytes() >= 2) DecodeStr else ""
        "type=$type name='$name'"
    }
}

// op 48 GuildChatReq：聊天模式 2 的频道聊天，疑公会聊天（组包 0x4eb839）。
// payload E4(疑公会ID) E1(1) Str(文本)。模式 1 走 op 18 普通聊天、
// 模式 0 走 op 22 私聊。“公会”定性为高置信推测，E4 未直接钉死。
val GuildChatReq = PKTHandler { c ->
    auditLowOp(c, "GuildChat", 48, "疑公会聊天") {
        val guildId = if (readableBytes() >= 4) Decode4 else -1
        val flag = if (readableBytes() >= 1) Decode1 else -1
        val textLen = strLenOrNeg()
        "guildId=$guildId flag=$flag textLen=$textLen"
    }
}

// op 72 SpeakerReq：喇叭道具多行喊话（组包 0x4de252，与 S→C 72 用户列表无关）。
// payload E1(喇叭类型) E1(样式/颜色 0..5) E1(行数) Str×行数 E1(尾标志，疑广场/大厅)。
// 喊话文本只记长度。置信度高。
val SpeakerReq = PKTHandler { c ->
    auditLowOp(c, "Speaker", 72, "喇叭喊话") {
        val type = if (readableBytes() >= 1) Decode1 else -1
        val style = if (readableBytes() >= 1) Decode1 else -1
        val count = if (readableBytes() >= 1) Decode1 else -1
        val lens = mutableListOf<Int>()
        var i = 0
        while (i < count && i < 16 && readableBytes() >= 2) {
            lens += strLenOrNeg()
            i++
        }
        val tail = if (readableBytes() >= 1) Decode1 else -1
        "type=$type style=$style count=$count lineLens=$lens tail=$tail"
    }
}

// op 93 ChangeRoomNameReq：修改房间名（斜杠命令 0x1b，组包 0x4f3644 等三处）。
// payload Str(新房名，截断 21 字符)。房名同步疑走 S→C 113，未钉死。置信度高。
val ChangeRoomNameReq = PKTHandler { c ->
    auditLowOp(c, "ChangeRoomName", 93, "修改房间名") {
        val name = if (readableBytes() >= 2) DecodeStr else ""
        "name='$name'"
    }
}

// op 96 UnknownOp96Req：某种频道聊天，疑公会/队伍（组包 0x4eba3d）。
// payload Str(文本)。聊天目标名等于特定串且角色数==1 时走此包，
// 频道类型未钉死（候选 GuildChatReq 待验证，与 op 48 的分工不明）。
val UnknownOp96Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp96", 96, "频道聊天(类型未知)") {
        val textLen = strLenOrNeg()
        "textLen=$textLen"
    }
}
