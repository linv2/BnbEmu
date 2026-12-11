package bnbemu.data

import bnbemu.utils.ACP
import bnbemu.codec.*
import bnbemu.domain.CharacterRules
import bnbemu.domain.ItemCategory
import bnbemu.codec.buildSsdBlock
import bnbemu.codec.ssdEncode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

private const val ITEM_DEF_SOURCE_PATH = "data/item_def.json"
private const val ITEM_DEF_SCHEMA = "bnbemu/item_def@1"

/**
 * 物品定义条目 (与 CA.exe CUserItem / UserItem 0x00676CFA 一一对应)
 */
data class ItemDefEntry(
    val itemId: Int,
    val category: Int,
    val name: String,
    val skinId: Int = 0,
    val targetCharId: Int = 0,
    val param: Int = 0,
    val desc: String = "",
    val flags: Int = 0,
    val status: Int = 1,
) {
    fun encode(out: ByteArrayOutputStream, chinaExtra: Boolean = false) {
        out.u32le(itemId)
        out.u8(category)
        val nameBytes = name.toByteArray(ACP)
        out.u32le(nameBytes.size)
        out.write(nameBytes)
        out.u32le(skinId)
        out.u32le(targetCharId)
        out.u32le(param)
        val descBytes = desc.toByteArray(ACP)
        out.u32le(descBytes.size)
        out.write(descBytes)
        out.u16le(flags)
        out.u8(status)
        // china（config7）条目解析末尾多读一个 u8 存 +0xa8（0x676cfa）；
        // 不补则从第二条起整体错位。+0xa8==1 有特殊过滤语义，填 0 安全。
        if (chinaExtra) out.u8(0)
    }

    companion object {
        fun decode(buf: ByteBuffer): ItemDefEntry {
            val itemId = buf.int
            val category = buf.get().toInt() and 0xFF
            val nameLen = buf.int
            val nameBytes = ByteArray(nameLen)
            buf.get(nameBytes)
            val name = String(nameBytes, ACP)
            val skinId = buf.int
            val targetCharId = buf.int
            val param = buf.int
            val descLen = buf.int
            val descBytes = ByteArray(descLen)
            buf.get(descBytes)
            val desc = String(descBytes, ACP)
            val flags = buf.short.toInt() and 0xFFFF
            val status = buf.get().toInt() and 0xFF
            return ItemDefEntry(itemId, category, name, skinId, targetCharId, param, desc, flags, status)
        }
    }
}

/**
 * 物品定义主数据目录（与 [FxdynMapInfo] / [ShopCatalogData] / [MapCatalog] 平级）。
 * 负责从单一事实源 `data/item_def.json` 加载物品定义、按角色构建物品定义表及服务端查询。
 */
object ItemDefCatalog {
    private val KNOWN_ITEM_KEYS = setOf(
        "item_id", "category", "name", "skin_id", "target_char_id",
        "param", "desc", "flags", "status",
    )

    /** 读取源 JSON 文本，供加载与回归测试复用。 */
    fun readSourceText(): String = DataResource.text(ITEM_DEF_SOURCE_PATH)

    fun loadBaseItems(): List<ItemDefEntry> = parseItems(readSourceText())

    fun parseItems(text: String): List<ItemDefEntry> {
        val root = Json.parseToJsonElement(text) as? JsonObject
            ?: error("item_def.json 根节点必须是 JSON 对象")
        val schema = stringField(root, "schema")
        check(schema == ITEM_DEF_SCHEMA) {
            "item_def.json schema 不符: 期望 $ITEM_DEF_SCHEMA, 实得 $schema"
        }
        val arr = root["items"] as? JsonArray
            ?: error("item_def.json 缺少 items 数组")
        check(arr.isNotEmpty()) { "item_def.json 的 items 为空" }
        check(arr.size <= 0xFFFF) { "物品定义数 ${arr.size} 超过 u16 count 上限" }
        val encoder = ACP.newEncoder()
        return arr.mapIndexed { idx, el ->
            val obj = el as? JsonObject
                ?: error("item_def.json items[$idx] 必须是 JSON 对象")
            val unknown = obj.keys - KNOWN_ITEM_KEYS
            check(unknown.isEmpty()) { "item_def.json items[$idx] 含未知字段: $unknown" }

            ItemDefEntry(
                itemId = i32(obj, "item_id", idx),
                category = u8(obj, "category", idx),
                name = acpString(obj, "name", idx, encoder),
                skinId = optI32(obj, "skin_id", 0, idx),
                targetCharId = optI32(obj, "target_char_id", 0, idx),
                param = optI32(obj, "param", 0, idx),
                desc = optAcpString(obj, "desc", "", idx, encoder),
                flags = optU16(obj, "flags", 0, idx),
                status = optU8(obj, "status", 1, idx),
            )
        }
    }

    private fun stringField(obj: JsonObject, key: String): String {
        val prim = obj[key] as? JsonPrimitive
            ?: error("item_def.json 缺少字段 $key")
        check(prim.isString) { "item_def.json 字段 $key 必须是字符串" }
        return prim.content
    }

    private fun acpString(obj: JsonObject, key: String, idx: Int, encoder: java.nio.charset.CharsetEncoder): String {
        val prim = obj[key] as? JsonPrimitive
            ?: error("item_def.json items[$idx] 缺少字段 $key")
        check(prim.isString) { "item_def.json items[$idx].$key 必须是字符串" }
        val s = prim.content
        check(encoder.canEncode(s)) { "item_def.json items[$idx].$key 含非 windows-1252 字符: $s" }
        return s
    }

    private fun optAcpString(
        obj: JsonObject,
        key: String,
        default: String,
        idx: Int,
        encoder: java.nio.charset.CharsetEncoder,
    ): String = if (key in obj) acpString(obj, key, idx, encoder) else default

    private fun i32(obj: JsonObject, key: String, idx: Int): Int {
        val prim = obj[key] as? JsonPrimitive
            ?: error("item_def.json items[$idx] 缺少字段 $key")
        check(!prim.isString) { "item_def.json items[$idx].$key 必须是整数" }
        return prim.intOrNull ?: error("item_def.json items[$idx].$key 不是有效 32 位整数: ${prim.content}")
    }

    private fun optI32(obj: JsonObject, key: String, default: Int, idx: Int): Int =
        if (key in obj) i32(obj, key, idx) else default

    private fun u8(obj: JsonObject, key: String, idx: Int): Int {
        val v = i32(obj, key, idx)
        check(v in 0..0xFF) { "item_def.json items[$idx].$key 越界 (u8): $v" }
        return v
    }

    private fun optU8(obj: JsonObject, key: String, default: Int, idx: Int): Int =
        if (key in obj) u8(obj, key, idx) else default

    private fun optU16(obj: JsonObject, key: String, default: Int, idx: Int): Int {
        if (key !in obj) return default
        val v = i32(obj, key, idx)
        check(v in 0..0xFFFF) { "item_def.json items[$idx].$key 越界 (u16): $v" }
        return v
    }

    fun decodeBlock(bytes: ByteArray): List<ItemDefEntry> {
        val plain = unpackSsdBlock(bytes)
        val buf = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.short.toInt() and 0xFFFF
        val items = ArrayList<ItemDefEntry>(count)
        for (i in 0 until count) {
            items.add(ItemDefEntry.decode(buf))
        }
        return items
    }

    fun buildBlock(items: List<ItemDefEntry>, compress: Boolean = true, china: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        out.u16le(items.size)
        for (item in items) {
            item.encode(out, chinaExtra = china)
        }
        return buildSsdBlock(out.toByteArray(), compress)
    }

    fun encode(items: List<ItemDefEntry>, china: Boolean = false): ByteArray =
        ssdEncode(buildBlock(items, china = china))

    private val BASE_ITEMS: List<ItemDefEntry> by lazy { loadBaseItems() }

    fun itemsFor(bomber: Int): List<ItemDefEntry> {
        val model = CharacterRules.bomberModelName(bomber)

        val list = ArrayList<ItemDefEntry>(BASE_ITEMS.size)
        BASE_ITEMS.forEach { e ->
            when {
                e.category == ItemCategory.CHARACTER_MODEL -> list += e.copy(name = model, skinId = bomber)
                else -> list += e
            }
        }

        // 进阶角色卡 2082：把分类改写成 16（大类 6 → 复合槽 6×24+4 = 148），
        // 与客户端 sub_67884E(16) == 6 的落槽规则一致（见 docs/agents-notes-equip.md）。
        val idx2082 = list.indexOfFirst { it.itemId == CharacterRules.MARID_EVO_CARD_ITEM_ID }
        if (idx2082 != -1) {
            list[idx2082] = list[idx2082].copy(
                category = ItemCategory.ADVANCE_CARD,
                skinId = 10,
                targetCharId = 4,
            )
        }
        // 中文显示名：desc（显示名）按 PopTag 中文名换算，name（资源路径）不动；
        // 顺序与 PopTag 一致——先做 2082 分类改写（cat 16 时 2082 显示为“蓝妹妹使用权”）。
        return list.map {
            it.copy(desc = LocalChineseNames.item(it.desc, it.name, it.category, it.itemId))
        }
    }

    // 预编码缓存按 (bomber, china) 分两份：china 条目每条多一个 u8，english 不变
    private val blobs = ConcurrentHashMap<Pair<Int, Boolean>, ByteArray>()

    fun blobFor(bomber: Int, china: Boolean = false): ByteArray =
        blobs.computeIfAbsent(bomber to china) { encode(itemsFor(it.first), china = it.second) }

    val DEFAULT_ITEMS: List<ItemDefEntry> by lazy { itemsFor(0) }

    val CACHED_BLOB: ByteArray by lazy { blobFor(0) }

    private val byId: Map<Int, ItemDefEntry> by lazy {
        DEFAULT_ITEMS.associateBy { it.itemId }
    }

    fun find(itemId: Int): ItemDefEntry? = byId[itemId]

    /**
     * 当前角色的基础角色卡 itemId（S→C op 274 用）。
     * 基础角色卡落在分类 15（[ItemCategory.SPEAKER]），名字就是角色模型名
     * （抓包：itemId 1 = "Dao"）；查不到时回落 1（Dao），绝不返回 0。
     */
    fun characterCardItemId(bomber: Int): Int {
        val model = CharacterRules.bomberModelName(bomber)
        return BASE_ITEMS.firstOrNull {
            it.category == ItemCategory.SPEAKER && it.name == model
        }?.itemId ?: 1
    }
}
