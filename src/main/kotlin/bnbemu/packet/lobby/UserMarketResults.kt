package bnbemu.packet.lobby

import bnbemu.netty.PKT

/**
 * 用户市场结果包（CUserMarketStage 分发器 0x631c78，证据 trade-market-findings.md）：
 * - op308 上架结果：E2(result) E4(listingId)，成功后客户端自动重发 op325 刷新；
 * - op309 下架结果：E2(result) E4(listingId)，成功后重发 op325；
 * - op311 改价结果：E2(result) E4(listingId) E4(newPrice)，成功弹 UMSuccessChageLucci；
 * - op312 成交结果：E2(result) E4(itemId) E4(price) + 8B（日期/double，未钉死填 0）；
 * - op305/op306 余额同步：E4(lucci) / E4(cash)（疑似，待真机确认）。
 * result: 0=成功，失败码待真机试（暂统一 1）。
 */
fun UserMarketRegisterResult(result: Int, listingId: Int) = PKT {
    Encode2(result)
    Encode4(listingId)
}

fun UserMarketStopResult(result: Int, listingId: Int) = PKT {
    Encode2(result)
    Encode4(listingId)
}

fun UserMarketChangePriceResult(result: Int, listingId: Int, newPrice: Int) = PKT {
    Encode2(result)
    Encode4(listingId)
    Encode4(newPrice)
}

fun UserMarketBuyResult(result: Int, itemId: Int, price: Int) = PKT {
    Encode2(result)
    Encode4(itemId)
    Encode4(price)
    Encode4(0)
    Encode4(0)
}

fun UserMarketLucciSync(lucci: Int) = PKT {
    Encode4(lucci)
}

fun UserMarketCashSync(cash: Int) = PKT {
    Encode4(cash)
}
