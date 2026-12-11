package bnbemu.netty

import bnbemu.codec.decodeName
import bnbemu.domain.PlayerProfile
import bnbemu.packet.ClientStage
import bnbemu.server.LobbyPeriodicPush
import bnbemu.server.LobbyRooms
import bnbemu.server.Room
import bnbemu.service.PlayerService
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 大厅期周期推送（S→C op 81/72/122/87/86）回归测试。
 *
 * 覆盖：
 *  - pushOnce 给每个大厅期连接按 [81, 72, 122, 87, 86] 顺序推一轮，
 *    其中 op 86 是空增量（两个 0 计数）、op 122 带本机 Lucci；
 *  - 房间期（stage 12）连接收不到推送，回大厅后下一轮恢复；
 *  - 新玩家加入后，下一轮的名册（op 81）与用户列表（op 72）立即包含他；
 *  - 断线连接收不到推送，pushOnce 不抛异常；
 *  - start/stop 幂等：重复 start 只排一个任务，stop 后任务取消。
 *
 * 注意：本测试直接调 [LobbyPeriodicPush.pushOnce]（确定性，不依赖真实
 * 时钟）；定时器本身只测“排程了一次、能手动触发、能取消”，不 sleep 等
 * 真实 30 秒间隔（间隔值见 LobbyPeriodicPush.INTERVAL_SECONDS）。
 */
class LobbyPeriodicPushTest {

    @BeforeEach
    fun setUp() {
        Room.leave()
        LobbyRooms.clear()
        LobbyPeriodicPush.stop()
    }

    @AfterEach
    fun tearDown() {
        Room.leave()
        LobbyRooms.clear()
        LobbyPeriodicPush.stop()
    }

    private fun newClient(
        userId: Int,
        username: String,
        charName: String,
        stage: ClientStage = ClientStage.Lobby,
        lucci: Int = 5000,
    ): Triple<EmbeddedChannel, ClientSocket, PlayerProfile> {
        val profile = PlayerService.registerProfile(PlayerProfile(userId, username, charName))
        profile.lucci = lucci
        val cs = ClientSocket().apply {
            playerId = profile.userId
            this.stage = stage.value
        }
        val ch = EmbeddedChannel(cs)
        return Triple(ch, cs, profile)
    }

    private fun readAll(ch: EmbeddedChannel): List<PKT> =
        generateSequence { ch.readOutbound<PKT>() }.toList()

    private fun op(pkt: PKT): Int = OpcodeManager.getSendOp(pkt::class.java)

    private fun ops(ch: EmbeddedChannel): List<Int> = readAll(ch).map(::op)

    /** 解码 op 81 名册里的角色名（E4 人数 + N×[E1 槽位 E4 账号 E2 名长 令牌]）。 */
    private fun decodeRosterNames(pkt: PKT): List<String> {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        val count = buf.Decode4
        return (0 until count).map {
            buf.Decode1 // slot
            buf.Decode4 // accountId
            val len = buf.Decode2
            val token = ByteArray(len).also { buf.readBytes(it) }
            decodeName(token)
        }.also {
            assertEquals(0, buf.readableBytes(), "op 81 编码必须被完整消费")
        }
    }

    /** 解码 op 72 用户列表的条目数（E2(0) + E1 条数 + 条目，每条以 E2 名长开头）。 */
    private fun decodeSessionListCount(pkt: PKT): Int {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        assertEquals(0, buf.Decode2)
        return buf.Decode1
    }

    /** 解码 op 122（E1 key + E4 value）。 */
    private fun decodeDynamicValue(pkt: PKT): Pair<Int, Int> {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        val key = buf.Decode1
        val value = buf.Decode4
        assertEquals(0, buf.readableBytes(), "op 122 编码必须被完整消费")
        return key to value
    }

    /** 解码 op 86 的两个计数（E2 更新条数 + E2 增删条数）。 */
    private fun decodeUpdateCounts(pkt: PKT): Pair<Int, Int> {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        val updates = buf.Decode2
        val addRemoves = buf.Decode2
        assertEquals(0, buf.readableBytes(), "空 op 86 必须只有 4 字节载荷")
        return updates to addRemoves
    }

    @Test
    fun `pushOnce sends all five packets in order to each lobby client`() {
        val (chA, _, _) = newClient(9901, "push_u1", "Alice")
        val (chB, _, _) = newClient(9902, "push_u2", "Bobby")
        try {
            LobbyPeriodicPush.pushOnce()

            assertEquals(listOf(81, 72, 122, 87, 86), ops(chA))
            assertEquals(listOf(81, 72, 122, 87, 86), ops(chB))
        } finally {
            chA.finishAndReleaseAll()
            chB.finishAndReleaseAll()
        }
    }

    @Test
    fun `pushOnce carries live roster lucci and empty op86`() {
        val (chA, _, _) = newClient(9911, "push_u3", "Alice", lucci = 5000)
        val (chB, _, _) = newClient(9912, "push_u4", "Bobby", lucci = 7000)
        try {
            LobbyPeriodicPush.pushOnce()

            val packetsA = readAll(chA)
            assertEquals(listOf(81, 72, 122, 87, 86), packetsA.map(::op))

            // op 81 名册含两位真实玩家（顺序按 activeSockets 迭代，不保证；
            // 只断言集合；名字以令牌解码核对）。
            val roster = decodeRosterNames(packetsA.single { op(it) == 81 })
            assertEquals(setOf("Alice", "Bobby"), roster.toSet())
            assertEquals(2, roster.size)

            // op 72 用户列表条目数 = 在线真人（不含抓包样本回落的 8 人）。
            assertEquals(2, decodeSessionListCount(packetsA.single { op(it) == 72 }))

            // op 122 是本机 Lucci：A 收到自己的 5000，不是 B 的 7000。
            assertEquals(0 to 5000, decodeDynamicValue(packetsA.single { op(it) == 122 }))

            // op 86 周期包是空增量：两个计数都为 0，真实变化走 LobbyRooms 即时下发。
            assertEquals(0 to 0, decodeUpdateCounts(packetsA.single { op(it) == 86 }))

            // B 的 op 122 是自己的 Lucci。
            val packetsB = readAll(chB)
            assertEquals(0 to 7000, decodeDynamicValue(packetsB.single { op(it) == 122 }))
        } finally {
            chA.finishAndReleaseAll()
            chB.finishAndReleaseAll()
        }
    }

    @Test
    fun `room stage clients are excluded until they return to lobby`() {
        val (roomCh, roomClient, _) = newClient(9921, "push_u5", "Roomie", stage = ClientStage.Room)
        val (lobbyCh, _, _) = newClient(9922, "push_u6", "Lobbyist")
        try {
            LobbyPeriodicPush.pushOnce()
            assertTrue(readAll(roomCh).isEmpty(), "房间期连接不应收到大厅周期推送")
            assertEquals(listOf(81, 72, 122, 87, 86), ops(lobbyCh))

            // 回到大厅后，下一轮恢复推送。
            roomClient.stage = ClientStage.Lobby.value
            LobbyPeriodicPush.pushOnce()
            assertEquals(listOf(81, 72, 122, 87, 86), ops(roomCh))
        } finally {
            roomCh.finishAndReleaseAll()
            lobbyCh.finishAndReleaseAll()
        }
    }

    @Test
    fun `roster and user list refresh when a player joins`() {
        val (chA, _, _) = newClient(9931, "push_u7", "Alice")
        try {
            LobbyPeriodicPush.pushOnce()
            val first = readAll(chA)
            assertEquals(listOf("Alice"), decodeRosterNames(first.single { op(it) == 81 }))
            assertEquals(1, decodeSessionListCount(first.single { op(it) == 72 }))

            val (chB, _, _) = newClient(9932, "push_u8", "Bobby")
            try {
                LobbyPeriodicPush.pushOnce()
                val second = readAll(chA)
                val roster2 = decodeRosterNames(second.single { op(it) == 81 })
                assertEquals(setOf("Alice", "Bobby"), roster2.toSet())
                assertEquals(2, roster2.size)
                assertEquals(2, decodeSessionListCount(second.single { op(it) == 72 }))
            } finally {
                chB.finishAndReleaseAll()
            }
        } finally {
            chA.finishAndReleaseAll()
        }
    }

    @Test
    fun `disconnected clients are skipped without failing the push`() {
        val (chA, _, _) = newClient(9941, "push_u9", "Alice")
        val (chB, _, _) = newClient(9942, "push_u10", "Bobby")
        try {
            chB.finishAndReleaseAll()
            LobbyPeriodicPush.pushOnce()
            assertEquals(listOf(81, 72, 122, 87, 86), ops(chA))
        } finally {
            chA.finishAndReleaseAll()
        }
    }

    @Test
    fun `pushOnce with no lobby clients is a no-op`() {
        LobbyPeriodicPush.pushOnce()
    }

    @Test
    fun `start is idempotent and stop cancels the task`() {
        val executor = ScheduledThreadPoolExecutor(1)
        // JDK 默认 cancel(false) 后任务仍留在队列直到延迟到期才移除；
        // 开 removeOnCancelPolicy 才能用队列长度断言“已取消无残留”。
        executor.setRemoveOnCancelPolicy(true)
        val capturing = CapturingScheduler(executor)
        try {
            assertFalse(LobbyPeriodicPush.isRunning())
            LobbyPeriodicPush.start(capturing, intervalSeconds = 30)
            assertTrue(LobbyPeriodicPush.isRunning())
            assertNotNull(capturing.captured, "start 必须向调度器提交周期任务")

            // 重复 start 不应再排一个任务。
            val firstTask = capturing.captured
            LobbyPeriodicPush.start(capturing, intervalSeconds = 30)
            assertTrue(LobbyPeriodicPush.isRunning())
            assertEquals(1, executor.queue.size, "重复 start 只能保留一个周期任务")
            assertEquals(firstTask, capturing.captured)

            // 手动触发捕获到的任务，等价于一轮推送（不等待真实 30 秒）。
            val (ch, _, _) = newClient(9951, "push_u11", "Alice")
            try {
                capturing.captured!!.run()
                assertEquals(listOf(81, 72, 122, 87, 86), ops(ch))
            } finally {
                ch.finishAndReleaseAll()
            }

            LobbyPeriodicPush.stop()
            assertFalse(LobbyPeriodicPush.isRunning())
            assertEquals(0, executor.queue.size, "stop 后调度器队列应为空")
        } finally {
            LobbyPeriodicPush.stop()
            executor.shutdownNow()
        }
    }

    /** 捕获 scheduleAtFixedRate 提交的任务，供测试手动触发（不等待真实间隔）。 */
    private class CapturingScheduler(
        private val delegate: ScheduledExecutorService,
    ) : ScheduledExecutorService by delegate {
        var captured: Runnable? = null

        override fun scheduleAtFixedRate(
            command: Runnable,
            initialDelay: Long,
            period: Long,
            unit: TimeUnit,
        ): ScheduledFuture<*> {
            captured = command
            return delegate.scheduleAtFixedRate(command, initialDelay, period, unit)
        }
    }
}
