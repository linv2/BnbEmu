package bnbemu.server

import bnbemu.domain.MAX_SESSION_SLOTS
import bnbemu.netty.ClientSocket
import bnbemu.netty.PKT
import bnbemu.packet.lobby.RoomEntry
import bnbemu.packet.lobby.RoomList
import bnbemu.packet.lobby.RoomListRemove
import bnbemu.packet.lobby.RoomListUpdate
import bnbemu.packet.lobby.diffRoomEntry
import org.tinylog.kotlin.Logger

/**
 * 大厅房间列表的全局发布中心。
 *
 * Room 是每房间单线程 Actor，不能在别的线程直接读取它的槽位/战斗状态；因此这里只保存
 * 不可变的 [RoomEntry] 快照。房间在自己的 EventLoop 里通过 [publish]/[update]/[remove]
 * 推入快照，本对象负责向当前处于大厅舞台的连线广播 S→C op 86。
 *
 * 房间号按连接独立分配，并且增删事件已经按真实协议的 op 86 增量格式下发；多房间共存时
 * 只需各自在自己的 EventLoop 里 publish/update/remove，不需要重写大厅通知链。
 */
object LobbyRooms {
    private val rooms = LinkedHashMap<Int, RoomEntry>()
    private var nextSessionId = Room.DEFAULT_SESSION_ID

    /** 分配一个当前未被占用的 u16 房号；从抓包默认值 75 开始，0 保留。 */
    @Synchronized
    fun allocateSessionId(): Int {
        var candidate = nextSessionId
        repeat(0xFFFF) {
            if (candidate !in 1..0xFFFF) candidate = 1
            if (!rooms.containsKey(candidate)) {
                nextSessionId = if (candidate >= 0xFFFF) 1 else candidate + 1
                return candidate
            }
            candidate = if (candidate >= 0xFFFF) 1 else candidate + 1
        }
        error("没有可用的房间号")
    }

    /** 返回当前大厅房间列表快照（按建房顺序）。 */
    @Synchronized
    fun entries(): List<RoomEntry> = rooms.values.toList()

    @Synchronized
    fun contains(roomId: Int): Boolean = rooms.containsKey(roomId)

    /** 新房间发布：先进入大厅快照，再通知其他大厅玩家「新增一间房」。 */
    fun publish(room: Room, entry: RoomEntry, creator: ClientSocket? = null) {
        val targets = synchronized(this) {
            rooms[entry.roomId] = entry
            lobbyTargets(exclude = creator)
        }
        Logger.info(
            "[LobbyRooms] 发布房间 id=${entry.roomId} handle=${entry.handle} " +
                "name='${entry.name}' type=${entry.sessionType} map=${entry.mapId} " +
                "players=${entry.curPlusClosed}/${entry.maxPlusClosed} -> ${targets.size} 位大厅玩家"
        )
        broadcast(targets, RoomListUpdate(adds = listOf(entry)))
    }

    /** 房间状态变化：按字段差异发送 op 86 update；未发布过的房间自动忽略。 */
    fun update(room: Room, entry: RoomEntry) {
        val (targets, packet) = synchronized(this) {
            val old = rooms[entry.roomId] ?: return
            if (old == entry) return
            rooms[entry.roomId] = entry
            val diff = diffRoomEntry(old, entry) ?: return
            lobbyTargets() to RoomListUpdate(updates = listOf(diff))
        }
        Logger.debug("[LobbyRooms] 更新房间 id=${entry.roomId} name='${entry.name}'")
        broadcast(targets, packet)
    }

    /** 房间销毁/玩家离开房间：通知大厅移除该条目。 */
    fun remove(room: Room) {
        val (targets, packet) = synchronized(this) {
            val old = rooms.remove(room.sessionId) ?: return
            lobbyTargets() to RoomListUpdate(
                removes = listOf(RoomListRemove(roomId = old.roomId, handle = old.handle))
            )
        }
        Logger.info("[LobbyRooms] 移除房间 id=${room.sessionId} -> ${targets.size} 位大厅玩家")
        broadcast(targets, packet)
    }

    /** 仅供单元测试/进程清理使用。 */
    @Synchronized
    fun clear() {
        rooms.clear()
        nextSessionId = Room.DEFAULT_SESSION_ID
    }

    /** 大厅期房间列表全量快照；大厅握手与回到大厅时使用。 */
    fun roomList(): PKT = RoomList(entries())

    private fun lobbyTargets(exclude: ClientSocket? = null): List<ClientSocket> =
        ClientSocket.lobbyClients().filter { it !== exclude }

    private fun broadcast(targets: List<ClientSocket>, packet: PKT) {
        targets.forEach { client ->
            if (client.isConnected) client send packet
        }
    }
}

/**
 * 把房间当前状态折叠成 op 87/86 使用的列表条目。
 *
 * [fallbackUserId] 用于没有绑定玩家连线的测试/兜底路径；正常建房以 [Room.ownerUserId] 为准。
 */
fun Room.toRoomEntry(fallbackUserId: Int = 0): RoomEntry {
    val closedSlots = slots.count { (it.state.toInt() and FLAG_CLOSED) != 0 }
    val protocolHumanCount = slots.count { it.isProtocolHuman }.coerceAtLeast(1)
    val handle = ownerUserId.takeIf { it != 0 }
        ?: slots.firstOrNull { (it.state.toInt() and FLAG_CHIEF) != 0 && it.humanUserId != null }?.humanUserId
        ?: slots.firstOrNull { it.humanUserId != null }?.humanUserId
        ?: fallbackUserId
    return RoomEntry(
        roomId = sessionId,
        handle = handle,
        name = name,
        hasPassword = password.isNotEmpty(),
        curPlusClosed = protocolHumanCount + closedSlots,
        closedSlots = closedSlots,
        maxPlusClosed = MAX_SESSION_SLOTS,
        isPlaying = battle != null,
        sessionType = sessionType,
        mapId = mapId,
    )
}

/** 在房间 EventLoop 内把当前状态同步到大厅房间列表（未发布的测试房间自动忽略）。 */
fun Room.syncLobby() {
    if (!LobbyRooms.contains(sessionId)) return
    LobbyRooms.update(this, toRoomEntry())
}
