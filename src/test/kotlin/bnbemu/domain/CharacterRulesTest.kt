package bnbemu.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CharacterRulesTest {

    @Test
    fun `CharacterType covers all 32 bomber ids`() {
        assertEquals((0..31).toSet(), CharacterType.entries.map { it.value }.toSet())
        assertEquals(30, CharacterType.Lodumani.value)
        assertEquals(31, CharacterType.Santa.value)
    }

    @Test
    fun `bomberModelName covers 8 to 31 instead of Dao`() {
        assertEquals("Daltokki", CharacterRules.bomberModelName(8))
        assertEquals("Lucy", CharacterRules.bomberModelName(26))
        assertEquals("Lodumani", CharacterRules.bomberModelName(30))
        assertEquals("Santa", CharacterRules.bomberModelName(31))
        assertEquals("Dao", CharacterRules.bomberModelName(0))
        assertEquals("Dao", CharacterRules.bomberModelName(99))
    }

    @Test
    fun `room entry keeps saved super bomber against default report`() {
        // 真机：档案 31（超级宝宝），建房包恒报 bombers=[5]，不得洗掉
        val super31 = PlayerProfile(userId = 1, username = "u1", charName = "c1", bomber = 31)
        assertEquals(31, CharacterRules.resolveRoomEntryBomber(5, super31))
        assertEquals(31, CharacterRules.resolveRoomEntryBomber(null, super31))
        val super24 = PlayerProfile(userId = 2, username = "u2", charName = "c2", bomber = 24)
        assertEquals(24, CharacterRules.resolveRoomEntryBomber(5, super24))
        // 上报本身是超级角色时按上报生效；普通档案按上报生效
        assertEquals(24, CharacterRules.resolveRoomEntryBomber(24, super31))
        val normal = PlayerProfile(userId = 3, username = "u3", charName = "c3", bomber = 0)
        assertEquals(5, CharacterRules.resolveRoomEntryBomber(5, normal))
        assertEquals(31, CharacterRules.resolveRoomEntryBomber(31, normal))
    }

    @Test
    fun `rollRandomBomber only yields base pool or hidden`() {
        val rng = Random(42)
        val seen = (1..20000).map { CharacterRules.rollRandomBomber(rng) }.toSet()
        assertTrue(seen.all { it in 0..7 || it == 30 || it == 31 }, "seen=$seen")
        assertTrue(30 in seen && 31 in seen, "20000 次应抽中隐藏角色 seen=$seen")
    }
}
