package bnbemu.packet

import bnbemu.netty.PKT

// S→C op 61：multisvrn.ssd 通知块（nation=china 首连握手期望序列
// 193→2→67→61→1→51，config65 开启时等 op61，处理函数 0x6bc6ef：
// 读 u8，非 0 再读 SSD 块，0 表示无新块、用缓存）。
// english 配置集无 config65，首推不发此包（保持抓包序列逐字节不变）。
// 最小形态 Encode1(0) 待真机验证；若 china 客户端仍卡握手，
// 再改 hasNew=1 + 空表 SSD 块形态。
fun MultiServerNotice() = PKT {
    Encode1(0)
}
