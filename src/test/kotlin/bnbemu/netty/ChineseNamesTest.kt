package bnbemu.netty

import bnbemu.codec.unpackSsdBlock
import bnbemu.data.CsysStr
import bnbemu.data.FxdynMapInfo
import bnbemu.data.ItemDefCatalog
import bnbemu.data.ShopCatalogData
import bnbemu.packet.ChannelsNotice
import bnbemu.packet.NoticeMessage
import bnbemu.utils.ACP
import io.netty.buffer.Unpooled
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 最小可用汉化（范围 A）的服务端回归：
 * ACP=MS936、csysstr 中文 overlay、大厅欢迎语、地图中文名、物品/商城中文名。
 * 客户端 fx.idd 的 376 条字符串替换不在此测（用户在 Windows 上跑脚本）。
 */
class ChineseNamesTest {

    // ------------------------------------------------------------------
    // ACP
    // ------------------------------------------------------------------

    @Test
    fun `ACP 是 MS936 且 ASCII 与中文都无损往返`() {
        // "欢迎来到泡泡堂！" 的 GBK 字节（Python gbk 编码复核）：
        // bb b6 d3 ad c0 b4 b5 bd c5 dd c5 dd cc c3 a3 a1
        val welcome = "欢迎来到泡泡堂！"
        val expected = byteArrayOf(
            0xbb.toByte(), 0xb6.toByte(), 0xd3.toByte(), 0xad.toByte(),
            0xc0.toByte(), 0xb4.toByte(), 0xb5.toByte(), 0xbd.toByte(),
            0xc5.toByte(), 0xdd.toByte(), 0xc5.toByte(), 0xdd.toByte(),
            0xcc.toByte(), 0xc3.toByte(), 0xa3.toByte(), 0xa1.toByte(),
        )
        assertArrayEquals(expected, welcome.toByteArray(ACP), "欢迎语须按 GBK 编码")
        assertEquals(welcome, String(expected, ACP), "GBK 解码须还原")

        // ASCII 在 GBK 下逐字节相同：现有英文流程不受 ACP 切换影响。
        val ascii = "Trap and pop goobies! %s [%s] 0123456789"
        assertArrayEquals(ascii.toByteArray(Charsets.US_ASCII), ascii.toByteArray(ACP))
        assertEquals(ascii, String(ascii.toByteArray(ACP), ACP))
    }

    // ------------------------------------------------------------------
    // csysstr op 2
    // ------------------------------------------------------------------

    @Test
    fun `csysstr 38 条抓包 key 全有中文译文且 key 不变`() {
        val captureKeys = CsysStr.captureEntries.map { it.key }
        assertEquals(38, captureKeys.size)
        for (e in CsysStr.entries) {
            if (e.key in captureKeys) {
                assertTrue(e.value.any { it.code > 0x7F }, "${e.key} 应已换成中文")
            }
        }
        // 抓包原表本身不动，仍是逐字节基准。
        assertEquals("Trap and pop goobies to send them to the other team!\nSend the most goobies to win!",
            CsysStr.captureEntries.first { it.key == "Wriggle" }.value)
    }

    @Test
    fun `csysstr 抽查几条译文与占位符`() {
        val byKey = CsysStr.entries.associateBy { it.key }
        assertEquals("困住并击破对手，将怪物送往对方阵营！\n送出怪物最多的一方获胜！",
            byKey.getValue("Wriggle").value)
        assertEquals("豪华皮蛋", byKey.getValue("Ch14").value)
        assertEquals("%s 加入了房间。\n", byKey.getValue("JoinSession").value)
        assertEquals("在线：%s", byKey.getValue("ConnectedTo").value)
        // %s/%d 占位符必须原样保留，客户端显示时格式化。
        assertTrue(byKey.getValue("MasterJoinSession").value.contains("%d"))
        assertTrue(byKey.getValue("MasterJoinSession").value.contains("%s"))
    }

    @Test
    fun `csysstr 激战台词 44 条全有中文译文`() {
        val ai = CsysStr.entries.filter { it.key.startsWith("AIBattleSay_") }
        assertEquals(44, ai.size)
        assertTrue(ai.all { e -> e.value.any { it.code > 0x7F } }, "激战台词应已换成中文")
        assertEquals(82, CsysStr.entries.size, "38 条抓包 + 44 条台词")
        val byKey = CsysStr.entries.associateBy { it.key }
        assertEquals("哟！开始吧！", byKey.getValue("AIBattleSay_Prepare_0_0").value)
        assertEquals("耶！没人能打败歪仔！", byKey.getValue("AIBattleSay_AIWin_0_0").value)
    }

    // ------------------------------------------------------------------
    // 大厅欢迎语 op 12
    // ------------------------------------------------------------------

    @Test
    fun `ChannelsNotice 中文欢迎语编解码往返`() {
        val buf = Unpooled.buffer()
        ChannelsNotice(
            noticeTitle = "欢迎来到泡泡堂！",
            messages = listOf(NoticeMessage(text = "欢迎来到泡泡堂！")),
        ).encode(SendPacketBase(buf))
        val bytes = ByteArray(buf.readableBytes())
        buf.readBytes(bytes)

        // PKT.encode 只写包体（无 2B opcode 前缀）：Encode4(块长) + ssdEncode(块)；
        // 块内首字段即标题。
        val blockLen = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF) xor 0x96CA5395.toInt()
        val plain = unpackSsdBlock(ssdDecode(bytes.copyOfRange(4, 4 + blockLen)))
        val titleLen = (plain[0].toInt() and 0xFF) or
            ((plain[1].toInt() and 0xFF) shl 8) or
            ((plain[2].toInt() and 0xFF) shl 16) or
            ((plain[3].toInt() and 0xFF) shl 24)
        val title = String(plain, 4, titleLen, ACP)
        assertEquals("欢迎来到泡泡堂！", title)
        // 标题 GBK 16 字节，不是 windows-1252 下的 8 个 '?'。
        assertEquals(16, titleLen)
    }

    /** ssdEncode 的逆变换（与 decodeName 同构，但保留原始字节不转 String）。 */
    private fun ssdDecode(bytes: ByteArray): ByteArray {
        val dst = ByteArray(bytes.size)
        var i = 0
        while (i + 4 <= bytes.size) {
            val be = ((bytes[i].toInt() and 0xFF) shl 24) or
                ((bytes[i + 1].toInt() and 0xFF) shl 16) or
                ((bytes[i + 2].toInt() and 0xFF) shl 8) or
                (bytes[i + 3].toInt() and 0xFF)
            val dec = be xor 0x96CA5395.toInt()
            dst[i] = dec.toByte()
            dst[i + 1] = (dec ushr 8).toByte()
            dst[i + 2] = (dec ushr 16).toByte()
            dst[i + 3] = (dec ushr 24).toByte()
            i += 4
        }
        while (i < bytes.size) {
            if (bytes.size - i >= 2) {
                val be = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
                val dec = be xor 0xA569
                dst[i] = dec.toByte()
                dst[i + 1] = (dec ushr 8).toByte()
                i += 2
            } else {
                dst[i] = (bytes[i].toInt() xor 0x5A).toByte()
                i += 1
            }
        }
        return dst
    }

    // ------------------------------------------------------------------
    // 地图中文名 op 210
    // ------------------------------------------------------------------

    @Test
    fun `地图中文名抽查与全表无损`() {
        val records = FxdynMapInfo.records
        val localized = FxdynMapInfo.localizedRecords
        assertEquals(records.size, localized.size, "条数与顺序不变，只换 display")
        assertTrue(records.size > 900)

        val byName = localized.associateBy { it.name }
        assertEquals("坦克08", byName.getValue("Camp08").display)
        assertEquals("宝藏00", byName.getValue("Bula00").display)
        // HotRandom 在 TSV 里是“热门地图”，优先于 map() 的“热门随机”特例。
        assertEquals("热门地图", byName.getValue("HotRandom").display)
        // BnbEmu 自有分组（PopTag 表里没有）：按组名 + 数字后缀。
        assertEquals("岛屿 01", byName.getValue("Island01").display)
        assertEquals("特别 01", byName.getValue("MonGolem01").display)
        assertEquals("圣诞 00", byName.getValue("Xmas00").display)
        // 其余字段不动。
        val i = records.indexOfFirst { it.name == "Camp08" }
        assertEquals(records[i].copy(display = "坦克08"), localized[i])

        // 全表 display 非空、GBK 可编解码；本地化后的明文与英文原表不同。
        for (r in localized) {
            assertTrue(r.display.isNotBlank(), "${r.name} display 为空")
            assertEquals(r.display, String(r.display.toByteArray(ACP), ACP),
                "${r.name} display 经 ACP 必须无损")
        }
        assertNotEquals(FxdynMapInfo.plain.toList(), FxdynMapInfo.localizedPlain.toList())
        assertEquals(records.size,
            (FxdynMapInfo.localizedPlain[0].toInt() and 0xFF) or
                ((FxdynMapInfo.localizedPlain[1].toInt() and 0xFF) shl 8))
    }

    // ------------------------------------------------------------------
    // 物品/商城中文名 op 60/65
    // ------------------------------------------------------------------

    @Test
    fun `物品定义 desc 换中文且 name 资源路径不动`() {
        val items = ItemDefCatalog.DEFAULT_ITEMS
        // 物品定义 7329 + 装扮克隆 2707 + 表情克隆 2268 = 12304（item_def.json）。
        assertEquals(12304, items.size)
        // desc 一律非空（原表 desc 为空的条目会由 LocalChineseNames 按类别兜底命名）。
        assertTrue(items.all { it.desc.isNotBlank() }, "desc 不可为空")
        // name 是资源路径，不动。
        assertTrue(items.any { it.name.startsWith("Item/") || it.name == "Dao" })
        // 全部 desc 经 ACP 无损。
        for (e in items) {
            assertEquals(e.desc, String(e.desc.toByteArray(ACP), ACP),
                "itemId=${e.itemId} desc 经 ACP 必须无损")
        }
    }

    @Test
    fun `物品中文名抽查`() {
        val byId = ItemDefCatalog.DEFAULT_ITEMS.associateBy { it.itemId }
        // 官方译名优先于前缀规则：itemId 2000 的 "Bomb 001" → “星光灿烂”，不是“水泡 001”。
        assertEquals("星光灿烂", byId.getValue(2000).desc)
        // 前缀规则：不在官方表里的 "Bomb 101" → “水泡 101”。
        assertEquals("水泡 101", byId.getValue(930000101).desc)
        // 2082 进阶卡：itemsFor 先把分类改写成 16，触发“蓝妹妹使用权”特例。
        assertEquals("蓝妹妹使用权", byId.getValue(2082).desc)
        assertEquals(16, byId.getValue(2082).category)
        // 角色装饰正则兜底：CharDeco A0032 → 头饰 A0032。
        assertEquals("头饰 A0032", byId.getValue(2051).desc)
    }

    @Test
    fun `商城中文名抽查且价格数量不动`() {
        val items = ShopCatalogData.DEFAULT_ITEMS
        // 商品 7079 + 装扮克隆 2707 + 表情克隆 2268 = 12054（shop_catalog.json）。
        assertEquals(12054, items.size)
        val byProd = items.associateBy { it.origProdId }
        // 2082 蓝妹妹进阶卡：商城名按 itemId 走官方译名；价格/数量与基础表一致。
        val base = ShopCatalogData.loadBaseItems().associateBy { it.prodId }
        for (e in items) {
            val b = base.getValue(e.origProdId)
            assertEquals(b.price, e.price, "prodId=${e.prodId} 价格不动")
            assertEquals(b.count, e.count, "prodId=${e.prodId} 数量不动")
            assertEquals(b.itemId, e.itemId)
            assertTrue(e.name.isNotBlank(), "prodId=${e.prodId} 商城名不可为空")
            assertEquals(e.name, String(e.name.toByteArray(ACP), ACP),
                "prodId=${e.prodId} 商城名经 ACP 必须无损")
        }
        // 2082 的官方中文名来自 zh-CN-official-item-names.tsv（按 itemId）；
        // 商城条目分类是 12，不触发 op 60 那条“蓝妹妹使用权”（cat 16）特例。
        assertEquals("七彩蝶", byProd.getValue(2082).name)
        assertEquals("喇叭", byProd.values.first { it.name == "喇叭" }.name)
    }

    @Test
    fun `商城名全中文且无通用兜底名`() {
        val items = ShopCatalogData.DEFAULT_ITEMS
        // 修复前 1984 条落通用兜底（装扮 1888 条变“道具 <9 位 itemId>”，套装/道具 96 条同理）。
        val generic = Regex("^(道具|套装|角色装扮) \\d{6,}$")
        // 官方表里 3 条本身是英文造型名（Loving u / gameboy / Only you），保留。
        val officialEnglish = setOf("Loving u", "gameboy", "Only you")
        for (e in items) {
            assertTrue(e.name in officialEnglish || e.name.any { it in '\u3400'..'\u9fff' },
                "prodId=${e.prodId} 商城名应含中文: ${e.name}")
            assertTrue(!generic.matches(e.name),
                "prodId=${e.prodId} 商城名不应是通用兜底: ${e.name}")
        }
        val byProd = items.associateBy { it.origProdId }
        // 克隆装扮借供体官方名（zh-CN-donor-item-names.tsv，5213 条）：
        // Ike Avatar 10-0001 借宝宝同部位官方名“别惹我”；超级蓝妹妹借蓝妹妹名（串名接受）。
        assertEquals("别惹我", byProd.getValue(956010001).name)
        assertEquals("蓝妹妹·脸部 001", byProd.getValue(974010001).name)
        // 表情借供体名并替换角色前缀。
        assertEquals("超级蓝妹妹笑哈哈1", byProd.getValue(985240000).name)
        // 蓝妹妹（skin 10）借名后仍无供体名的生成名从 10-0038 起。
        assertEquals("蓝妹妹装扮 10-0038",
            items.first { it.category == 19 && it.name.startsWith("蓝妹妹装扮") }.name)
        // 套装/幻影补译抽查。
        assertEquals("金玉套装", items.first { it.name == "金玉套装" }.name)
        assertEquals("基础幻影", items.first { it.name == "基础幻影" }.name)
        assertEquals("段位装饰 S001", items.first { it.name == "段位装饰 S001" }.name)
        // Fish local_extra_items 官方名对照（zh-CN-fish-item-names.tsv，3670 条）：
        // 背景 002、 小乖装扮 10-0002 不再是生成名。
        assertEquals("古老的院子", byProd.getValue(910100002).name)
        assertEquals("我爱纳豆", byProd.getValue(956010002).name)
    }
}
