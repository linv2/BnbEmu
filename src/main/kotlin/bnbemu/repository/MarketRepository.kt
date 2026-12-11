package bnbemu.repository

import bnbemu.utils.ServerConfig
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.core.eq
import java.nio.file.Files
import java.nio.file.Path

/** 用户市场上架记录。status: 1=在售 0=已下架/成交。 */
data class MarketListing(
    val id: Int,
    val sellerUserId: Int,
    val sellerName: String,
    val itemId: Int,
    val price: Int,
    val expireAtMs: Long,
    val status: Int = 1,
) {
    val active: Boolean get() = status == 1
}

interface MarketListingStore {
    fun active(): List<MarketListing>
    fun byId(id: Int): MarketListing?
    fun insert(sellerUserId: Int, sellerName: String, itemId: Int, price: Int, expireAtMs: Long): MarketListing
    fun deactivate(id: Int)
    fun updatePrice(id: Int, newPrice: Int): MarketListing
}

/** 单测/回退用内存实现。 */
class InMemoryMarketListingStore : MarketListingStore {
    private val rows = mutableMapOf<Int, MarketListing>()
    private var nextId = 1

    @Synchronized override fun active(): List<MarketListing> =
        rows.values.filter { it.active }.sortedBy { it.id }

    @Synchronized override fun byId(id: Int): MarketListing? = rows[id]

    @Synchronized override fun insert(
        sellerUserId: Int, sellerName: String, itemId: Int, price: Int, expireAtMs: Long,
    ): MarketListing {
        val listing = MarketListing(nextId++, sellerUserId, sellerName, itemId, price, expireAtMs)
        rows[listing.id] = listing
        return listing
    }

    @Synchronized override fun deactivate(id: Int) {
        rows[id]?.let { rows[id] = it.copy(status = 0) }
    }

    @Synchronized override fun updatePrice(id: Int, newPrice: Int): MarketListing {
        val updated = rows.getValue(id).copy(price = newPrice)
        rows[id] = updated
        return updated
    }
}

internal object MarketListingTable : Table("market_listing") {
    val id = integer("id").autoIncrement()
    val sellerUserId = integer("seller_user_id").index()
    val sellerName = varchar("seller_name", 64)
    val itemId = integer("item_id")
    val price = integer("price")
    val expireAtMs = long("expire_at_ms")
    val status = integer("status").default(1)
    override val primaryKey = PrimaryKey(id)
}

/** 与玩家档案同一 SQLite 库的 market_listing 表（WAL 下多连接可共存）。 */
class SqliteMarketListingStore(
    dbPath: String = ServerConfig.current.database.path,
) : MarketListingStore {
    private val db: Database

    init {
        val trimmed = dbPath.trim()
        val jdbcUrl = when {
            trimmed == ":memory:" -> "jdbc:sqlite:file:bnbemu_market?mode=memory&cache=shared"
            trimmed.startsWith("jdbc:sqlite:", ignoreCase = true) -> trimmed
            else -> {
                val resolved = Path.of(trimmed).toAbsolutePath().normalize()
                resolved.parent?.let { Files.createDirectories(it) }
                "jdbc:sqlite:$resolved"
            }
        }
        db = Database.connect(url = jdbcUrl, driver = "org.sqlite.JDBC")
        transaction(db) { SchemaUtils.create(MarketListingTable) }
    }

    override fun active(): List<MarketListing> = transaction(db) {
        MarketListingTable.selectAll()
            .where { MarketListingTable.status eq 1 }
            .orderBy(MarketListingTable.id)
            .map { row ->
                MarketListing(
                    id = row[MarketListingTable.id],
                    sellerUserId = row[MarketListingTable.sellerUserId],
                    sellerName = row[MarketListingTable.sellerName],
                    itemId = row[MarketListingTable.itemId],
                    price = row[MarketListingTable.price],
                    expireAtMs = row[MarketListingTable.expireAtMs],
                    status = row[MarketListingTable.status],
                )
            }
    }

    override fun byId(id: Int): MarketListing? = transaction(db) {
        MarketListingTable.selectAll()
            .where { MarketListingTable.id eq id }
            .singleOrNull()?.let { row ->
                MarketListing(
                    id = row[MarketListingTable.id],
                    sellerUserId = row[MarketListingTable.sellerUserId],
                    sellerName = row[MarketListingTable.sellerName],
                    itemId = row[MarketListingTable.itemId],
                    price = row[MarketListingTable.price],
                    expireAtMs = row[MarketListingTable.expireAtMs],
                    status = row[MarketListingTable.status],
                )
            }
    }

    override fun insert(
        sellerUserId: Int, sellerName: String, itemId: Int, price: Int, expireAtMs: Long,
    ): MarketListing = transaction(db) {
        val id = MarketListingTable.insert {
            it[MarketListingTable.sellerUserId] = sellerUserId
            it[MarketListingTable.sellerName] = sellerName
            it[MarketListingTable.itemId] = itemId
            it[MarketListingTable.price] = price
            it[MarketListingTable.expireAtMs] = expireAtMs
            it[MarketListingTable.status] = 1
        } get MarketListingTable.id
        MarketListing(id, sellerUserId, sellerName, itemId, price, expireAtMs)
    }

    override fun deactivate(id: Int) {
        transaction(db) {
            MarketListingTable.update({ MarketListingTable.id eq id }) {
                it[status] = 0
            }
        }
    }

    override fun updatePrice(id: Int, newPrice: Int): MarketListing {
        transaction(db) {
            MarketListingTable.update({ MarketListingTable.id eq id }) {
                it[price] = newPrice
            }
        }
        return byId(id)!!
    }
}
