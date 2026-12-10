package bnbemu.server

import bnbemu.netty.ClientSocket
import bnbemu.netty.NettyServer
import bnbemu.packet.lobby.JoinSessionResult
import bnbemu.packet.lobby.RoomListUpdate
import bnbemu.packet.lobby.SessionList
import bnbemu.packet.lobby.liveLobbyRoster
import bnbemu.packet.lobby.liveSessionEntries
import bnbemu.packet.user.UserDynamicInfoValue
import bnbemu.service.player
import org.tinylog.kotlin.Logger
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 大厅期周期推送（S→C op 81 / 72 / 122 / 87 / 86）。
 *
 * 背景（见 `docs/agents-notes-lobby.md` 与 `AGENTS.md` 步骤 7）：
 * 真实服务器在进频道握手之后的大厅期会周期重发这 5 个包，客户端靠它们刷新
 * 名册、频道在线用户、Lucci、房间列表；此前模拟器只在进频道/进房时发一次，
 * 多人在线时名册不会自动刷新，只能靠进出频道触发。
 *
 * 推送节拍（间隔）：
 * - 现有资料里**没有可量化的间隔证据**：`cap/` 抓包不在本机，文档只记录了
 *   op 81 在 login.pcap 里出现过 4 次（sq=112/121/184/199，无时间戳）、
 *   换线期间夹有 3 个 op 86，都推不出秒数。不要把下面的取值说成“真实
 *   服务器就是这个间隔”。
 * - 取值 30 秒是保守选择：名册/房间列表靠进出事件即时更新已覆盖“立刻可见”，
 *   周期推送只是兜底刷新；30 秒对 5 个小包（空 op 86 仅 4B 载荷）的带宽
 *   可忽略，又不会让刚进频道的新玩家等太久才看到别人。真机抓包拿到真实
 *   间隔后把 [INTERVAL_SECONDS] 改成实测值。
 *
 * 实现方式：
 * - 全局单一定时任务，跑在 Netty 单线程 worker EventLoop 上（与全部协议
 *   处理同一线程，无跨线程问题），每轮遍历 [ClientSocket.lobbyClients]；
 *   不给每个连接单独建任务，玩家进出频道、上下线时下一轮自然反映最新
 *   状态，断线后无残留任务可泄漏。停机时 [NettyServer.shutdown] 显式
 *   [stop]（workerGroup 优雅停机本身也会取消排程任务）。
 * - 只发给大厅期连接：[ClientSocket.lobbyClients] 要求已绑定玩家档案且
 *   stage == Lobby(11)；进房（12）/对局（13）/商城（14）的连接自动排除。
 *   注意：登录连线（选频道界面那条）因尚未绑定 playerId 也被排除——
 *   客户端随即关闭该连线换线，无需向它推名册。
 * - 5 个包全部复用握手推送的现有生成逻辑，不重写：op 81 名册
 *   [liveLobbyRoster]、op 72 [liveSessionEntries]、op 122
 *   [UserDynamicInfoValue]（本机 Lucci）、op 87 [LobbyRooms.roomList]
 *   （实时快照，沿用现有 RoomList 编码，不碰 f1~f4/tail 字段语义）、
 *   op 86 空增量 [RoomListUpdate]（见下）。
 * - op 86 周期包是**空增量**（仅 `Encode2(0) + Encode2(0)`，无变化心跳）：
 *   真实房间增删改由 [LobbyRooms.publish]/[update]/[remove] 在事件发生时
 *   立即下发，周期轮里没有可补的差分；空包按文档线格式合法（两段均可独立
 *   为空），客户端读完两个 0 计数后照常刷新列表 UI，不改任何房间状态。
 */
object LobbyPeriodicPush {

    /** 大厅期周期推送间隔（秒），见上方“推送节拍”说明：30 秒为保守假设，非实测值。 */
    const val INTERVAL_SECONDS: Long = 30L

    @Volatile
    private var scheduled: ScheduledFuture<*>? = null

    /**
     * 启动全局周期推送任务（幂等：已在运行则直接返回）。
     * [scheduler] 与 [intervalSeconds] 仅供单元测试注入短间隔/测试线程池；
     * 线上默认跑在 [NettyServer.workerGroup] 的 EventLoop 上。
     */
    @Synchronized
    fun start(
        scheduler: ScheduledExecutorService = NettyServer.workerGroup.next(),
        intervalSeconds: Long = INTERVAL_SECONDS,
    ) {
        if (scheduled?.isCancelled == false) return
        scheduled = scheduler.scheduleAtFixedRate(
            {
                runCatching { pushOnce() }
                    .onFailure { Logger.error(it) { "[LobbyPush] 周期推送失败: ${it.message}" } }
            },
            intervalSeconds,
            intervalSeconds,
            TimeUnit.SECONDS,
        )
        Logger.info("[LobbyPush] 大厅周期推送已启动，间隔 ${intervalSeconds}s (op 81/72/122/87/86)")
    }

    /** 停止周期推送任务（幂等）；已排程但未执行的轮次不会再跑。 */
    @Synchronized
    fun stop() {
        scheduled?.cancel(false)
        scheduled = null
    }

    /** 周期推送任务是否在运行（供诊断/测试）。 */
    fun isRunning(): Boolean = scheduled?.isCancelled == false

    /**
     * 对当前全部大厅期连线推一轮 5 个包。
     *
     * 全局量（op 72 用户列表、op 87 房间列表、op 86 空增量）每轮只生成一次；
     * 逐连接量（op 81 名册含本人置顶、op 122 本机 Lucci）按各连接玩家生成。
     * 单个连接发送失败不影响其他连接（逐连接捕获并记 warn）。
     */
    fun pushOnce() {
        val clients = ClientSocket.lobbyClients()
        if (clients.isEmpty()) return
        val sessionList = SessionList(liveSessionEntries())
        val roomList = LobbyRooms.roomList()
        val noChange = RoomListUpdate()
        for (client in clients) {
            val player = client.player ?: continue
            runCatching {
                client.send(
                    JoinSessionResult(liveLobbyRoster(player.charName, player.userId)),
                    sessionList,
                    UserDynamicInfoValue(0, player.lucci),
                    roomList,
                    noChange,
                )
            }.onFailure {
                Logger.warn(it) { "[LobbyPush] 向 ${player.charName} 推送失败: ${it.message}" }
            }
        }
    }
}
