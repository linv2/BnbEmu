package bnbemu.packet.lobby

import bnbemu.codec.buildSsdBlock
import bnbemu.codec.ssdEncode
import bnbemu.codec.u16le
import bnbemu.codec.u32le
import bnbemu.codec.u8
import bnbemu.codec.ss
import bnbemu.netty.PKT
import java.io.ByteArrayOutputStream

// ============================================================================
// S→C op 86 (0x56)：RoomListUpdate — 大厅房间列表增量更新
// ============================================================================
// 与 S→C op 87 RoomList（全量房间列表）成对工作；C→S 同编号 op 86 为选色请求 SelectColorReq。
//
// ---- 客户端解析链（reference/CA.exe.c, EN v18）----
// 1) CLobbyStage::OnPacket (0x00510287, CA.exe.c:230791) 在 v5 == 86 时调用
//    sub_510078 (0x00510078, CA.exe.c:230571-230674)，紧邻 op 87 (sub_50FF27)。
//    (CSelectServerStage::OnPacket 0x00625702 无 86 分支，选区阶段收到会忽略。)
//
// 2) 线格式（两段均可独立为空，外层仅当计数非 0 时才写对应 SSD 块）：
//    Encode2(updateCount)     // 第一段：增量修改条数
//    Encode2(addRemoveCount)  // 第二段：新增/删除条数
//    if (updateCount != 0)    Encode4(len1) + ssdEncode(buildSsdBlock(updateStream))
//    if (addRemoveCount != 0) Encode4(len2) + ssdEncode(buildSsdBlock(addRemoveStream))
//
// 3) updateStream（sub_504974, CA.exe.c:221208-221293，小端明文流）：
//    每条先读 u16le roomId + u32le handle；按 sub_505123 查找本地 CGameSessionSlot，
//    要求槽位有效 (+32 != 0) 且 slot.handle (+68) == handle（否则解析进栈上临时对象丢弃）。
//    随后读 u16le mask，按置位顺序更新字段：
//      - 0x001: u8 isPlaying (+108, 0=等待中 / 1=游戏中)
//      - 0x002: u16le unk78 (+120) + u32le mapId (+192)
//      - 0x004: u8 curPlusClosed (+132, 当前人数 + 封闭槽位)
//      - 0x008: u8 closedSlots (+144)
//      - 0x010: u8 maxPlusClosed (+156)
//      - 0x020: str name (u32le len + ACP, 调虚表 +12 设房名)
//      - 0x040: u8 hasPassword (+72)
//      - 0x080: u8 unkA8 (+168)
//      - 0x100: str name + u8 hasPassword (+72) + u8 sessionType (+96) + u8 unk54 (+84)
//      - 0x200: u8 feature67 (+180)
//
// 4) addRemoveStream（小端明文流）：
//    每条先读 u8 isAdd + u16le roomId + u32le handle：
//      - isAdd == 0（删房）：若存在、有效且 handle 匹配，调 sub_504634 清空 (+32 = 0)。
//      - isAdd != 0（建房）：调 sub_504FE4 (CA.exe.c:221486-221535) 读入新房并置 (+32 = 1)，
//        固定默认 isPlaying=0、unk78=255，字段顺序：
//        str name + u8 hasPassword + u8 unk54 + u8 curPlusClosed + u8 closedSlots +
//        u8 maxPlusClosed + u8 sessionType + u32le mapId + u8 unkA8 (+ 特性67 u8 feature67)。
//
// 5) 两段处理完后调用 sub_50FC1C(this, 0) 刷新大厅房间列表 UI。
//
// ---- 抓包验证（cap/decoded_dump.txt 与 cap/practice_s2c_op86_23B_0.bin，全部零剩余字节）----
//   - login.pcap sq=127 (23B): updateCount=1, roomId=56, handle=7020, mask=0x0001, isPlaying=1
//   - login.pcap sq=130/133 (23B): updateCount=1, roomId=67 ("tw"), handle=2311, mask=0x0001, isPlaying=0->1
//   - login.pcap sq=190/193 (23B): updateCount=1, roomId=65, handle=0, mask=0x0001, isPlaying=1->0
//   - login.pcap sq=196 (21B): addRemoveCount=1, isAdd=0, roomId=65, handle=0（删房）
//   - practice_s2c_op86_23B_0.bin (23B): updateCount=1, roomId=71 ("K8-kUn--"), handle=3671, mask=0x0001, isPlaying=1
// ============================================================================

/** 第一段（updateStream）中的一条房间增量。字段为 null 表示本次不更新，按位组成 mask。 */
data class RoomListUpdateEntry(
    val roomId: Int,
    val handle: Int,
    val isPlaying: Boolean? = null,
    val unk78: Int? = null,
    val mapId: Int? = null,
    val curPlusClosed: Int? = null,
    val closedSlots: Int? = null,
    val maxPlusClosed: Int? = null,
    val name: String? = null,
    val hasPassword: Boolean? = null,
    val unkA8: Int? = null,
    val sessionType: Int? = null,
    val unk54: Int? = null,
    val feature67: Int? = null,
) {
    val mask: Int
        get() {
            var m = 0
            if (isPlaying != null) m = m or 0x001
            if (unk78 != null || mapId != null) m = m or 0x002
            if (curPlusClosed != null) m = m or 0x004
            if (closedSlots != null) m = m or 0x008
            if (maxPlusClosed != null) m = m or 0x010
            if (name != null) m = m or 0x020
            if (hasPassword != null) m = m or 0x040
            if (unkA8 != null) m = m or 0x080
            if (name != null && hasPassword != null && sessionType != null && unk54 != null) {
                m = (m or 0x100) and 0x020.inv() and 0x040.inv()
            }
            if (feature67 != null) m = m or 0x200
            return m
        }
}

/** 第二段（addRemoveStream）中的一条删除记录。 */
data class RoomListRemove(
    val roomId: Int,
    val handle: Int,
)

/**
 * 构造 S→C op 86。
 *
 * 调用方通常一次只填 [updates] 或 [adds]/[removes] 其中一组；两段同时存在时客户端会先处理
 * 增量、再处理增删，最后统一刷新房间列表，因此也支持同包合并。
 */
fun RoomListUpdate(
    updates: List<RoomListUpdateEntry> = emptyList(),
    adds: List<RoomEntry> = emptyList(),
    removes: List<RoomListRemove> = emptyList(),
) = PKT {
    val addRemoveCount = adds.size + removes.size
    Encode2(updates.size)
    Encode2(addRemoveCount)

    if (updates.isNotEmpty()) {
        val enc = ssdEncode(buildSsdBlock(updateStream(updates)))
        Encode4(enc.size)
        EncodeBuffer(enc)
    }
    if (addRemoveCount != 0) {
        val enc = ssdEncode(buildSsdBlock(addRemoveStream(adds, removes)))
        Encode4(enc.size)
        EncodeBuffer(enc)
    }
}

/** 第一段明文流：u16le roomId + u32le handle + u16le mask + 按 mask 顺序出现的字段。 */
internal fun updateStream(updates: List<RoomListUpdateEntry>): ByteArray {
    val out = ByteArrayOutputStream()
    for (u in updates) {
        out.u16le(u.roomId)
        out.u32le(u.handle)
        val mask = u.mask
        out.u16le(mask)

        if (mask and 0x001 != 0) out.u8(if (u.isPlaying == true) 1 else 0)
        if (mask and 0x002 != 0) {
            out.u16le(u.unk78 ?: 0)
            out.u32le(u.mapId ?: 0)
        }
        if (mask and 0x004 != 0) out.u8(u.curPlusClosed ?: 0)
        if (mask and 0x008 != 0) out.u8(u.closedSlots ?: 0)
        if (mask and 0x010 != 0) out.u8(u.maxPlusClosed ?: 0)
        if (mask and 0x020 != 0) out.ss(u.name ?: "")
        if (mask and 0x040 != 0) out.u8(if (u.hasPassword == true) 1 else 0)
        if (mask and 0x080 != 0) out.u8(u.unkA8 ?: 0)
        if (mask and 0x100 != 0) {
            out.ss(u.name ?: "")
            out.u8(if (u.hasPassword == true) 1 else 0)
            out.u8(u.sessionType ?: 0)
            out.u8(u.unk54 ?: 0)
        }
        if (mask and 0x200 != 0) out.u8(u.feature67 ?: 0)
    }
    return out.toByteArray()
}

/** 第二段明文流：u8 isAdd + u16le roomId + u32le handle [+ 新建房间完整字段]。 */
internal fun addRemoveStream(adds: List<RoomEntry>, removes: List<RoomListRemove>): ByteArray {
    val out = ByteArrayOutputStream()
    for (r in removes) {
        out.u8(0)
        out.u16le(r.roomId)
        out.u32le(r.handle)
    }
    for (r in adds) {
        out.u8(1)
        out.u16le(r.roomId)
        out.u32le(r.handle)
        out.ss(r.name)
        out.u8(if (r.hasPassword) 1 else 0)
        out.u8(r.unk54)
        out.u8(r.curPlusClosed)
        out.u8(r.closedSlots)
        out.u8(r.maxPlusClosed)
        out.u8(r.sessionType)
        out.u32le(r.mapId)
        out.u8(r.unkA8)
        out.u8(r.feature67)
    }
    return out.toByteArray()
}

/** 由旧/新条目算出客户端需要应用的最小 mask 更新；无变化返回 null。 */
internal fun diffRoomEntry(old: RoomEntry, new: RoomEntry): RoomListUpdateEntry? {
    if (old == new) return null
    val fullMetaChanged = old.name != new.name ||
        old.hasPassword != new.hasPassword ||
        old.sessionType != new.sessionType ||
        old.unk54 != new.unk54

    return RoomListUpdateEntry(
        roomId = new.roomId,
        handle = new.handle,
        isPlaying = new.isPlaying.takeIf { it != old.isPlaying },
        unk78 = new.unk78.takeIf { it != old.unk78 || new.mapId != old.mapId },
        mapId = new.mapId.takeIf { it != old.mapId || new.unk78 != old.unk78 },
        curPlusClosed = new.curPlusClosed.takeIf { it != old.curPlusClosed },
        closedSlots = new.closedSlots.takeIf { it != old.closedSlots },
        maxPlusClosed = new.maxPlusClosed.takeIf { it != old.maxPlusClosed },
        name = new.name.takeIf { fullMetaChanged },
        hasPassword = new.hasPassword.takeIf { fullMetaChanged },
        sessionType = new.sessionType.takeIf { fullMetaChanged },
        unk54 = new.unk54.takeIf { fullMetaChanged },
        unkA8 = new.unkA8.takeIf { it != old.unkA8 },
        feature67 = new.feature67.takeIf { it != old.feature67 },
    ).takeIf { it.mask != 0 }
}
