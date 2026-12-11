package bnbemu.handler

import bnbemu.netty.PKTHandler
import bnbemu.packet.FirstInfoInit
import bnbemu.packet.FirstInfoTail
import bnbemu.packet.FirstSessionNotify
import bnbemu.packet.CN_MULTI_SERVERS
import bnbemu.packet.MultiServerInit
import bnbemu.packet.MultiServerNotice
import bnbemu.packet.CurseFilterTable
import bnbemu.packet.loginServers
import bnbemu.utils.CN_TCP_PORT
import bnbemu.utils.EN_TCP_PORT

// 會話連線(首連)打開請求: EN 客戶端連上 3838 後發的第一個業務包
// (start.pcap stream 0, op 0, payload 22B = 5×Encode4, 內容伺服器端不使用)
// 真實伺服器收到後在同一連線上主動推送啟動序列: 193 | 2 FirstInfoInit | 67 | 1 MultiServerInit | 51
// (NA_12 同構: AskMultiServer 後推 192 | 2 | 67 | 61 | 1 | 51, 見 AskMultiServer.kt 註解)
// 缺少 op 1 MultiServerInit 客戶端就拿不到 login 伺服器地址, 報"無法連接登入伺服器"
//
// nation=china 客户端（汉化包）差异（2026-12-11 REA + 真机，见 china-login-findings.md）：
// - op0 载荷 30B（多两个 E4：config65 + multisvrn 时间戳），english 22B。
//   本 handler 收到时 opcode 已被消费，readableBytes english=20 / china=28。
// - 首连握手按序等 193→2→67→61→1→51（config65），缺 op61 读到 op1 即判失败。
// - op1 login 条目端口须为 china 端口 3848（banner Ver=63），english 3838。
// - op1 服务器组须下发 6 组（区服选择窗硬编码读 6 条，mCnt=1 时 vector 越界崩溃），
//   且包尾 flag2 后多一个 u8；english 保持抓包形态 mCnt=1、无尾字节。
// china 判定：连入 3848 端口（NettyServer 置位）或 op0 载荷长度 >= 28。
// server = C???Pool::OnFirstSession (原始名稱未知, opcode 對應見 opcode_recv.yaml)
val AskFirstSession = PKTHandler { c ->
    if (readableBytes() >= 28) c.isChinaClient = true
    if (c.isChinaClient) {
        c.send(
            FirstSessionNotify(),
            FirstInfoInit(),
            FirstInfoTail(),
            MultiServerNotice(),
            MultiServerInit(
                multiServers = CN_MULTI_SERVERS,
                loginServers = loginServers(CN_TCP_PORT),
                china = true,
            ),
            CurseFilterTable(),
        )
    } else {
        c.send(
            FirstSessionNotify(),
            FirstInfoInit(),
            FirstInfoTail(),
            MultiServerInit(loginServers = loginServers(EN_TCP_PORT)),
            CurseFilterTable(),
        )
    }
}
