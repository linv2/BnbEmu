package bnbemu.gm

import bnbemu.data.ItemDefCatalog
import bnbemu.data.ItemDefEntry
import bnbemu.domain.InventoryRules
import bnbemu.domain.MAX_LUCCI
import bnbemu.domain.MAX_STACK_COUNT
import bnbemu.domain.PlayerProfile
import bnbemu.domain.UserItemEntry
import bnbemu.netty.ClientSocket
import bnbemu.packet.ChatMessage
import bnbemu.packet.SYSTEM_CHAT_SENDER
import bnbemu.packet.user.UserDynamicInfo
import bnbemu.packet.user.UserDynamicInfoValue
import bnbemu.packet.user.UserInventory
import bnbemu.packet.user.UserInventoryInfo
import bnbemu.packet.user.inventoryEntries
import bnbemu.server.LobbyRooms
import bnbemu.service.PlayerService
import org.tinylog.kotlin.Logger

/**
 * GM 控制台业务层。API 形态借鉴 wxmxdh/PopTag feat/launcher-gm-characters-maps-gmt9
 * 的 GmService，数据层适配本项目 PlayerProfile / PlayerRepository / LobbyRooms。
 *
 * 在线同步：改金币下发 op122、改等级下发 op20 快照、改物品下发
 * op413→op198→op413 全量重建（与进频道握手同序）。玩家不在大厅/房间舞台时
 * 包可能被客户端忽略，响应里 synced=false 注明需重登/回大厅刷新。
 */
object GmService {

    @Volatile
    private var itemDefsLoaded = false
    private val itemDefs: List<ItemDefEntry> by lazy {
        runCatching { ItemDefCatalog.loadBaseItems() }.getOrElse {
            Logger.warn("[GM] 物品定义载入失败: ${it.message}")
            emptyList()
        }.also { itemDefsLoaded = true }
    }
    private val itemNameById: Map<Int, String> by lazy { itemDefs.associate { it.itemId to it.name } }

    fun getStatus(): Map<String, Any?> = mapOf(
        "ok" to true,
        "accounts" to PlayerService.repository.listAll().size,
        "online" to onlineUserIds().size,
        "rooms" to LobbyRooms.entries().size,
        // 不为 status 触发 7329 条物品定义载入；搜索时才懒加载
        "items" to if (itemDefsLoaded) itemDefs.size else -1,
    )

    fun listAccounts(): List<Map<String, Any?>> {
        val online = onlineUserIds()
        return PlayerService.repository.listAll().map { accountSummary(it, online) }
    }

    fun getAccountDetail(key: String): Map<String, Any?> {
        val p = resolve(key)
        val online = onlineUserIds()
        return accountSummary(p, online) + mapOf(
            "ok" to true,
            "motto" to p.motto,
            "favorite" to p.favorite,
            "win" to p.win, "draw" to p.draw, "lose" to p.lose,
            "inventory" to synchronized(p) {
                p.inventory.map { e ->
                    mapOf(
                        "itemId" to e.itemId,
                        "name" to (itemNameById[e.itemId] ?: ""),
                        "count" to e.count,
                        "equipSlot" to e.equipSlot,
                        "equipped" to e.isEquipped,
                    )
                }
            },
        )
    }

    fun setGold(key: String, gold: Int): Map<String, Any?> {
        val p = resolve(key)
        synchronized(p) {
            p.lucci = gold.coerceIn(0, MAX_LUCCI)
            PlayerService.repository.save(p)
        }
        val synced = syncOnline(p) { it send UserDynamicInfoValue(0, p.lucci) }
        Logger.info("[GM] 改金币 ${p.username}(${p.userId}) -> ${p.lucci} synced=$synced")
        return result(p, synced, "金币已改为 ${p.lucci}")
    }

    fun setLevel(key: String, level: Int, expRemainder: Int): Map<String, Any?> {
        val p = resolve(key)
        synchronized(p) {
            p.level = level.coerceIn(1, 99)
            p.exp = expRemainder.coerceAtLeast(0)
            PlayerService.repository.save(p)
        }
        val synced = syncOnline(p) {
            it send UserDynamicInfo(
                bomber = p.bomber, level = p.level, lucci = p.lucci,
                win = p.win, lose = p.lose, draw = p.draw,
            )
        }
        Logger.info("[GM] 改等级 ${p.username}(${p.userId}) -> Lv${p.level} exp=${p.exp} synced=$synced")
        return result(p, synced, "等级已改为 ${p.level}")
    }

    /** mode=add 累加（受堆叠/唯一规则），mode=set 直接设数量。 */
    fun giveItem(key: String, itemId: Int, count: Int, mode: String): Map<String, Any?> {
        require(itemId > 0) { "itemId 必须为正数" }
        val p = resolve(key)
        val amount = count.coerceAtLeast(1)
        val newCount: Int
        synchronized(p) {
            val inv = p.mutableInventory
            val idx = inv.indexOfFirst { it.itemId == itemId && !it.isEquipped }
            newCount = when {
                mode.equals("set", ignoreCase = true) -> {
                    if (idx >= 0) inv[idx] = inv[idx].copy(count = amount)
                    else inv += UserItemEntry(itemId = itemId, count = amount)
                    amount
                }
                idx >= 0 && InventoryRules.isStackableItem(itemId) && !InventoryRules.isUniqueItem(itemId) -> {
                    val merged = (inv[idx].count + amount).coerceAtMost(MAX_STACK_COUNT)
                    inv[idx] = inv[idx].copy(count = merged)
                    merged
                }
                idx >= 0 || p.hasItem(itemId) -> {
                    // 不可堆叠/唯一物品已拥有：不重复发
                    inv.firstOrNull { it.itemId == itemId }?.count ?: 1
                }
                else -> {
                    inv += UserItemEntry(itemId = itemId, count = amount)
                    amount
                }
            }
            PlayerService.repository.save(p)
        }
        val synced = syncInventory(p)
        Logger.info("[GM] 发物品 ${p.username}(${p.userId}) item=$itemId x$amount -> $newCount synced=$synced")
        return result(p, synced, "已发放物品 $itemId，当前数量 $newCount") + ("itemCount" to newCount)
    }

    fun deleteItem(key: String, itemId: Int): Map<String, Any?> {
        val p = resolve(key)
        val removed = synchronized(p) {
            val before = p.mutableInventory.size
            p.mutableInventory.removeAll { it.itemId == itemId }
            val changed = p.mutableInventory.size != before
            if (changed) PlayerService.repository.save(p)
            changed
        }
        val synced = if (removed) syncInventory(p) else false
        Logger.info("[GM] 删物品 ${p.username}(${p.userId}) item=$itemId removed=$removed synced=$synced")
        return result(p, synced, if (removed) "已删除物品 $itemId" else "背包里没有物品 $itemId")
    }

    /** 清背包：保留已穿戴装备；keepExpansion 时保留背包扩容类物品（10007）。 */
    fun clearBag(key: String, keepExpansion: Boolean): Map<String, Any?> {
        val p = resolve(key)
        val removed = synchronized(p) {
            val before = p.mutableInventory.size
            p.mutableInventory.removeAll { e ->
                !e.isEquipped && !(keepExpansion && e.itemId == BAG_EXPANSION_ITEM_ID)
            }
            val n = before - p.mutableInventory.size
            if (n > 0) PlayerService.repository.save(p)
            n
        }
        val synced = syncInventory(p)
        Logger.info("[GM] 清背包 ${p.username}(${p.userId}) removed=$removed keepExpansion=$keepExpansion synced=$synced")
        return result(p, synced, "已清除背包物品 $removed 件（装备保留）")
    }

    fun searchItems(q: String, cat: Int, shopOnly: Boolean, page: Int, size: Int): Map<String, Any?> {
        val needle = q.trim().lowercase()
        val filtered = itemDefs.filter { e ->
            (cat < 0 || e.category == cat) &&
                (needle.isEmpty() || e.itemId.toString() == needle || e.name.lowercase().contains(needle))
        }
        val pageSize = size.coerceIn(1, 200)
        val pageNo = page.coerceAtLeast(1)
        val slice = filtered.drop((pageNo - 1) * pageSize).take(pageSize)
        return mapOf(
            "ok" to true,
            "total" to filtered.size,
            "page" to pageNo,
            "size" to pageSize,
            // shopOnly 本项目物品定义无商城标记，暂忽略（与参考版差异）
            "items" to slice.map {
                mapOf(
                    "itemId" to it.itemId, "name" to it.name, "category" to it.category,
                    "desc" to it.desc, "targetCharId" to it.targetCharId,
                )
            },
        )
    }

    fun getRoomState(): Map<String, Any?> = mapOf(
        "ok" to true,
        "online" to onlineUserIds().size,
        "rooms" to LobbyRooms.entries().map { e ->
            mapOf(
                "roomId" to e.roomId, "name" to e.name, "handle" to e.handle,
                "players" to e.curPlusClosed, "maxPlayers" to e.maxPlusClosed,
                "isPlaying" to e.isPlaying, "sessionType" to e.sessionType,
                "mapId" to e.mapId, "hasPassword" to e.hasPassword,
            )
        },
    )

    fun broadcastNotice(message: String): Map<String, Any?> {
        val text = message.trim()
        require(text.isNotEmpty()) { "公告内容不能为空" }
        val targets = ClientSocket.connectedClients()
        targets.forEach { runCatching { it send ChatMessage(SYSTEM_CHAT_SENDER, text, highlight = true) } }
        Logger.info("[GM] 广播公告 -> ${targets.size} 人: $text")
        return mapOf("ok" to true, "sent" to targets.size, "message" to "已广播给 ${targets.size} 位在线玩家")
    }

    // ---- 内部 ----

    private const val BAG_EXPANSION_ITEM_ID = 10007

    private fun resolve(key: String): PlayerProfile {
        val k = key.trim()
        require(k.isNotEmpty()) { "accountKey 不能为空" }
        val repo = PlayerService.repository
        val found = k.toIntOrNull()?.let { repo.findByUserId(it) }
            ?: repo.findByUsername(k)
            ?: repo.findByCharName(k)
        return found ?: throw IllegalArgumentException("账号不存在: $k")
    }

    private fun onlineUserIds(): Set<Int> =
        ClientSocket.connectedClients().mapNotNull { it.playerId }.toSet()

    private fun accountSummary(p: PlayerProfile, online: Set<Int>): Map<String, Any?> = mapOf(
        "accountKey" to p.username,
        "userId" to p.userId,
        "username" to p.username,
        "charName" to p.charName,
        "level" to p.level,
        "exp" to p.exp,
        "gold" to p.lucci,
        "cash" to p.cash,
        "bomber" to p.bomber,
        "online" to (p.userId in online),
        "itemCount" to synchronized(p) { p.inventory.size },
    )

    private fun result(p: PlayerProfile, synced: Boolean, message: String): Map<String, Any?> = mapOf(
        "ok" to true,
        "accountKey" to p.username,
        "userId" to p.userId,
        "gold" to p.lucci,
        "level" to p.level,
        "synced" to synced,
        "message" to if (synced) message else "$message（玩家不在线或舞台未刷新，重登后生效）",
    )

    private fun syncOnline(p: PlayerProfile, send: (ClientSocket) -> Unit): Boolean {
        val targets = ClientSocket.connectedClients().filter { it.playerId == p.userId }
        if (targets.isEmpty()) return false
        targets.forEach { runCatching { send(it) } }
        return true
    }

    /** 物品全量重建下发，顺序与进频道握手一致：413 抬容量 → 198 重建 → 413 再抬。 */
    private fun syncInventory(p: PlayerProfile): Boolean {
        val entries = synchronized(p) { inventoryEntries(p.inventory.toList()) }
        return syncOnline(p) { c ->
            c.send(UserInventoryInfo(), UserInventory(listOf(entries, entries)), UserInventoryInfo())
        }
    }
}
