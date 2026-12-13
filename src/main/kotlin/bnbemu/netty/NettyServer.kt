package bnbemu.netty

import io.netty.bootstrap.Bootstrap
import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.PooledByteBufAllocator
import io.netty.channel.*
import io.netty.channel.group.ChannelGroup
import io.netty.channel.group.ChannelMatchers
import io.netty.channel.nio.NioIoHandler
import io.netty.channel.socket.DatagramPacket
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioDatagramChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import bnbemu.codec.CRC8
import bnbemu.packet.ConnEstablished
import bnbemu.server.LobbyPeriodicPush
import bnbemu.server.Room
import bnbemu.service.PlayerService
import bnbemu.utils.CN_TCP_PORT
import bnbemu.utils.CN_VER
import bnbemu.utils.EN_TCP_PORT
import bnbemu.utils.Ver
import bnbemu.utils.debugMode
import org.tinylog.kotlin.Logger
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object NettyServer {
    private val factory = NioIoHandler.newFactory()

    private val bossGroup = MultiThreadIoEventLoopGroup(1, factory)
    // 单机版统一收敛为单线程 workerGroup：协议处理、Passport、UDP 与 BattleSession 定时器均在同一 EventLoop 上串行执行
    val workerGroup = MultiThreadIoEventLoopGroup(1, factory)

    // 3838 english（banner Ver=18）；3848 nation=china（banner Ver=63，精确相等比较，
    // 单一 banner 无法兼顾，见 ServerConfig.CN_VER）。部署时云安全组须放行 3848。
    private val TCP_PORTS = listOf(EN_TCP_PORT, CN_TCP_PORT)
    private val UDP_PORTS = listOf(3839, 4849)
    private val boundChannels = CopyOnWriteArrayList<Channel>()
    private val shutdownOnce = AtomicBoolean(false)

    fun start() {
        startTcpServers()
        UDP_PORTS.forEach { port ->
            startUdpServer(port, HandlerRouterUDP)
        }
        BattleUdpBridge.BATTLE_UDP_PORTS.forEach { port ->
            startUdpServer(port, BattleUdpBridge)
        }
        // EN 破解客戶端的登入前置: passport(nmco_session) 換票據, 之後才連 3838
        PassportServer.start()
        // 大厅期周期推送 op 81/72/122/87/86（LobbyPeriodicPush，跑在 worker EventLoop 上）
        LobbyPeriodicPush.start()
    }

    private fun startTcpServers() {
        TCP_PORTS.forEach { port ->
            val chinaPort = port == CN_TCP_PORT
            val tcpBoot = ServerBootstrap().apply {
                group(bossGroup, workerGroup)

                channelFactory(ChannelFactory<ServerChannel> {
                    NioServerSocketChannel()
                })

                option(ChannelOption.SO_BACKLOG, 64)
                childOption(ChannelOption.TCP_NODELAY, true)
                childOption(ChannelOption.SO_KEEPALIVE, true)
                childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)

                childHandler(object : ChannelInitializer<SocketChannel>() {
                    override fun initChannel(ch: SocketChannel) {
                        val socket = ClientSocket().apply { isChinaClient = chinaPort }
                        ch.pipeline().addLast(
                            Decoder(),
                            Encoder(),
                            socket,
                        )

                        ch.writeAndFlush(ConnEstablished(if (chinaPort) CN_VER else Ver))
                    }
                })
            }

            tcpBoot.bind(port).addListener(ChannelFutureListener { future ->
                if (future.isSuccess) {
                    boundChannels += future.channel()
                    Logger.info("Bind to TCP port: $port")
                } else {
                    Logger.error(future.cause()) { "Failed to bind TCP port: $port" }
                }
            })
        }
    }

    fun startUdpServer(port: Int, handler: ChannelHandler) {
        Bootstrap().apply {
            group(workerGroup)

            channelFactory(ChannelFactory<Channel> {
                NioDatagramChannel()
            })

            option(ChannelOption.SO_BROADCAST, true)
            option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
            handler(handler)
        }.bind(port).addListener(ChannelFutureListener { future ->
            if (future.isSuccess) {
                boundChannels += future.channel()
                Logger.info("Bind to UDP port: $port")
            } else {
                Logger.error(future.cause()) { "Failed to bind UDP port: $port" }
            }
        })
    }

    /** 优雅停机：将房间清理归位到对应 EventLoop、关闭监听端口、停止 Netty 线程组并刷新关闭存档仓储。 */
    fun shutdown() {
        if (!shutdownOnce.compareAndSet(false, true)) return
        runCatching { LobbyPeriodicPush.stop() }
            .onFailure { println("[NettyServer] 停止大厅周期推送失败: ${it.message}") }
        runCatching {
            if (!workerGroup.isShuttingDown) {
                workerGroup.next().submit { Room.leave() }.syncUninterruptibly()
            } else {
                Room.leave()
            }
        }.onFailure { println("[NettyServer] 清理房间失败: ${it.message}") }
        runCatching { PassportServer.stop() }
            .onFailure { println("[NettyServer] 停止 PassportServer 失败: ${it.message}") }
        boundChannels.forEach { ch ->
            runCatching { ch.close().syncUninterruptibly() }
        }
        boundChannels.clear()
        runCatching {
            bossGroup.shutdownGracefully(100, 1000, TimeUnit.MILLISECONDS).syncUninterruptibly()
        }
        runCatching {
            workerGroup.shutdownGracefully(100, 1000, TimeUnit.MILLISECONDS).syncUninterruptibly()
        }
        PlayerService.shutdown()
    }
}

fun ChannelGroup.BC(packet: PKT, exclude: Channel? = null) {
    if (exclude == null) {
        writeAndFlush(packet)
    } else {
        writeAndFlush(packet, ChannelMatchers.isNot(exclude))
    }
}

@ChannelHandler.Sharable
object HandlerRouterUDP : SimpleChannelInboundHandler<DatagramPacket>() {
    const val crcLenUDP = 1

    override fun channelActive(ctx: ChannelHandlerContext) {
        // 3839 握手通道登记为 Bot 帧 NAT 兜底出口（见 BattleUdpBridge.needsNatFallback）
        BattleUdpBridge.registerHandshakeChannel(ctx.channel())
        super.channelActive(ctx)
    }

    /** 多房间共存：UDP 握手探测投递给所有正在进行对局的房间。 */
    private fun probeAllBattles(sender: InetSocketAddress) {
        // 3839 握手探测：只唤醒发包人所在房间的 Bot（此前唤醒所有房间的 Bot，
        // A 房握手会让 B 房 Bot 也向 B 房真人发探测）。发包人不在任何房间时
        // （赛前握手）仍唤醒全部，保持单机行为不变。
        val rooms = Room.allRooms().filter { it.battle != null }
        val own = rooms.filter { room ->
            room.uniqueClients.any { client ->
                val remote = runCatching { client.ch.remoteAddress() }.getOrNull() as? InetSocketAddress
                remote?.address == sender.address
            }
        }
        (own.ifEmpty { rooms }).forEach { room ->
            room.post {
                room.battle?.onHumanUdpProbe(sender)
                // 握手后对端端点刚学到：若房内已是多真人对局，补发一次真人交叉探测
                // （开局时端点尚未学习，start() 里那次发不出去；见 BattleUdpBridge）。
                room.battle?.let { BattleUdpBridge.sendHumanCrossProbes(it) }
            }
        }
    }

    /**
     * 3839 握手包载荷里的 userId：首字节是 0x01 前缀，其后 4 字节是 BE u32 userId。
     *
     * 实测（2026-12-11 13:45:55 两客户端握手）：载荷 `01 00 00 27 10 ...` 与
     * `01 00 00 27 11 ...` 仅第 5 字节不同，对应 userId 10000/10001；旧代码从
     * 偏移 0 读 int 得到两人相同的 0x01000027，导致 endpointsByUserId 全记在
     * 垃圾 key 下、按真人 userId 永远查不到，Bot 探测只能落到过期的单例端点。
     * op0 由抓包证实；op1/op11 与 op0 同属握手族，假定同一布局。
     */
    private fun readHandshakeUserId(buf: ByteBuf): Int {
        if (buf.readableBytes() < 1 + 4 + crcLenUDP) return 0
        buf.skipBytes(1)
        return buf.readInt()
    }

    override fun channelRead0(ctx: ChannelHandlerContext, packet: DatagramPacket) {
        val sender = packet.sender()
        // 局内 MTUDP 帧走 3839 入口（op136 peers 含 3839 端点，异地 NAT 只放行此口）
        val rawPeek = ByteArray(packet.content().readableBytes())
        packet.content().getBytes(packet.content().readerIndex(), rawPeek)
        if (BattleUdpBridge.isBattleDatagram(rawPeek)) {
            BattleUdpBridge.handleBattleDatagram(rawPeek, sender, BattleUdpBridge.handshakePort, ctx.channel())
            return
        }
        val buf = packet.content()

        if (buf.readableBytes() < 1) return
        val Len = buf.readUnsignedByte().toInt()

        if (buf.readableBytes() < Len) return

        if (buf.readableBytes() < 1) return
        val opcode = buf.readUnsignedByte().toInt()

        if (debugMode) {
            val hexOp = "0x${opcode.toString(16).uppercase()}"
            val payloadLen = buf.readableBytes() - crcLenUDP
            val payloadHex = if (payloadLen > 0) {
                val dumpLen = minOf(payloadLen, MAX_DUMP_LEN)
                val hex = ByteBufUtil.hexDump(buf, buf.readerIndex(), dumpLen).uppercase().chunked(2).joinToString(" ")
                if (payloadLen > MAX_DUMP_LEN) "$hex ..." else hex
            } else ""
            Logger.debug("$opcode | $hexOp | UDP Recv from $sender: $payloadHex")
        }

        // CUDPPacketDispatcher::OnUDPPacket
        when (opcode) {
            // CWaitForLoginDlg::OnTimer / UDP handshake probe
            0 -> {
                val userId = readHandshakeUserId(buf)
                BattleUdpBridge.learnHumanEndpoint(sender, "udp3839/op0", userId)
                probeAllBattles(sender)
                // CWaitForLoginDlg::OnAckUDPCommunication
                ctx.sendUDP(sender, 2) {}
            }

            1 -> {
                val userId = readHandshakeUserId(buf)
                BattleUdpBridge.learnHumanEndpoint(sender, "udp3839/op1", userId)
                probeAllBattles(sender)
            }

            11 -> {
                val userId = readHandshakeUserId(buf)
                BattleUdpBridge.learnHumanEndpoint(sender, "udp3839/op11", userId)
                probeAllBattles(sender)
            }

            else -> {}
        }

        // CRC
        if (buf.readableBytes() >= crcLenUDP) {
            buf.readByte()
        }
    }

    fun ChannelHandlerContext.sendUDP(
        target: InetSocketAddress,
        opcode: Int,
        block: ByteBuf.() -> Unit
    ) {
        val buf = alloc().ioBuffer()

        try {
            // 佔位
            buf.writeByte(0) // size

            buf.writeByte(opcode) // 寫入 Opcode
            buf.block() // 執行業務寫入邏輯

            val packetSize = buf.readableBytes()
            buf.setByte(0, packetSize) // 回填長度

            if (debugMode) {
                val hexOp = "0x${opcode.toString(16).uppercase()}"
                val payloadStart = 2
                val payloadLen = packetSize - payloadStart
                val payloadHex = if (payloadLen > 0) {
                    val dumpLen = minOf(payloadLen, MAX_DUMP_LEN)
                    val hex = ByteBufUtil.hexDump(buf, payloadStart, dumpLen).uppercase().chunked(2).joinToString(" ")
                    if (payloadLen > MAX_DUMP_LEN) "$hex ..." else hex
                } else ""
                Logger.debug("$opcode | $hexOp | UDP Send to $target: $payloadHex")
            }

            buf.writeByte(CRC8.UpdateCRC(dwCrcKey = 0, buf, Size = buf.readableBytes()))

            writeAndFlush(DatagramPacket(buf, target))
        } catch (e: Exception) {
            if (debugMode) Logger.warn("[UDP] Send to $target error: ${e.message}")
            buf.release()
        }
    }
}