package bnbemu.service

import bnbemu.domain.PlayerProfile
import bnbemu.domain.UserItemEntry
import bnbemu.repository.MarketListing
import bnbemu.repository.MarketListingStore
import bnbemu.repository.SqliteMarketListingStore
import org.tinylog.kotlin.Logger

/**
 * 用户市场最小可用逻辑（2026-12-12，协议证据 ~/workspace/rea/trade-market-findings.md）。
 *
 * 未钉死、待真机样本对的字段保守处理：
 * - op326 首个 E4 按 itemId 解释（背包无此 itemId 时再按背包下标解释）；
 * - op329 E1 按「最近一次下发给该玩家的列表下标」解释，E4 忽略（疑数量）；
 * - 失败 result 码统一 1（成功 0），UMErr* 对应码待真机试；
 * - 列表条目 status 暂放 listingId（下架 op327 的 E4 与之对应，待真机确认）；
 * - 不抽税、不查物品可交易标志（首版全放行）。
 */
object MarketService {

    @Volatile
    var store: MarketListingStore? = null

    private fun store(): MarketListingStore =
        store ?: synchronized(this) { store ?: SqliteMarketListingStore().also { store = it } }

    /** 每玩家最近一次收到的市场列表（op329 下标定位用）。 */
    private val lastListByUser = mutableMapOf<Int, List<MarketListing>>()

    fun activeListings(keyword: String? = null): List<MarketListing> {
        val all = store().active()
        if (keyword.isNullOrBlank()) return all
        return all.filter { it.sellerName.contains(keyword, ignoreCase = true) }
    }

    fun myListings(userId: Int): List<MarketListing> =
        store().active().filter { it.sellerUserId == userId }

    fun rememberList(userId: Int, list: List<MarketListing>) {
        synchronized(lastListByUser) { lastListByUser[userId] = list }
    }

    sealed interface Result {
        data class Ok(val listing: MarketListing) : Result
        data class Fail(val reason: String) : Result
    }

    /** 上架：从背包扣 1 件（未穿戴优先），建 listing。price 须 >0。 */
    fun register(seller: PlayerProfile, itemRef: Int, price: Int): Result {
        if (price <= 0) return Result.Fail("价格无效")
        val entry = seller.mutableInventory.firstOrNull { it.itemId == itemRef && !it.isEquipped }
            ?: seller.items.getOrNull(itemRef)
            ?: return Result.Fail("背包无此物品")
        removeOne(seller, entry)
        val listing = store().insert(
            sellerUserId = seller.userId,
            sellerName = seller.charName,
            itemId = entry.itemId,
            price = price,
            expireAtMs = System.currentTimeMillis() + LISTING_DURATION_MS,
        )
        PlayerService.repository.save(seller)
        Logger.info("[Market] 上架 id=${listing.id} seller=${seller.charName} item=${entry.itemId} price=$price")
        return Result.Ok(listing)
    }

    /** 下架：仅卖家本人，物品退回背包。 */
    fun stopSelling(seller: PlayerProfile, listingId: Int): Result {
        val listing = store().byId(listingId)?.takeIf { it.active }
            ?: return Result.Fail("上架不存在")
        if (listing.sellerUserId != seller.userId) return Result.Fail("不是自己的上架")
        store().deactivate(listingId)
        seller.mutableInventory.add(UserItemEntry(itemId = listing.itemId))
        PlayerService.repository.save(seller)
        Logger.info("[Market] 下架 id=$listingId seller=${seller.charName}")
        return Result.Ok(listing)
    }

    /** 改价（op330 疑似链）：仅卖家本人。 */
    fun changePrice(seller: PlayerProfile, listingId: Int, newPrice: Int): Result {
        if (newPrice <= 0) return Result.Fail("价格无效")
        val listing = store().byId(listingId)?.takeIf { it.active }
            ?: return Result.Fail("上架不存在")
        if (listing.sellerUserId != seller.userId) return Result.Fail("不是自己的上架")
        val updated = store().updatePrice(listingId, newPrice)
        Logger.info("[Market] 改价 id=$listingId -> $newPrice")
        return Result.Ok(updated)
    }

    /** 购买：按最近列表下标定位；扣买家 lucci、物品进买家背包、卖家收款（离线亦可）。 */
    fun buy(buyer: PlayerProfile, listIndex: Int): Result {
        val list = synchronized(lastListByUser) { lastListByUser[buyer.userId] }
            ?: return Result.Fail("无列表上下文")
        val ref = list.getOrNull(listIndex) ?: return Result.Fail("下标越界")
        val listing = store().byId(ref.id)?.takeIf { it.active }
            ?: return Result.Fail("已被买走或下架")
        if (listing.sellerUserId == buyer.userId) return Result.Fail("不能买自己的")
        if (buyer.lucci < listing.price) return Result.Fail("Lucci 不足")
        buyer.lucci -= listing.price
        buyer.mutableInventory.add(UserItemEntry(itemId = listing.itemId))
        store().deactivate(listing.id)
        PlayerService.repository.save(buyer)
        PlayerService.repository.findByUserId(listing.sellerUserId)?.let { seller ->
            seller.lucci += listing.price
            PlayerService.repository.save(seller)
        }
        Logger.info("[Market] 成交 id=${listing.id} buyer=${buyer.charName} item=${listing.itemId} price=${listing.price}")
        return Result.Ok(listing)
    }

    private fun removeOne(profile: PlayerProfile, entry: UserItemEntry) {
        val idx = profile.mutableInventory.indexOf(entry)
        if (entry.count > 1) {
            profile.mutableInventory[idx] = entry.copy(count = entry.count - 1)
        } else {
            profile.mutableInventory.removeAt(idx)
        }
    }

    const val LISTING_DURATION_MS = 7L * 24 * 3600 * 1000
}
