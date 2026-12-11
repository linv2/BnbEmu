package bnbemu.service

import bnbemu.domain.PlayerProfile
import bnbemu.domain.UserItemEntry
import bnbemu.repository.InMemoryMarketListingStore
import bnbemu.repository.InMemoryPlayerRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class MarketServiceTest {

    private lateinit var seller: PlayerProfile
    private lateinit var buyer: PlayerProfile

    @BeforeEach
    fun setUp() {
        MarketService.store = InMemoryMarketListingStore()
        val repo = InMemoryPlayerRepository()
        PlayerService.repository = repo
        seller = PlayerProfile(10001, "seller", charName = "卖家", lucci = 1000,
            inventory = listOf(UserItemEntry(2008), UserItemEntry(2008)))
        buyer = PlayerProfile(10002, "buyer", charName = "买家", lucci = 5000, inventory = emptyList())
        repo.save(seller)
        repo.save(buyer)
    }

    @Test
    fun `上架扣背包且列表可见`() {
        val r = MarketService.register(seller, 2008, 300)
        assertTrue(r is MarketService.Result.Ok)
        assertEquals(1, seller.items.count { it.itemId == 2008 })
        val list = MarketService.activeListings()
        assertEquals(1, list.size)
        assertEquals(300, list[0].price)
        assertEquals("卖家", list[0].sellerName)
        assertEquals(1, MarketService.myListings(seller.userId).size)
    }

    @Test
    fun `上架无效价格与无物品失败`() {
        assertTrue(MarketService.register(seller, 2008, 0) is MarketService.Result.Fail)
        assertTrue(MarketService.register(seller, 999999, 100) is MarketService.Result.Fail)
    }

    @Test
    fun `下架退回背包且非卖家不能下架`() {
        val ok = MarketService.register(seller, 2008, 300) as MarketService.Result.Ok
        assertTrue(MarketService.stopSelling(buyer, ok.listing.id) is MarketService.Result.Fail)
        assertTrue(MarketService.stopSelling(seller, ok.listing.id) is MarketService.Result.Ok)
        assertEquals(2, seller.items.count { it.itemId == 2008 })
        assertTrue(MarketService.activeListings().isEmpty())
    }

    @Test
    fun `购买扣款转物品卖家收款`() {
        MarketService.register(seller, 2008, 300)
        MarketService.rememberList(buyer.userId, MarketService.activeListings())
        val r = MarketService.buy(buyer, 0)
        assertTrue(r is MarketService.Result.Ok)
        assertEquals(4700, buyer.lucci)
        assertTrue(buyer.hasItem(2008))
        assertEquals(1300, seller.lucci)
        assertTrue(MarketService.activeListings().isEmpty())
    }

    @Test
    fun `余额不足购买失败且不扣款`() {
        MarketService.register(seller, 2008, 99999)
        MarketService.rememberList(buyer.userId, MarketService.activeListings())
        assertTrue(MarketService.buy(buyer, 0) is MarketService.Result.Fail)
        assertEquals(5000, buyer.lucci)
        assertEquals(1, MarketService.activeListings().size)
    }

    @Test
    fun `改价仅卖家`() {
        val ok = MarketService.register(seller, 2008, 300) as MarketService.Result.Ok
        assertTrue(MarketService.changePrice(buyer, ok.listing.id, 200) is MarketService.Result.Fail)
        val r = MarketService.changePrice(seller, ok.listing.id, 200) as MarketService.Result.Ok
        assertEquals(200, r.listing.price)
    }
}
