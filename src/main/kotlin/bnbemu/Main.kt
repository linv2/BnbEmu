package bnbemu

import bnbemu.gm.GmHttpServer
import bnbemu.netty.NettyServer
import bnbemu.netty.OpcodeManager
import bnbemu.repository.SqlitePlayerRepository
import bnbemu.service.PlayerService
import bnbemu.utils.ServerConfig

fun main() {
    ServerConfig.load()
    OpcodeManager.init()
    PlayerService.repository = SqlitePlayerRepository(ServerConfig.current.database.path)
    // GM 控制台：默认关；开启后默认只绑 127.0.0.1，公网绑定必须设 gm.token（见 GmHttpServer）。
    GmHttpServer.start(ServerConfig.current.gm)
    Runtime.getRuntime().addShutdownHook(
        Thread({
            GmHttpServer.stop()
            NettyServer.shutdown()
        }, "bnbemu-shutdown")
    )
    NettyServer.start()
}
