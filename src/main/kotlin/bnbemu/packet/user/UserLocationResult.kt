package bnbemu.packet.user

import bnbemu.netty.PKT

/**
 * S→C op 74: 用户位置/状态查询回应（答 C→S op 68）。
 *
 * REA 反编译确认（CA.exe EN v18，处理函数 0x4e9bd4 / 0x5d9bcb / 0x5e9405，
 * 分发证据 0x5d9ea3 / 0x5e963e 读 E2 opcode==0x4A=74）：
 * - E1(found)：0 = NotRegisteredId，只弹框，包到此结束；
 * - found!=0：Str(name)（普通串）+ E1(presence，编码同 op 73 PRESENCE_*) +
 *   E4(未知，客户端读后丢弃) + Str(频道名，token 串) + E2(roomId，
 *   0xFFFF=频道等待室) + Str(房名，token 串) + E1(未知)。
 * 字符串编码区别（普通 vs token）按处理函数读法对应，真机显示待验一次。
 */
fun UserLocationResult(
    found: Boolean,
    name: String = "",
    presenceState: Int = PRESENCE_NOT_LOGGED_IN,
    userId: Int = 0,
    channelName: String = "",
    roomIndex: Int = PRESENCE_NO_ROOM,
    roomName: String = "",
) = PKT {
    Encode1(if (found) 1 else 0)
    if (found) {
        EncodeStr(name)
        Encode1(presenceState)
        Encode4(userId)
        EncodeCipherStr(channelName)
        Encode2(roomIndex)
        EncodeCipherStr(roomName)
        Encode1(0)
    }
}
