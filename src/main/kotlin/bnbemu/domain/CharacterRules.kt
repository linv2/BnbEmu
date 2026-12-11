package bnbemu.domain

import kotlin.random.Random

/**
 * 角色映射与进阶规则（单一事实源）。
 *
 * 统一收口原分散在 CreateSessionReq / Room / SelectBomberReq / UserInfoReq
 * 与 packet/user/UserInventory.kt 的角色规则。
 */
object CharacterRules {
    const val MARID_EVO_CARD_ITEM_ID = 2082

    /**
     * 解析选角实际生效的角色 ID：
     * 客户端在选角界面点击进阶角色时会上报基础角色 4（蓝蓝 Marid），
     * 当玩家持有并装备 2082 进阶卡（或未传入档案的规则查询）时映射为进阶形态 10（蓝妹妹 LuxuryMarid）。
     */
    fun resolveEffectiveBomber(requestedBomber: Int, profile: PlayerProfile? = null): Int =
        if (requestedBomber == 4 && (profile == null || profile.hasEquippedItem(MARID_EVO_CARD_ITEM_ID))) {
            10
        } else {
            requestedBomber
        }

    /**
     * 随机选角（协议哨兵 id 13）真随机：基础 8 角色均分，
     * 隐藏角色 30/31 各 2%（合计 4%），与官方「选随机小概率抽中隐藏」一致。
     * 此前 StartGameReq 把 13 写死成 Lucy，永远抽不到隐藏角色。
     */
    fun rollRandomBomber(rng: Random = Random.Default): Int =
        when (rng.nextInt(100)) {
            in 0..1 -> CharacterType.Lodumani.value
            in 2..3 -> CharacterType.Santa.value
            else -> rng.nextInt(8)
        }

    /**
     * 角色 (bomber id) → 模型名（供 op 60 cat=3 表情/动作定义同步用）。
     * 0..31 全覆盖（名字取 BomberAttr/资源码对照，见
     * ~/workspace/rea/hidden-characters-findings.md）；30/31 顺序待真机定。
     */
    fun bomberModelName(bomber: Int): String = when (bomber) {
        1 -> "Diz"
        2 -> "Moss"
        3 -> "Melvin"
        4, 10 -> "Marid"
        5 -> "Boz"
        6 -> "Ike"
        7 -> "Plunk"
        8 -> "Daltokki"
        9 -> "Su"
        11 -> "LuxuryKephi"
        12, 13 -> "SuperUni"
        14 -> "SuperDao"
        15 -> "SuperDaltokki"
        16 -> "Erini"
        17 -> "SuperMoss"
        18 -> "SuperDiz"
        19 -> "Ray"
        20 -> "GstaZombie"
        21 -> "Thrilla"
        22 -> "ZombieSue"
        23 -> "MrGhooost"
        24 -> "Npc05"
        25 -> "SuperSu"
        26 -> "Lucy"
        27 -> "SuperRay"
        28 -> "SuperLucy"
        29 -> "SuperErini"
        30 -> "Lodumani"
        31 -> "Santa"
        else -> "Dao"
    }
}
