package bnbemu.handler

import bnbemu.netty.ClientSocket
import bnbemu.netty.Decode1
import bnbemu.netty.Decode2
import bnbemu.netty.Decode4
import bnbemu.netty.DecodeStr
import bnbemu.netty.PKTHandler
import bnbemu.packet.lobby.MarketItemEntry
import bnbemu.packet.lobby.UserMarketBuyResult
import bnbemu.packet.lobby.UserMarketCashSync
import bnbemu.packet.lobby.UserMarketChangePriceResult
import bnbemu.packet.lobby.UserMarketItemList
import bnbemu.packet.lobby.UserMarketLucciSync
import bnbemu.packet.lobby.UserMarketMyItemList
import bnbemu.packet.lobby.UserMarketRegisterResult
import bnbemu.packet.lobby.UserMarketStopResult
import bnbemu.repository.MarketListing
import bnbemu.service.MarketService
import bnbemu.service.player
import org.tinylog.kotlin.Logger

// 市场最小可用（2026-12-12）：319/324/325/328 列表、326 上架、327 下架、
// 329 购买、330 改价。字段未钉死处见 MarketService 注释，待真机样本对。
private fun MarketListing.toEntry(): MarketItemEntry {
    val remainSec = ((expireAtMs - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
    return MarketItemEntry(
        itemId = itemId.toUInt(),
        price = price.toUInt(),
        name = sellerName,
        duration = remainSec.toUInt(),
        status = id.toUShort(),
    )
}

private fun ClientSocket.sendMarketLists(keyword: String? = null) {
    val profile = player ?: return
    val list = MarketService.activeListings(keyword)
    MarketService.rememberList(profile.userId, list)
    send(UserMarketItemList(list.map { it.toEntry() }.ifEmpty { listOf(MarketItemEntry.EMPTY) }))
    val mine = MarketService.myListings(profile.userId)
    send(UserMarketMyItemList(mine.map { it.toEntry() }.ifEmpty { listOf(MarketItemEntry.EMPTY) }))
}

private fun ClientSocket.sendBalance() {
    val profile = player ?: return
    send(UserMarketLucciSync(profile.lucci))
    send(UserMarketCashSync(profile.cash))
}

/**
 * a 类 >130 未覆盖 C→S opcode 补齐：用户市场段 op 319-330，共 12 个（REA 定性 2026-12-11）。
 * 对照全部真机日志本批 125 个全部从未出现，故全部 DEBUG 审计消费（复用
 * LowOpLoginHandlers 的 auditLowOp 骨架）：将来真机触发时留下可读日志。
 * 语义/回应格式未钉死的一律不猜回应；带等待锁的已在各注释标明。
 * 字符串（含密码/聊天等敏感串）只记长度不落明文；变长尾部只记剩余字节数。
 */

// op 319 UnknownOp319Req：用户市场对象状态0时发送,疑市场进入/刷新（组包 0x62f63a）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两E1及语义未钉死。
val UnknownOp319Req = PKTHandler { c ->
    val f0 = if (readableBytes() >= 1) Decode1 else -1
    val f1 = if (readableBytes() >= 1) Decode1 else -1
    Logger.info("[Market] 进入市场 op319 f0=$f0 f1=$f1 playerId=${c.playerId}")
    c.sendMarketLists()
    c.sendBalance()
}

// op 320 UnknownOp320Req：S→C op348确认对话框后回发两字符串（组包 0x4eeb50）。
// payload 前缀 S S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：两Str来源/含义未钉死。
val UnknownOp320Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp320", 320, "S→C op348确认对话框后回发两字符串") {
        val s0Len = strLenOrNeg()
        val s1Len = strLenOrNeg()
        "s0Len=$s0Len s1Len=$s1Len rest=${readableBytes()}"
    }
}

// op 321 UnknownOp321Req：全局对象字段非零时发送,常跟随op314（组包 0x676e25）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：未知。等待锁：未知。未钉死点：E4含义与功能区未钉死。
val UnknownOp321Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp321", 321, "全局对象字段非零时发送,常跟随op314") {
        val f0 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 rest=${readableBytes()}"
    }
}

// op 322 UnknownOp322Req：使用某类物品后延迟1s发送,疑开箱/宝物后续请求（组包 0x654888）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：物品类型对应物、字段含义未钉死。
val UnknownOp322Req = PKTHandler { c ->
    auditLowOp(c, "UnknownOp322", 322, "使用某类物品后延迟1s发送,疑开箱/宝物后续请求") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 4) Decode4 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 323 TournamentShopReq：锦标赛商店相关路径发送,疑进入/使用（组包 0x4fc85f）。
// payload 前缀 E1 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：两E1含义未钉死。
val TournamentShopReq = PKTHandler { c ->
    auditLowOp(c, "TournamentShop", 323, "锦标赛商店相关路径发送,疑进入/使用") {
        val f0 = if (readableBytes() >= 1) Decode1 else -1
        val f1 = if (readableBytes() >= 1) Decode1 else -1
        "f0=$f0 f1=$f1 rest=${readableBytes()}"
    }
}

// op 324 UnknownOp324Req：与op319同一市场对象标志非零时发送,疑离开/刷新（组包 0x62f4e1）。
// payload 前缀 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：E1含义与语义未钉死。
val UnknownOp324Req = PKTHandler { c ->
    val f0 = if (readableBytes() >= 1) Decode1 else -1
    Logger.info("[Market] 离开市场 op324 f0=$f0 playerId=${c.playerId}")
}

// op 325 UserMarketItemListReq：按条件请求用户市场物品列表（组包 0x62decc）。
// payload 前缀 E1 E1 E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：字段(分类/页/排序)对应未钉死。
val UserMarketItemListReq = PKTHandler { c ->
    val f0 = if (readableBytes() >= 1) Decode1 else -1
    val f1 = if (readableBytes() >= 1) Decode1 else -1
    val f2 = if (readableBytes() >= 2) Decode2 else -1
    val f3 = if (readableBytes() >= 1) Decode1 else -1
    Logger.info("[Market] 列表 op325 f=$f0/$f1/$f2/$f3 playerId=${c.playerId}")
    c.sendMarketLists()
}

// op 326 UserMarketRegisterItemReq：输入价格确认后登记物品到用户市场出售（组包 0x632e33）。
// payload 前缀 E4 E4 E1 S（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：后两字段条件追加,触发条件与Str含义未钉死。
val UserMarketRegisterItemReq = PKTHandler { c ->
    val itemRef = if (readableBytes() >= 4) Decode4 else -1
    val price = if (readableBytes() >= 4) Decode4 else -1
    if (readableBytes() > 0) skipBytes(readableBytes())
    val profile = c.player
    if (profile == null) {
        c.send(UserMarketRegisterResult(1, 0))
    } else when (val r = MarketService.register(profile, itemRef, price)) {
        is MarketService.Result.Ok -> c.send(UserMarketRegisterResult(0, r.listing.id))
        is MarketService.Result.Fail -> {
            Logger.info("[Market] 上架失败: ${r.reason} itemRef=$itemRef price=$price")
            c.send(UserMarketRegisterResult(1, 0))
        }
    }
}

// op 327 UserMarketStopSellingReq：确认后停止出售指定市场物品（组包 0x62c0af）。
// payload 前缀 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：已证实。等待锁：未知。未钉死点：E4为上架ID系推断。
val UserMarketStopSellingReq = PKTHandler { c ->
    val listingId = if (readableBytes() >= 4) Decode4 else -1
    val profile = c.player
    if (profile == null) {
        c.send(UserMarketStopResult(1, listingId))
    } else when (val r = MarketService.stopSelling(profile, listingId)) {
        is MarketService.Result.Ok -> c.send(UserMarketStopResult(0, listingId))
        is MarketService.Result.Fail -> {
            Logger.info("[Market] 下架失败: ${r.reason} id=$listingId")
            c.send(UserMarketStopResult(1, listingId))
        }
    }
}

// op 328 UserMarketItemListByNameReq：按名称请求用户市场物品列表（组包 0x62c1e1）。
// payload 前缀 S E2 E1（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：Str是物品名/卖家名、E2/E1含义未钉死。
val UserMarketItemListByNameReq = PKTHandler { c ->
    val keyword = if (readableBytes() >= 2) DecodeStr else ""
    val f1 = if (readableBytes() >= 2) Decode2 else -1
    val f2 = if (readableBytes() >= 1) Decode1 else -1
    Logger.info("[Market] 搜索 op328 kw='$keyword' f=$f1/$f2 playerId=${c.playerId}")
    c.sendMarketLists(keyword)
}

// op 329 UserMarketBuyReq：输入数量确认后购买市场物品（组包 0x62fc30）。
// payload 前缀 E1 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：高。等待锁：未知。未钉死点：E1为物品索引系推断。
val UserMarketBuyReq = PKTHandler { c ->
    val index = if (readableBytes() >= 1) Decode1 else -1
    val f1 = if (readableBytes() >= 4) Decode4 else -1
    val profile = c.player
    if (profile == null) {
        c.send(UserMarketBuyResult(1, 0, 0))
    } else when (val r = MarketService.buy(profile, index)) {
        is MarketService.Result.Ok -> {
            c.send(UserMarketBuyResult(0, r.listing.itemId, r.listing.price))
            c.sendBalance()
        }
        is MarketService.Result.Fail -> {
            Logger.info("[Market] 购买失败: ${r.reason} index=$index f1=$f1")
            c.send(UserMarketBuyResult(1, 0, 0))
        }
    }
}

// op 330 UserMarketBuyConfirmReq：余额检查通过后疑购买/出价确认（组包 0x635a14）。
// payload 前缀 E4 E4（变长/条件字段见未钉死点，审计只解前缀并记剩余字节）。
// 置信度：推测。等待锁：未知。未钉死点：与op329分工、两E4含义未钉死。
val UserMarketBuyConfirmReq = PKTHandler { c ->
    val listingId = if (readableBytes() >= 4) Decode4 else -1
    val newPrice = if (readableBytes() >= 4) Decode4 else -1
    val profile = c.player
    if (profile == null) {
        c.send(UserMarketChangePriceResult(1, listingId, newPrice))
    } else when (val r = MarketService.changePrice(profile, listingId, newPrice)) {
        is MarketService.Result.Ok -> c.send(UserMarketChangePriceResult(0, listingId, newPrice))
        is MarketService.Result.Fail -> {
            Logger.info("[Market] 改价失败: ${r.reason} id=$listingId price=$newPrice")
            c.send(UserMarketChangePriceResult(1, listingId, newPrice))
        }
    }
}
