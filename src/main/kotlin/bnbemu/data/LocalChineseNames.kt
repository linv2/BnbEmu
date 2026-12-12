package bnbemu.data

/**
 * 中文显示名：照抄 PopTag `server/.../data/LocalChineseNames.kt`（TSV 在
 * `src/main/resources/localization/`），只改显示名，不动资源路径、商品 ID 与地图顺序。
 *
 * 与 PopTag 版的两处差别（BnbEmu 地图表达 924 条，比 PopTag 的表多）：
 * 1. `mapGroups` 补了 9 个 BnbEmu 自有分组（Extra/Gumiho/Island/Mine/NewXmas/Retro/
 *    SnowyFields/Space/Xmas），译名是 BnbEmu 自定的通用主题译法，不是 PopTag 的；
 *    其中 Space 与 PopTag 的 "space" 同一主题（太空）。
 * 2. `map()` 遇未知分组时回落原 display，不抛错——PopTag 的 `error()` 会在 op 210
 *    首次序列化时炸掉整个服务端进程，BnbEmu 的表以后再扩也不应因此崩。
 */
object LocalChineseNames {
    private val officialItemNames: Map<Int, String> by lazy {
        requireNotNull(javaClass.getResourceAsStream("/localization/zh-CN-official-item-names.tsv"))
            .bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { '\t' in it }.associate {
                    it.substringBefore('\t').toInt() to it.substringAfter('\t')
                }
            }
    }
    // Fish PopTag2010 local_extra_items.tsv 的官方名，按
    // (category, skin_id, target_char_id, param) 对照到本服 item_id 后落表；
    // 官方表（zh-CN-official-item-names）未覆盖的 3670 条靠它补齐。
    private val fishItemNames: Map<Int, String> by lazy {
        requireNotNull(javaClass.getResourceAsStream("/localization/zh-CN-fish-item-names.tsv"))
            .bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { '\t' in it && !it.startsWith("#") }.associate {
                    it.substringBefore('\t').toInt() to it.substringAfter('\t')
                }
            }
    }
    // 克隆装扮/表情借供体官方名（用户批准，串名接受）：按
    // (category, target_char_id, param) 对照供体角色同部位官方名落表；
    // 装扮原样借，表情已替换角色前缀。官方/Fish 表未覆盖的 5213 条靠它补齐。
    private val donorItemNames: Map<Int, String> by lazy {
        requireNotNull(javaClass.getResourceAsStream("/localization/zh-CN-donor-item-names.tsv"))
            .bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { '\t' in it && !it.startsWith("#") }.associate {
                    it.substringBefore('\t').toInt() to it.substringAfter('\t')
                }
            }
    }
    private val names: Map<String, String> by lazy {
        listOf("zh-CN-item-names.tsv", "zh-CN-shop-names.tsv").flatMap { file ->
            requireNotNull(javaClass.getResourceAsStream("/localization/$file"))
                .bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.filter { '\t' in it }.map {
                        it.substringBefore('\t') to it.substringAfter('\t').replace("\\n", "\n")
                    }.toList()
                }
        }.toMap()
    }

    // 角色英文名 → 国服名（与 domain/CharacterType 注释一致）
    private val characterNames = mapOf(
        "Dao" to "皮蛋", "Diz" to "黑妞", "Moss" to "小强", "Melvin" to "葱头",
        "Marid" to "蓝蓝", "Boz" to "宝宝", "Ike" to "小乖", "Plunk" to "胖墩",
        "Daltokki" to "月野兔", "Su" to "小忽", "PoshEvie" to "蓝妹妹",
        "LuxuryKephi" to "墩小爷", "SuperUni" to "超级小乖", "SuperDao" to "皮蛋超人",
        "SuperDaltokki" to "超级月野兔", "SuperMoss" to "超级小强", "Erini" to "洋葱妹妹",
        "SuperDiz" to "超级黑妞", "Ray" to "雷", "SuperSu" to "超级小忽",
        "Lucy" to "露西", "SuperRay" to "超级雷", "SuperLucy" to "超级露西",
        "SuperErini" to "超级洋葱妹妹", "Lodumani" to "海盗船长", "Santa" to "圣诞老人",
        "SuperPoshEvie" to "超级蓝妹妹", "SuperBoz" to "超级宝宝"
    )

    fun item(original: String, resource: String, category: Int, itemId: Int): String {
        // This local id is repurposed as the character unlock, whereas CN324's
        // same numeric id identifies an unrelated butterfly decoration.
        if (itemId == 2082 && category == 16) return "蓝妹妹使用权"
        officialItemNames[itemId]?.let { return it }
        fishItemNames[itemId]?.let { return it }
        donorItemNames[itemId]?.let { return it }
        names[original]?.let { return it }
        Regex("(?:角色装饰 |CharDeco(?:Adj)? )([A-G])(\\d+)").matchEntire(original)?.let {
            val part = mapOf("A" to "头饰", "B" to "面饰", "C" to "服装", "D" to "背饰", "E" to "翅膀", "F" to "角色饰品", "G" to "角色特效").getValue(it.groupValues[1])
            return "$part ${it.groupValues[1]}${it.groupValues[2]}"
        }
        // 角色装扮 "<角色> Avatar NN-NNNN"（商城 cat 19 共 4627 条，官方表只覆盖 32 条）：
        // 此前无规则，1888 条落到通用兜底变成“道具 <9 位 itemId>”。
        Regex("([A-Za-z]+) Avatar (\\d+-\\d+)").matchEntire(original)?.let {
            val who = characterNames[it.groupValues[1]] ?: it.groupValues[1]
            return "${who}装扮 ${it.groupValues[2]}"
        }
        // 表情 "<角色> Emotion T-P"（商城 cat 3，Emotes 子页大类3/子类6）。
        Regex("([A-Za-z]+) Emotion (\\d+-\\d+)").matchEntire(original)?.let {
            val who = characterNames[it.groupValues[1]] ?: it.groupValues[1]
            return "${who}表情 ${it.groupValues[2]}"
        }
        if (original.any { it in '\u3400'..'\u9fff' }) return original
        val patterns = listOf(
            "Bomb " to "水泡 ", "Bomb" to "水泡 ", "CharDecoAdj " to "角色装饰 ",
            "CharDeco " to "角色装饰 ", "Slot background " to "背景 ",
            "Slot flag " to "旗帜 ", "Slot prop " to "摆件 ", "Slot border " to "边框 ",
            "LadderDeco " to "段位装饰 ", "IDDeco " to "名牌 ", "Fanfare " to "入场特效 ",
            "GradeDeco " to "段位装饰 "
        )
        patterns.firstOrNull { original.startsWith(it.first) && original.removePrefix(it.first).any(Char::isDigit) }
            ?.let { return it.second + original.removePrefix(it.first) }
        val label = when {
            resource.startsWith("BombDeco/") -> "水泡"
            resource.startsWith("CharDeco/") -> "角色装饰"
            resource.startsWith("IDDeco/") -> "名牌"
            category == 10 -> "背景装饰"
            category == 12 -> "角色装饰"
            category == 14 -> "水泡"
            category == 16 -> "角色卡"
            category == 18 -> "名牌"
            category == 19 -> "角色装扮"
            category == 21 || category == 22 || category == 23 -> "套装"
            category == 29 -> "段位装饰"
            else -> "道具"
        }
        val code = resource.substringAfterLast('/').filter { it.isDigit() }.ifEmpty { itemId.toString() }
        return "$label $code"
    }

    private val mapGroups = mapOf(
        "Bonus" to "奖励地图", "Bula" to "宝藏", "Camp" to "坦克",
        "Cemetery" to "墓地", "Cookie" to "饼干城", "Desert" to "沙漠",
        "Factory" to "工厂", "Forest" to "森林", "Ice" to "冰川",
        "MonRobot" to "机械帝国", "MonSeal" to "海皇", "MonTurtle" to "神秘海域", "MonPen" to "帝企鹅", "Monster" to "章鱼岛", "Ocean" to "大海",
        "PangLand" to "金银岛", "Patrit" to "海盗", "Rabbit" to "猎场",
        "Random" to "随机地图", "Tomb" to "古墓", "Village" to "小区",
        "Wriggle" to "怪物争霸", "RPG_DesertOcto" to "冒险·沙漠章鱼",
        "RPG_Event" to "冒险·活动", "RPG_ForestGolem" to "冒险·森林巨人",
        "RPG_ForestSeal" to "冒险·森林海豹", "RPG_IceMonPen" to "冒险·冰雪企鹅",
        "RPG_MineGolem" to "冒险·矿山巨人", "RPG_PatritOcto" to "冒险·海盗章鱼",
        "RPG_TombSeal" to "冒险·古墓海豹",
        // 2026-11-08 扩展地图分组（私服 cav6 全量地图表 667 条合入）
        "space" to "太空", "Aqua" to "水族馆", "BlackLucy" to "黑露西",
        "Clover" to "三叶草", "DarkCastle" to "黑暗城堡", "Hamster" to "仓鼠农场",
        "LovelyRoom" to "温馨小屋", "MonCity" to "怪物都市", "Popcade" to "泡泡街机",
        "Zombie" to "僵尸危机", "Kart" to "赛车", "SandboxHidden" to "沙盒隐藏",
        "GM1_MonGolem" to "GM·石巨人", "S01_MonSeal" to "海豹·一",
        "S02_MonSeal" to "海豹·二", "T01_MonTurtle" to "海龟·一",
        "T02_MonTurtle" to "海龟·二", "R01_MonRobot" to "机器人·一",
        "R02_MonRobot" to "机器人·二", "F01_Mine" to "矿山·一",
        "F01_Tomb" to "古墓·一", "K01_Kart" to "卡丁车", "K01_KFG" to "卡丁车FG",
        "Isactoast" to "吐司小岛", "ExBula" to "特别·布拉村", "ExCamp" to "特别·营地",
        "ExFactory" to "特别·工厂", "ExForest" to "特别·森林", "ExPatrit" to "特别·海盗船",
        "ExRandom" to "特别·随机", "ExTomb" to "特别·古墓", "ExVillage" to "特别·城镇",
        // BnbEmu 自有分组（PopTag 表里没有，译名是 BnbEmu 自定的通用主题译法）
        "Extra" to "特别", "Gumiho" to "九尾狐", "Island" to "岛屿",
        "Mine" to "矿山", "NewXmas" to "新圣诞", "Retro" to "复古",
        "SnowyFields" to "雪原", "Space" to "太空", "Xmas" to "圣诞"
    )

    private val officialMapNames: Map<String, String> by lazy {
        checkNotNull(javaClass.getResourceAsStream("/localization/zh-CN-map-names.tsv"))
            .bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { '\t' in it && !it.startsWith("#") }.associate {
                    it.substringBefore('\t') to it.substringAfter('\t')
                }
            }
    }

    fun map(record: FxdynRecord): String {
        // The national map table itself names this campaign in English.
        if (record.group == "MonUnlimited") return record.display
        officialMapNames[record.name]?.let { return it }
        if (record.name == "HotRandom") return "热门随机"
        // 未知分组回落英文原名（不断言、不抛错）：BnbEmu 的表以后再扩也不应炸掉 op 210。
        val group = mapGroups[record.group] ?: return record.display
        if (record.display.contains("Random", true) || (record.subtype != 0 && record.stage == "none")) return "$group·随机"
        val suffix = Regex("\\d+").findAll(record.display).joinToString("-") { it.value }
        return if (suffix.isEmpty()) group else "$group $suffix"
    }
}
