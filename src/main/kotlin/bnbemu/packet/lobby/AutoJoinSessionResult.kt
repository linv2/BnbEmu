package bnbemu.packet.lobby

import bnbemu.netty.PKT

/**
 * S→C op 82: 创建广场（Square）会话回应（答 C→S op 82）。
 *
 * REA 反编译确认（CA.exe EN v18，处理函数大厅 0x50bb9d / 广场 0x63d6c5，
 * 分发器 0x642621 case 0x52）：
 * - E1(result)：0=成功，后跟 E2(sessionId) E4(handle) E1(state) E1(type)
 *   E1(额外字段)，随后客户端切舞台 12 进广场会话；
 * - result!=0 失败只读这 1 字节弹框：1 SameRoomExist / 2 NoEmptySlot /
 *   3 CantCreateRoom / 4 NoAuthority / 5 InvalidGradeCreate 等。
 * 本模拟器无广场会话系统，当前只发失败码 3（CantCreateRoom）清等待锁；
 * 成功格式仅记录于此，未实现（硬回成功会进不存在的进场链）。
 */
fun AutoJoinSessionResult(result: Int) = PKT {
    Encode1(result)
}
