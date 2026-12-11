package bnbemu.packet

import bnbemu.utils.Ver
import bnbemu.netty.PKT

// 握手
// client = CMainSystem::OnConnect
// server = CMainSystem::OnConnEstablished
// version: banner 两个 u16 版本。english 期望 18、nation=china 期望 63，
// 客户端启动连接精确相等比较（0x68f94a），故 china 端口传 CN_VER，见 ServerConfig。
fun ConnEstablished(version: Int = Ver) = PKT {
    // 美服 PopTag (EN, Ver=18): 20 字节明文 Banner 动态构建
    // 对应 CA.exe 0x006CE38B (ConnectBanner/ClientInit) 逆向解析
    Encode1(0)          // status / magic (0x00)
    Encode2(version)    // minVersion: 最低支持协议版本
    Encode2(version)    // curVersion: 当前服务端协议版本（客户端实际比较这一项）
    Encode4(0)          // opcodeOffset: 报文偏移 / 加密参数 (0)
    Encode1Bool(true)   // hasExtraOptions: 开启扩展握手选项 (1)
    Encode1(0)          // reserved (0)
    EncodeStr("")       // extraConfigStr: 扩展配置字串 (空字串，占 2B 长度 0)
    Encode4(55)         // ssdVersion: fxdynimginfo.ssd 版本号 (55, 0x37)
    Encode1Bool(false)  // extraFlag / authOption (0)
    Encode2(0)          // extraFeatureWord: 特征选项字 (0)
}