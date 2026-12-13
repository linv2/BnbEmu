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
     * 建房/加入房间时解析真人角色。
     *
     * 建房包（op 75）/加入包里的 bombers 是客户端本地槽位值，表达不了
     * 16..31 的超级/隐藏角色：真机日志里档案已保存 31（超级宝宝）时，
     * 每次建房仍上报 bombers=[5]。旧逻辑把 0..15 的上报值当权威并写回
     * 档案，于是超级角色被洗成 5，下次建房角色就变了（2026-12-13）。
     * 真正的换角走 op 87/op 73 并已先行落库，所以这里档案为 16..31 且
     * 上报为 0..15 时保留档案值；上报本身是 16..31 时按上报生效。
     */
    fun resolveRoomEntryBomber(requestedBomber: Int?, profile: PlayerProfile): Int = when {
        profile.bomber in 16..31 && (requestedBomber == null || requestedBomber in 0..15) ->
            profile.bomber
        requestedBomber != null && requestedBomber in 0..31 ->
            resolveEffectiveBomber(requestedBomber, profile)
        else -> resolveEffectiveBomber(profile.bomber, profile)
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
