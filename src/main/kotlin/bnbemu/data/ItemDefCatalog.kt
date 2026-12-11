package bnbemu.data

import bnbemu.utils.ACP
import bnbemu.codec.*
import bnbemu.domain.CharacterRules
import bnbemu.domain.ItemCategory
import bnbemu.codec.buildSsdBlock
import bnbemu.codec.ssdEncode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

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
    fun encode(out: ByteArrayOutputStream) {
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
 * 物品定义主数据目录（与 [MapCatalog] 平级）。
 * 负责加载 `data/item_def_base.bin`、按角色构建物品定义表及服务端查询。
 */
object ItemDefCatalog {
    fun loadBaseItems(): List<ItemDefEntry> = decodeBlock(DataResource.bytes("data/item_def_base.bin"))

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

    fun buildBlock(items: List<ItemDefEntry>, compress: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.u16le(items.size)
        for (item in items) {
            item.encode(out)
        }
        return buildSsdBlock(out.toByteArray(), compress)
    }

    fun encode(items: List<ItemDefEntry>): ByteArray = ssdEncode(buildBlock(items))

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

    private val blobs = ConcurrentHashMap<Int, ByteArray>()

    fun blobFor(bomber: Int): ByteArray = blobs.computeIfAbsent(bomber) { encode(itemsFor(it)) }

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
