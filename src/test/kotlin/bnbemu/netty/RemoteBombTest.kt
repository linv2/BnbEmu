package bnbemu.netty

import bnbemu.domain.PlayerProfile
import bnbemu.handler.battle.SetBomberEventReq
import bnbemu.packet.battle.SetBombState
import bnbemu.packet.battle.SetBomberEvent
import bnbemu.server.BattleSession
import bnbemu.server.Room
import bnbemu.server.sim.SimConfig
import bnbemu.service.PlayerService
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * 遥控水泡手动引爆回归测试（C→S op 106 bombFlags & 0x40，ItemAttr action 28）。
 *
 * 背景（docs/agents-notes-battle.md 道具表第 4 条）：服务端此前只认 0x20 发射位，
 * 0x40 也照常挂 2.8s 引信，遥控泡会自己提前炸。现在 0x40 挂起引信（永不到期），
 * 只等手动引爆（[BattleSession.detonateRemoteBomb]，调试命令 `!detonate [slot]`）。
 *
 * 客户端触发方式（2026-12-11 上午 REA 反编译确认，见 ~/workspace/rea/remote-bomb-findings.md）：
 * 再按一次道具键就是重发 op 106/0x40（bombToken 递增），无专用引爆包；服务端以自身状态区分，
 * 槽位已有未引爆遥控泡时收到 op 106/0x40 = 引爆（[SetBomberEventReq]），否则 = 放下。
 * 本文件测服务端侧：挂起、手动引爆广播、互斥（不二次引爆）、重复 op 106 即引爆。
 */
class RemoteBombTest {

    private val firstServerBombId = SimConfig.SERVER_BOMB_ID_FIRST

    private fun encode(pkt: PKT): ByteArray {
        val buf = Unpooled.buffer()
        pkt.encode(SendPacketBase(buf))
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    /** 找一个非钉子格放泡：钉子格会把 expireAt 改回 nowMs（落钉即爆），会干扰挂起断言。 */
    private fun pickNonPinCell(battle: BattleSession): Pair<Int, Int> {
        for (row in 1..11) {
            for (col in 1..13) {
                if (!battle.sim.board.isPinTileAt(row, col)) return row to col
            }
        }
        error("no non-pin cell on this map")
    }

    /** C→S op 106 放泡 body（11B 定长部分）。flags 低 4 位 = 威力，0x40 = 遥控泡。 */
    private fun bombBody(row: Int, col: Int, token: Int, flags: Int): ByteArray {
        val buf = Unpooled.buffer()
        with(SendPacketBase(buf)) {
            Encode2(0)      // contextSlot
            Encode1(0)      // slotId
            Encode4(token)  // bombToken
            Encode1(row)    // originGridX
            Encode1(col)    // originGridY
            Encode1(0)      // isSquareExplosion
            Encode1(flags)  // bombFlags
        }
        return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
    }

    private fun runBattle(assertions: (BattleSession, EmbeddedChannel, ClientSocket) -> Unit) {
        val cs = ClientSocket()
        val ch = EmbeddedChannel(cs)
        val room = Room.enter(Room(executor = ch.eventLoop()))
        try {
            val tester = PlayerService.registerProfile(PlayerProfile(userId = 1, username = "tester", charName = "tester"))
            room.slots[0].assignHuman(tester.userId, cs)
            val battle = room.startGame()
            ch.outboundMessages().clear()
            assertions(battle, ch, cs)
        } finally {
            Room.leave()
            ch.finish()
        }
    }

    private fun placeBomb(ch: EmbeddedChannel, cs: ClientSocket, battle: BattleSession, flags: Int, token: Int = 40): Int {
        val (row, col) = pickNonPinCell(battle)
        with(SetBomberEventReq) { Unpooled.wrappedBuffer(bombBody(row, col, token, flags)).handle(cs) }
        assertNotNull(battle.getBomb(firstServerBombId), "放泡必须注册成功")
        return firstServerBombId
    }

    private fun sentPackets(ch: EmbeddedChannel): List<String> =
        ch.outboundMessages().toList().map { encode(it as PKT).toHexString() }

    @Test
    fun testRemoteBombDoesNotAutoDetonate() {
        runBattle { battle, ch, cs ->
            val bombId = placeBomb(ch, cs, battle, flags = 0x41)
            assertTrue(battle.getBomb(bombId)!!.isRemote, "0x40 必须记为遥控泡")
            assertTrue(battle.hasPendingRemoteBomb(0), "应有待引爆的遥控泡")
            // op139 回显一包后清空，只看推进时间后有没有多余广播
            ch.outboundMessages().clear()

            // 推进 10 秒（远超 2.8s 引信）：遥控泡必须还在，且一包 op138 都没发
            ch.advanceTimeBy(10_000L, TimeUnit.MILLISECONDS)
            ch.runPendingTasks()
            assertNotNull(battle.getBomb(bombId), "遥控泡挂起引信，10 秒后也不得自动引爆")
            assertTrue(battle.hasPendingRemoteBomb(0))
            assertTrue(sentPackets(ch).isEmpty(), "挂起期间不得广播任何引爆包")
        }
    }

    @Test
    fun testManualDetonationBroadcastsState0Once() {
        runBattle { battle, ch, cs ->
            val bombId = placeBomb(ch, cs, battle, flags = 0x41)
            ch.outboundMessages().clear()

            assertTrue(battle.detonateRemoteBomb(0), "应引爆待命的遥控泡")
            assertNull(battle.getBomb(bombId), "引爆后水泡必须从仿真池移除")
            assertFalse(battle.hasPendingRemoteBomb(0))
            assertEquals(
                listOf(encode(SetBombState(bombId, state = 0)).toHexString()),
                sentPackets(ch),
                "手动引爆只下一包 op138 state=0，不补 state=1（遥控泡已由 op139 激活）",
            )

            // 第二次触发：已无待引爆的泡，不得再发包
            ch.outboundMessages().clear()
            assertFalse(battle.detonateRemoteBomb(0), "重复引爆必须返回 false")
            assertTrue(sentPackets(ch).isEmpty(), "重复引爆不得再广播")
        }
    }

    @Test
    fun testDetonationSkipsTickRedetonation() {
        runBattle { battle, ch, cs ->
            val bombId = placeBomb(ch, cs, battle, flags = 0x41)
            assertTrue(battle.detonateRemoteBomb(0))
            ch.outboundMessages().clear()

            // 引爆后再推进 10 秒：onTick 找不到这颗泡，不得二次引爆
            ch.advanceTimeBy(10_000L, TimeUnit.MILLISECONDS)
            ch.runPendingTasks()
            assertNull(battle.getBomb(bombId))
            assertTrue(
                sentPackets(ch).none { it == encode(SetBombState(bombId, state = 0)).toHexString() },
                "已引爆的泡不得由 onTick 二次引爆",
            )
        }
    }

    @Test
    fun testNormalBombStillExpires() {
        runBattle { battle, ch, cs ->
            val bombId = placeBomb(ch, cs, battle, flags = 0x01)
            assertFalse(battle.getBomb(bombId)!!.isRemote, "普通泡不得记为遥控泡")
            assertFalse(battle.hasPendingRemoteBomb(0))
            ch.outboundMessages().clear()

            // 2.8s 引信到期必须引爆（回归守护：挂起逻辑不得影响普通泡）
            ch.advanceTimeBy(3_000L, TimeUnit.MILLISECONDS)
            ch.runPendingTasks()
            assertNull(battle.getBomb(bombId), "普通泡 2.8s 后必须引爆移除")
            assertTrue(
                sentPackets(ch).contains(encode(SetBombState(bombId, state = 0)).toHexString()),
                "普通泡到期必须广播 op138 state=0",
            )
        }
    }

    @Test
    fun testDetonateWithNoRemoteBombReturnsFalse() {
        runBattle { battle, ch, cs ->
            assertFalse(battle.detonateRemoteBomb(0), "没有遥控泡时引爆必须返回 false")

            // 只有普通泡时也不能引爆它
            placeBomb(ch, cs, battle, flags = 0x01)
            assertFalse(battle.detonateRemoteBomb(0), "普通泡不得被手动引爆接口炸掉")
            assertNotNull(battle.getBomb(firstServerBombId), "普通泡必须还在")

            // 越界槽位
            assertFalse(battle.detonateRemoteBomb(99), "越界槽位引爆必须返回 false")
        }
    }

    @Test
    fun testRepeatOp106DetonatesInsteadOfPlacing() {
        runBattle { battle, ch, cs ->
            val bombId = placeBomb(ch, cs, battle, flags = 0x41)
            assertTrue(battle.hasPendingRemoteBomb(0))
            ch.outboundMessages().clear()

            // 第二次按道具键：客户端重发 op 106/0x40（bombToken 递增），服务端解释为手动引爆
            val (row2, col2) = pickNonPinCell(battle)
            with(SetBomberEventReq) {
                Unpooled.wrappedBuffer(bombBody(row2, col2, 41, 0x41)).handle(cs)
            }
            assertNull(battle.getBomb(bombId), "重复 op 106/0x40 必须引爆已有遥控泡，而不是再放一颗")
            assertFalse(battle.hasPendingRemoteBomb(0))
            assertEquals(
                listOf(encode(SetBombState(bombId, state = 0)).toHexString()),
                sentPackets(ch),
                "重复 op 106/0x40 只下一包 op138 state=0，不回 op139、不放新泡",
            )
        }
    }

    @Test
    fun testRemoteBombReplyEchoesFlags() {
        runBattle { battle, ch, cs ->
            val (row, col) = pickNonPinCell(battle)
            with(SetBomberEventReq) {
                Unpooled.wrappedBuffer(bombBody(row, col, 40, 0x41)).handle(cs)
            }
            val replies = sentPackets(ch)
            assertEquals(1, replies.size, "遥控泡只回 op139 一包，不排程落地激活")
            assertFalse(battle.launchedBombActivationPending(firstServerBombId), "遥控泡不是发射泡，不排程 state=1")
            assertEquals(
                encode(
                    SetBomberEvent(
                        slotId = 0,
                        originGridX = row,
                        originGridY = col,
                        bombToken = 40,
                        bombId = firstServerBombId,
                        contextSlot = 0,
                        bombFlags = 0x41,
                    ),
                ).toHexString(),
                replies[0],
                "op139 必须原样回显 bombFlags=0x41",
            )
        }
    }
}
