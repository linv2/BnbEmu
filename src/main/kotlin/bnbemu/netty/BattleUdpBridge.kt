package bnbemu.netty

import bnbemu.codec.CRC8
import bnbemu.domain.MAX_SESSION_SLOTS
import bnbemu.server.BattleActor
import bnbemu.server.BattleSession
import bnbemu.server.Room
import bnbemu.utils.ServerConfig
import bnbemu.utils.debugMode
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.socket.DatagramPacket
import org.tinylog.kotlin.Logger
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 局内 UDP Peer 协议编解码器（对应 CA.exe `CUDPPeerMan::Recv` `sub_6E3D27` 与
 * `CGameStage::OnUDPPacket` `sub_54C3E8` / `CSendPacketUDP` degree=0）。
 *
 * 帧分层：
 * 1. 外层 MTUDP：`[u8 totalLen][payload][u8 crc8]`（`totalLen = payload.size + 1`，全帧 CRC8 余数为 0）；
 * 2. Peer 头 2B：`[0x00, slot]` 为保活探测，`[0x01, senderSlot]` 后跟内层局内数据包；
 * 3. 内层明文包（degree=0）：
 *    - `u16 BE type == 0`（8B）：`[u16 0][u8 check][u32 LE packed][u8 seq]`
 *    - `u16 BE type == 3`（26B）：`[u16 3][u8 check][u32 LE packed][16B vel][u8 s1][u8 s2][u8 seq]`
 *    其中：
 *    - `check  = (sessionKey & 0xFF) ^ (userId & 0xFF)`
 *    - `packed = (slot & 0xF) | ((posX & 0x3FF) << 4) | ((posY & 0x3FF) << 14) | ((action & 0xFF) << 24)`
 */
object BattleUdpCodec {
    const val PEER_TYPE_PROBE = 0
    const val PEER_TYPE_DATA = 1

    const val INNER_TYPE_MOVE = 0
    const val INNER_TYPE_MOVE_VEL = 3

    const val MOVE_PACKET_LEN = 8
    const val MOVE_VEL_PACKET_LEN = 26

    sealed interface DecodedPeerFrame {
        data class Probe(val slotId: Int) : DecodedPeerFrame
        data class Move(
            val senderSlot: Int,
            val innerType: Int,
            val check: Int,
            val slotId: Int,
            val posX: Int,
            val posY: Int,
            val action: Int,
            val seq: Int,
        ) : DecodedPeerFrame
        data class OtherData(val senderSlot: Int, val innerType: Int) : DecodedPeerFrame
    }

    fun computeCheckByte(sessionKey: Int, userId: Int): Int =
        (sessionKey xor userId) and 0xFF

    fun packPositionWord(slotId: Int, posX: Int, posY: Int, action: Int): Int =
        (slotId and 0xF) or
            ((posX and 0x3FF) shl 4) or
            ((posY and 0x3FF) shl 14) or
            ((action and 0xFF) shl 24)

    fun wrapMtudpFrame(payload: ByteArray): ByteArray {
        require(payload.size in 1..254) { "MTUDP payload size out of range: ${payload.size}" }
        val totalLen = payload.size + 1
        val out = ByteArray(payload.size + 2)
        out[0] = totalLen.toByte()
        payload.copyInto(out, destinationOffset = 1)
        val buf = Unpooled.wrappedBuffer(out, 0, payload.size + 1)
        val crc = CRC8.UpdateCRC(dwCrcKey = 0, buf, Size = payload.size + 1)
        out[payload.size + 1] = crc.toByte()
        return out
    }

    fun encodeProbeFrame(slotId: Int): ByteArray =
        wrapMtudpFrame(byteArrayOf(PEER_TYPE_PROBE.toByte(), (slotId and 0xFF).toByte()))

    fun encodeMoveFrame(
        slotId: Int,
        userId: Int,
        posX: Int,
        posY: Int,
        action: Int,
        seq: Int,
        sessionKey: Int = 0,
    ): ByteArray {
        val packed = packPositionWord(slotId, posX, posY, action)
        val payload = ByteArray(2 + MOVE_PACKET_LEN)
        payload[0] = PEER_TYPE_DATA.toByte()
        payload[1] = (slotId and 0xFF).toByte()
        // u16 BE innerType = 0
        payload[2] = 0
        payload[3] = 0
        // u8 check
        payload[4] = computeCheckByte(sessionKey, userId).toByte()
        // u32 LE packed (sub_78D140 memcpy / sub_78F1C0 read)
        payload[5] = (packed and 0xFF).toByte()
        payload[6] = ((packed ushr 8) and 0xFF).toByte()
        payload[7] = ((packed ushr 16) and 0xFF).toByte()
        payload[8] = ((packed ushr 24) and 0xFF).toByte()
        // u8 seq
        payload[9] = (seq and 0xFF).toByte()
        return wrapMtudpFrame(payload)
    }

    /** 解析一个 UDP datagram 中包含的所有合法 MTUDP 帧（遵循客户端 CRC 失败即丢弃余部的约定）。 */
    fun decodeDatagram(raw: ByteArray): List<DecodedPeerFrame> {
        val results = mutableListOf<DecodedPeerFrame>()
        var offset = 0
        while (offset < raw.size) {
            if (raw.size - offset < 2) break
            val totalLen = raw[offset].toInt() and 0xFF
            val frameLen = totalLen + 1
            if (totalLen < 2 || offset + frameLen > raw.size) break

            val frameBuf = Unpooled.wrappedBuffer(raw, offset, frameLen)
            if (CRC8.UpdateCRC(dwCrcKey = 0, frameBuf, Size = frameLen) != 0) break

            val payloadLen = totalLen - 1
            decodePeerPayload(raw, offset + 1, payloadLen)?.let { results += it }
            offset += frameLen
        }
        return results
    }

    private fun decodePeerPayload(raw: ByteArray, start: Int, len: Int): DecodedPeerFrame? {
        if (len < 2) return null
        val peerType = raw[start].toInt() and 0xFF
        val peerSlot = raw[start + 1].toInt() and 0xFF
        return when (peerType) {
            PEER_TYPE_PROBE -> DecodedPeerFrame.Probe(slotId = peerSlot)
            PEER_TYPE_DATA -> {
                val innerStart = start + 2
                val innerLen = len - 2
                if (innerLen < 2) return null
                val innerType = ((raw[innerStart].toInt() and 0xFF) shl 8) or (raw[innerStart + 1].toInt() and 0xFF)
                when {
                    innerType == INNER_TYPE_MOVE && innerLen == MOVE_PACKET_LEN -> {
                        val check = raw[innerStart + 2].toInt() and 0xFF
                        val packed = readIntLE(raw, innerStart + 3)
                        val seq = raw[innerStart + 7].toInt() and 0xFF
                        DecodedPeerFrame.Move(
                            senderSlot = peerSlot,
                            innerType = innerType,
                            check = check,
                            slotId = packed and 0xF,
                            posX = (packed ushr 4) and 0x3FF,
                            posY = (packed ushr 14) and 0x3FF,
                            action = (packed ushr 24) and 0xFF,
                            seq = seq,
                        )
                    }
                    innerType == INNER_TYPE_MOVE_VEL && innerLen == MOVE_VEL_PACKET_LEN -> {
                        val check = raw[innerStart + 2].toInt() and 0xFF
                        val packed = readIntLE(raw, innerStart + 3)
                        val seq = raw[innerStart + 25].toInt() and 0xFF
                        DecodedPeerFrame.Move(
                            senderSlot = peerSlot,
                            innerType = innerType,
                            check = check,
                            slotId = packed and 0xF,
                            posX = (packed ushr 4) and 0x3FF,
                            posY = (packed ushr 14) and 0x3FF,
                            action = (packed ushr 24) and 0xFF,
                            seq = seq,
                        )
                    }
                    else -> DecodedPeerFrame.OtherData(senderSlot = peerSlot, innerType = innerType)
                }
            }
            else -> null
        }
    }

    private fun readIntLE(raw: ByteArray, offset: Int): Int =
        (raw[offset].toInt() and 0xFF) or
            ((raw[offset + 1].toInt() and 0xFF) shl 8) or
            ((raw[offset + 2].toInt() and 0xFF) shl 16) or
            ((raw[offset + 3].toInt() and 0xFF) shl 24)
}

/**
 * 单机版局内 UDP 通道桥接器：
 * - 为每个槽位 `0..7` 绑定独立本地 UDP 端口（`3840 + slotId`），避免多 Bot 共用同一 `IP:port` 时
 *   触发客户端 `CUDPPeerMan::AddPeer` (`sub_6E403E`) 同址合并逻辑导致后续 Bot 槽被静默丢包；
 * - 既可从端口 `3839` 的登录/开局 UDP 注册包提前学习真人客户端 UDP 端口，也可从 `3840..3847`
 *   收到真人 Probe / Move 包时自动刷新并实时回写位置到 [bnbemu.server.BattleSession]；
 * - 为服务端 Bot 提供从对应槽位源端口发送 Probe 保活与 Move 位置包给真人客户端的统一出口。
 */
@ChannelHandler.Sharable
object BattleUdpBridge : SimpleChannelInboundHandler<DatagramPacket>() {
    const val DEFAULT_BATTLE_UDP_PORT = 3840

    val basePort: Int
        get() = ServerConfig.current.network.battleUdpBasePort

    /** 所有局内 Bot 槽位监听的本地 UDP 端口（默认 3840..3847，可由 Config.yaml network.battleUdpBasePort 配置）。 */
    val BATTLE_UDP_PORTS: List<Int>
        get() = (0 until MAX_SESSION_SLOTS).map { basePort + it }

    fun portForSlot(slotId: Int): Int = basePort + (slotId and 7)

    /** 局内 Bot UDP 宿主机 IPv4 四元组（默认 127.0.0.1，可由 Config.yaml network.battleUdpHost 配置）。 */
    fun configuredHostOctets(): IntArray {
        val raw = ServerConfig.current.network.battleUdpHost.trim()
        val parts = raw.split('.')
        if (parts.size == 4) {
            val octets = parts.mapNotNull { it.toIntOrNull()?.takeIf { v -> v in 0..255 } }
            if (octets.size == 4) return octets.toIntArray()
        }
        return intArrayOf(127, 0, 0, 1)
    }

    private val channelsByPort = ConcurrentHashMap<Int, Channel>()

    @Volatile
    private var defaultChannel: Channel? = null

    @Volatile
    var humanEndpoint: InetSocketAddress? = null
        private set

    /**
     * 按账号 userId 登记的真人 UDP 端点（多人模式用）。
     * 单人模式只用 [humanEndpoint]（最后一次发包人）；多人时 Bot 的
     * Probe/Move 必须发给房间内**每一个**真人，不能只发给最后一个人。
     * 端点来源：3839 握手包带的 userId、或 3840+ 帧按槽位反查的 userId。
     */
    private val endpointsByUserId = ConcurrentHashMap<Int, InetSocketAddress>()

    /** 指定房间内所有真人玩家的 UDP 端点（按槽位顺序）；学不到时回落单人端点。 */
    fun humanEndpointsForRoom(room: Room): List<InetSocketAddress> {
        val battle = room.battle ?: return listOfNotNull(humanEndpoint)
        val endpoints = (0 until MAX_SESSION_SLOTS).mapNotNull { slotId ->
            val actor = battle.slotState(slotId)?.actor
            if (actor is BattleActor.Human) endpointsByUserId[actor.userId] else null
        }
        return endpoints.ifEmpty { listOfNotNull(humanEndpoint) }
    }

    private val loggedFirstRecv = AtomicBoolean(false)
    private val loggedFirstSend = AtomicBoolean(false)
    private val loggedNatFallback = AtomicBoolean(false)

    /** 3839 握手通道（客户端 NAT 映射的回程端口），局内帧不通时 Bot 帧的兜底出口。 */
    @Volatile
    private var handshakeChannel: Channel? = null

    /** 最近一次收到真人局内帧（3840+）的时刻；0 = 本局从未收到。 */
    @Volatile
    var lastHumanBattleFrameAtMs: Long = 0L
        private set

    fun registerHandshakeChannel(ch: Channel) {
        handshakeChannel = ch
    }

    /**
     * 是否需要 NAT 兜底：开局后真人局内帧迟迟不来（2026-12-12 实测：3839 握手
     * 正常学到端点，但 3840+ 一帧未到，Bot 移动帧从 3840+slot 发出被客户端
     * NAT/代理丢弃，Bot 看起来站着不动），此时 Bot 探测/移动帧同时从 3839
     * 握手端口补发一份——那是客户端主动发过包、NAT 映射必然放行的回程端口，
     * 客户端接收侧有按来源现建对端连接的路径（见 human-move-send-findings §6）。
     */
    fun needsNatFallback(nowMs: Long = System.currentTimeMillis()): Boolean =
        lastHumanBattleFrameAtMs == 0L || nowMs - lastHumanBattleFrameAtMs > NAT_FALLBACK_STALE_MS

    /** 按 userId 记录的最近真人局内帧时刻。异地双人时一人帧到达不能关掉另一人的兜底：
     *  2026-12-13 实测 slot0 帧正常、slot1（异地）只有 3839 握手，中继帧从 3840 发出
     *  被其 NAT 丢弃且不回发，双方互看不到移动。兜底必须按接收人判断。 */
    private val lastBattleFrameByUserId = ConcurrentHashMap<Int, Long>()

    fun needsNatFallbackFor(userId: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = lastBattleFrameByUserId[userId] ?: return true
        return nowMs - last > NAT_FALLBACK_STALE_MS
    }

    private fun sendViaHandshakeFallback(bytes: ByteArray, addr: InetSocketAddress, userId: Int? = null) {
        val needed = if (userId != null) needsNatFallbackFor(userId) else needsNatFallback()
        if (!needed) return
        val ch = handshakeChannel?.takeIf { it.isActive } ?: return
        if (loggedNatFallback.compareAndSet(false, true)) {
            Logger.warn("[BattleUDP] 真人局内帧未达，Bot 帧同时从 3839 握手端口兜底补发 -> $addr")
        }
        ch.writeAndFlush(DatagramPacket(Unpooled.wrappedBuffer(bytes.copyOf()), addr))
    }

    override fun channelActive(ctx: ChannelHandlerContext) {
        val ch = ctx.channel()
        defaultChannel = ch
        val localPort = (ch.localAddress() as? InetSocketAddress)?.port
        if (localPort != null) {
            channelsByPort[localPort] = ch
        }
        super.channelActive(ctx)
    }

    override fun channelInactive(ctx: ChannelHandlerContext) {
        val ch = ctx.channel()
        val localPort = (ch.localAddress() as? InetSocketAddress)?.port
        if (localPort != null) {
            channelsByPort.remove(localPort, ch)
        }
        if (defaultChannel === ch) defaultChannel = channelsByPort.values.firstOrNull()
        super.channelInactive(ctx)
    }

    fun resetSessionEndpoints() {
        humanEndpoint = null
        endpointsByUserId.clear()
        resetBattleLogFlags()
    }

    fun resetBattleLogFlags() {
        loggedFirstRecv.set(false)
        loggedFirstSend.set(false)
        loggedNatFallback.set(false)
        lastHumanBattleFrameAtMs = 0L
        lastBattleFrameByUserId.clear()
    }

    /** 真人局内帧（3840+）到达时调用，关闭 NAT 兜底补发。 */
    fun noteHumanBattleFrame(nowMs: Long = System.currentTimeMillis(), userId: Int? = null) {
        lastHumanBattleFrameAtMs = nowMs
        if (userId != null) lastBattleFrameByUserId[userId] = nowMs
    }

    private const val NAT_FALLBACK_STALE_MS = 5_000L

    /** 记录或更新真人客户端的局内 UDP 地址（可由 3839 握手包或 3840+ 局内包触发）。 */
    fun learnHumanEndpoint(sender: InetSocketAddress, source: String, userId: Int? = null) {
        val prev = humanEndpoint
        humanEndpoint = sender
        if (userId != null && userId != 0) {
            endpointsByUserId[userId] = sender
        }
        if (prev != sender) {
            Logger.info("[BattleUDP] 学习真人 UDP 端点: $sender (source=$source)")
        }
    }

    private fun channelForSlot(slotId: Int): Channel? =
        channelsByPort[portForSlot(slotId)]?.takeIf { it.isActive }
            ?: defaultChannel?.takeIf { it.isActive }

    override fun channelRead0(ctx: ChannelHandlerContext, packet: DatagramPacket) {
        val ch = ctx.channel()
        val localPort = (ch.localAddress() as? InetSocketAddress)?.port
        if (localPort != null) {
            channelsByPort[localPort] = ch
        }
        defaultChannel = ch

        val sender = packet.sender()
        val buf: ByteBuf = packet.content()
        val len = buf.readableBytes()
        if (len < 2) return
        val raw = ByteArray(len)
        buf.readBytes(raw)

        val frames = BattleUdpCodec.decodeDatagram(raw)
        if (frames.isEmpty()) {
            if (debugMode) {
                Logger.debug("[BattleUDP] 丢弃非法 MTUDP 帧 from=$sender port=$localPort len=$len")
            }
            return
        }

        // 发包人槽位：Probe 取 slotId，Move 取 senderSlot（内层 packed slot 与之一致）。
        val senderSlot = frames.firstNotNullOfOrNull { frame ->
            when (frame) {
                is BattleUdpCodec.DecodedPeerFrame.Probe -> frame.slotId
                is BattleUdpCodec.DecodedPeerFrame.Move -> frame.senderSlot
                is BattleUdpCodec.DecodedPeerFrame.OtherData -> null
            }
        } ?: -1

        // 多房间共存：帧只投递给发包人所在的房间（此前投递给所有房间，
        // A 房玩家移动会写进 B 房的对局）。定位不到房间时丢弃，不再广播。
        val room = resolveRoom(sender, senderSlot)
        if (room == null) {
            if (debugMode) {
                Logger.debug("[BattleUDP] 无法定位发包房间 from=$sender slot=$senderSlot, 丢弃")
            }
            return
        }
        val battle = room.battle

        // 学习端点：按发包槽位反查真人 userId 登记（Bot 发包也靠它找到房间内所有真人）。
        var senderUserId: Int? = null
        if (battle != null && senderSlot in 0 until MAX_SESSION_SLOTS) {
            val actor = battle.slotState(senderSlot)?.actor
            if (actor is BattleActor.Human) {
                endpointsByUserId[actor.userId] = sender
                senderUserId = actor.userId
            }
        }
        noteHumanBattleFrame(userId = senderUserId)
        learnHumanEndpoint(sender, "udp${localPort ?: DEFAULT_BATTLE_UDP_PORT}")
        if (loggedFirstRecv.compareAndSet(false, true)) {
            Logger.info("[BattleUDP] 收到首帧真人局内 UDP: from=$sender localPort=$localPort frames=${frames.size} first=${frames.first()}")
        }

        // 真人之间中继：本包是发给某个人类槽位对端（收到端口 3840+目标槽）的帧时，
        // 把原始数据报原样转发给该真人——客户端之间没有直连，只能靠服务器中继
        // 互相看到移动。不中继发给 Bot 槽的帧（那是给服务端 Bot 的，只进仿真），
        // 否则对方会收到同一帧两次。
        // 转发必须从发包人槽的中继端口（3840+发包人槽）发出：接收方按 op 136
        // peers[] 把对端地址注册为 (服务器, 3840+对端槽)，源端口对不上客户端会
        // 丢弃/错认（Bot 移动帧正是从 Bot 槽端口发的，所以真人能看到 Bot 移动；
        // 此前从收到端口转发，源是接收方自己的槽端口，真人互看不到移动）。
        val targetSlot = (localPort ?: -1) - basePort
        if (battle != null && targetSlot in 0 until MAX_SESSION_SLOTS) {
            val targetActor = battle.slotState(targetSlot)?.actor
            if (targetActor is BattleActor.Human) {
                val target = endpointsByUserId[targetActor.userId]
                if (target != null && target != sender) {
                    val relayChannel = if (senderSlot in 0 until MAX_SESSION_SLOTS) {
                        channelForSlot(senderSlot) ?: ch
                    } else {
                        ch
                    }
                    relayChannel.writeAndFlush(DatagramPacket(Unpooled.wrappedBuffer(raw.copyOf()), target))
                    // 接收人局内帧未达（异地 NAT 只放行 3839 回程）时，真人中继帧
                    // 也从 3839 握手端口补发一份，否则对方收不到移动、也不回发。
                    sendViaHandshakeFallback(raw, target, targetActor.userId)
                }
            }
        }

        room.post {
            val liveBattle = room.battle ?: return@post
            for (frame in frames) {
                when (frame) {
                    is BattleUdpCodec.DecodedPeerFrame.Probe -> {
                        // 客户端发起 Peer 探测，立刻替所有服务端 Bot 回保活探测，建立对端连通态
                        liveBattle.onHumanUdpProbe(sender)
                        // 客户端正在探测某对端中继端口：补发一次真人交叉探测，帮另一真人
                        // 对端完成建连（开局握手 op0 没覆盖到的情形；已发过的组合不再重复）。
                        sendHumanCrossProbes(liveBattle)
                    }
                    is BattleUdpCodec.DecodedPeerFrame.Move -> {
                        liveBattle.onHumanUdpMove(
                            slotId = frame.slotId,
                            posX = frame.posX,
                            posY = frame.posY,
                            action = frame.action,
                        )
                    }
                    is BattleUdpCodec.DecodedPeerFrame.OtherData -> {
                        if (debugMode) {
                            Logger.debug("[BattleUDP] 忽略非移动局内包 slot=${frame.senderSlot} innerType=${frame.innerType}")
                        }
                    }
                }
            }
        }
    }

    /**
     * 按发包人定位其所在的房间（有进行中对局的房间才算）：
     * 1) 发包人 TCP 远端 IP 与房内真人连线 IP 一致（同一 NAT 出口）；
     * 2) 只有一间房在进行对局；
     * 3) 只有一间房在该槽位上有真人。
     * 三者都不命中时返回 null（丢弃，不广播到别的房间）。
     */
    private fun resolveRoom(sender: InetSocketAddress, slotId: Int): Room? {
        val rooms = Room.allRooms().filter { it.battle != null }
        if (rooms.isEmpty()) return null
        rooms.firstOrNull { room ->
            room.uniqueClients.any { client ->
                val remote = runCatching { client.ch.remoteAddress() }.getOrNull() as? InetSocketAddress
                remote?.address == sender.address
            }
        }?.let { return it }
        if (rooms.size == 1) return rooms.single()
        val bySlot = rooms.filter { room ->
            room.battle?.slotState(slotId)?.actor is BattleActor.Human
        }
        return bySlot.singleOrNull()
    }

    fun sendProbe(slotId: Int, target: InetSocketAddress? = humanEndpoint, userId: Int? = null): Boolean {
        val ch = channelForSlot(slotId) ?: return false
        val addr = target ?: return false
        val bytes = BattleUdpCodec.encodeProbeFrame(slotId)
        ch.writeAndFlush(DatagramPacket(Unpooled.wrappedBuffer(bytes), addr))
        sendViaHandshakeFallback(bytes, addr, userId)
        return true
    }

    /** 给指定房间内所有真人发 Bot 保活探测（多人时不能只发给最后一个人）。 */
    fun sendProbeToRoom(room: Room, slotId: Int): Boolean {
        var sent = false
        humanEndpointsWithUserId(room).forEach { (userId, target) ->
            sent = sendProbe(slotId, target, userId) || sent
        }
        return sent
    }

    private fun humanEndpointsWithUserId(room: Room): List<Pair<Int?, InetSocketAddress>> {
        val battle = room.battle ?: return listOf(null to (humanEndpoint ?: return emptyList()))
        val list = (0 until MAX_SESSION_SLOTS).mapNotNull { slotId ->
            val actor = battle.slotState(slotId)?.actor
            if (actor is BattleActor.Human) endpointsByUserId[actor.userId]?.let { actor.userId to it } else null
        }
        return list.ifEmpty { listOfNotNull(humanEndpoint?.let { null to it }) }
    }

    fun sendBotMove(
        slotId: Int,
        userId: Int,
        posX: Int,
        posY: Int,
        action: Int,
        seq: Int,
        sessionKey: Int = 0,
        target: InetSocketAddress? = humanEndpoint,
        targetUserId: Int? = null,
    ): Boolean {
        val ch = channelForSlot(slotId) ?: return false
        val addr = target ?: return false
        val bytes = BattleUdpCodec.encodeMoveFrame(
            slotId = slotId,
            userId = userId,
            posX = posX,
            posY = posY,
            action = action,
            seq = seq,
            sessionKey = sessionKey,
        )
        if (loggedFirstSend.compareAndSet(false, true)) {
            val fromPort = (ch.localAddress() as? InetSocketAddress)?.port
            Logger.info("[BattleUDP] 发出首帧 Bot Move: slot=$slotId fromPort=$fromPort -> $addr pos=($posX,$posY) action=$action seq=$seq")
        }
        ch.writeAndFlush(DatagramPacket(Unpooled.wrappedBuffer(bytes), addr))
        sendViaHandshakeFallback(bytes, addr, targetUserId)
        return true
    }

    /** 给指定房间内所有真人发 Bot 移动帧（多人时不能只发给最后一个人）。 */
    fun sendBotMoveToRoom(
        room: Room,
        slotId: Int,
        userId: Int,
        posX: Int,
        posY: Int,
        action: Int,
        seq: Int,
        sessionKey: Int = 0,
    ): Boolean {
        var sent = false
        humanEndpointsWithUserId(room).forEach { (targetUserId, target) ->
            sent = sendBotMove(slotId, userId, posX, posY, action, seq, sessionKey, target, targetUserId) || sent
        }
        return sent
    }

    /**
     * 真人交叉探测的 (发出方槽, 接收方槽, 接收方当前端点) 组合；纯计算，不发包。
     *
     * 只在多真人（≥2）且无服务端 Bot 的对局里非空：有 Bot 时 Bot 探测已覆盖激活路径，
     * 不再重复发。发出方槽的中继端口是 [portForSlot]（fromSlot），接收方是另一真人的
     * 当前已学习端点（[endpointsByUserId]，未学到时该对组合跳过）。
     */
    fun humanCrossProbePairs(battle: BattleSession): List<Triple<Int, Int, InetSocketAddress>> {
        if (battle.isDestroyed) return emptyList()
        val humans = (0 until MAX_SESSION_SLOTS).mapNotNull { slotId ->
            val actor = battle.slotState(slotId)?.actor
            if (actor is BattleActor.Human) slotId to actor.userId else null
        }
        if (humans.size < 2) return emptyList()
        if ((0 until MAX_SESSION_SLOTS).any { battle.slotState(it)?.actor is BattleActor.ServerBot }) return emptyList()
        val pairs = mutableListOf<Triple<Int, Int, InetSocketAddress>>()
        for ((fromSlot, _) in humans) {
            for ((toSlot, toUserId) in humans) {
                if (fromSlot == toSlot) continue
                val target = endpointsByUserId[toUserId] ?: continue
                pairs.add(Triple(fromSlot, toSlot, target))
            }
        }
        return pairs
    }

    /**
     * 真人交叉探测：对局内每对真人 (A, B)，从 B 的中继端口（3840+B 槽）给 A 发一个
     * 内层 slot=B 的探测帧，反之亦然。复用 [BattleUdpCodec.encodeProbeFrame]，不新编格式。
     *
     * 背景（REA，见 human-move-send-findings.md §5-§8）：客户端往 op 136 peers[] 发
     * 移动帧，但注册门控可能拦住真人对端；服务端从对端中继端口主动发来的探测帧，客户端
     * 接收侧有按来源地址现建连接的路径，可能激活回发。同一 (fromSlot, toSlot, target)
     * 组合每局只发一次（端点变化时重新发），避免每次学到端点都重复发。
     *
     * @return 是否实际发出至少一个探测帧（无真人对、有人没学到端点、有 Bot、或已发过时返回 false）
     */
    fun sendHumanCrossProbes(battle: BattleSession): Boolean {
        var sent = false
        for ((fromSlot, toSlot, target) in humanCrossProbePairs(battle)) {
            if (!battle.claimHumanCrossProbe(fromSlot, toSlot, target)) continue
            sent = sendProbe(fromSlot, target, endpointsByUserId.entries.firstOrNull { it.value == target }?.key) || sent
        }
        return sent
    }
}
