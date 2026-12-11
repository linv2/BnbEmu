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
    fun `rollRandomBomber only yields base pool or hidden`() {
        val rng = Random(42)
        val seen = (1..20000).map { CharacterRules.rollRandomBomber(rng) }.toSet()
        assertTrue(seen.all { it in 0..7 || it == 30 || it == 31 }, "seen=$seen")
        assertTrue(30 in seen && 31 in seen, "20000 次应抽中隐藏角色 seen=$seen")
    }
}
